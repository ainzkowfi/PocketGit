package com.example.data.git

import com.example.core.common.SecurityUtils
import com.example.core.security.CredentialVault
import com.example.core.security.RemoteProviderType
import com.example.domain.model.AheadBehind
import com.example.domain.model.BranchInfo
import com.example.domain.model.CommitItem
import com.example.domain.model.ConflictResolution
import com.example.domain.model.GitError
import com.example.domain.model.GitProgress
import com.example.domain.model.GitResult
import com.example.domain.git.PatchApplyStepResult
import com.example.domain.git.PatchParseResult
import com.example.domain.git.UnifiedPatchApplier
import com.example.domain.model.PatchApplyOutcome
import com.example.domain.model.PullOutcome
import com.example.domain.model.PushOutcome
import com.example.domain.model.RefBadge
import com.example.domain.model.RepoFileEntry
import com.example.domain.model.StashEntry
import com.example.domain.model.WorkingTreeStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.eclipse.jgit.api.CheckoutCommand
import org.eclipse.jgit.api.CreateBranchCommand
import org.eclipse.jgit.api.Git
import org.eclipse.jgit.api.ListBranchCommand
import org.eclipse.jgit.api.MergeCommand
import org.eclipse.jgit.api.MergeResult
import org.eclipse.jgit.api.ResetCommand
import org.eclipse.jgit.diff.DiffEntry
import org.eclipse.jgit.diff.DiffFormatter
import org.eclipse.jgit.lib.BranchTrackingStatus
import org.eclipse.jgit.lib.Constants
import org.eclipse.jgit.lib.ObjectId
import org.eclipse.jgit.lib.PersonIdent
import org.eclipse.jgit.lib.ProgressMonitor
import org.eclipse.jgit.lib.Repository
import org.eclipse.jgit.revwalk.RevCommit
import org.eclipse.jgit.revwalk.RevSort
import org.eclipse.jgit.revwalk.RevWalk
import org.eclipse.jgit.transport.CredentialsProvider
import org.eclipse.jgit.transport.RefSpec
import org.eclipse.jgit.transport.RemoteRefUpdate
import org.eclipse.jgit.transport.TagOpt
import org.eclipse.jgit.transport.UsernamePasswordCredentialsProvider
import org.eclipse.jgit.treewalk.CanonicalTreeParser
import org.eclipse.jgit.treewalk.EmptyTreeIterator
import org.eclipse.jgit.treewalk.filter.PathFilter
import org.eclipse.jgit.api.errors.PatchApplyException
import org.eclipse.jgit.api.errors.PatchFormatException
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.charset.StandardCharsets
import java.util.concurrent.ConcurrentHashMap

interface GitAuthProvider {
    suspend fun credentialsFor(remoteUrl: String, authKeyId: String?): CredentialsProvider?
}

class PatAuthProvider(
    private val vault: CredentialVault,
) : GitAuthProvider {
    override suspend fun credentialsFor(
        remoteUrl: String,
        authKeyId: String?,
    ): CredentialsProvider? {
        if (authKeyId.isNullOrBlank()) return null
        val meta = vault.getCredentialById(authKeyId)
        val token = vault.getToken(authKeyId) ?: return null
        val username = when {
            !meta?.usernameHint.isNullOrBlank() -> meta!!.usernameHint
            meta?.providerType == RemoteProviderType.GITLAB || remoteUrl.contains("gitlab", ignoreCase = true) -> "oauth2"
            else -> "x-access-token"
        }
        return UsernamePasswordCredentialsProvider(username, token)
    }
}

class RepoLockManager {
    private val locks = ConcurrentHashMap<String, Mutex>()
    fun lockFor(repoId: String): Mutex = locks.getOrPut(repoId) { Mutex() }
}

class ThrottledProgressMonitor(
    private val isActive: () -> Boolean,
    private val onProgress: (GitProgress) -> Unit,
    private val minIntervalMs: Long = 100L,
) : ProgressMonitor {
    private var currentTask: String = "Preparing…"
    private var totalWork: Int = ProgressMonitor.UNKNOWN
    private var completedWork: Int = 0
    private var lastEmitMs: Long = 0L

    override fun start(totalTasks: Int) = Unit

    override fun beginTask(title: String?, totalWork: Int) {
        currentTask = title?.takeIf { it.isNotBlank() } ?: "Working…"
        this.totalWork = totalWork
        this.completedWork = 0
        emit(force = true)
    }

    override fun update(completed: Int) {
        completedWork += completed
        emit(force = false)
    }

    override fun endTask() {
        if (totalWork > 0) completedWork = totalWork
        emit(force = true)
    }

    override fun isCancelled(): Boolean = !isActive()

    override fun showDuration(enabled: Boolean) = Unit

    private fun emit(force: Boolean) {
        val now = System.currentTimeMillis()
        if (!force && (now - lastEmitMs) < minIntervalMs) return
        lastEmitMs = now
        val fraction = if (totalWork > 0) {
            (completedWork.toFloat() / totalWork.toFloat()).coerceIn(0f, 1f)
        } else {
            null
        }
        val detail = if (totalWork > 0) "$completedWork / $totalWork" else if (completedWork > 0) "$completedWork items" else null
        onProgress(
            GitProgress(
                taskTitle = currentTask,
                completed = completedWork,
                total = totalWork.takeIf { it > 0 },
                fraction = fraction,
                detail = detail,
            ),
        )
    }
}

class JGitRepositoryImpl(
    private val authProvider: GitAuthProvider,
    private val lockManager: RepoLockManager = RepoLockManager(),
) {
    suspend fun cloneRepo(
        repoId: String,
        remoteUrl: String,
        destDir: File,
        branch: String?,
        authKeyId: String?,
        shallow: Boolean,
        isActive: () -> Boolean,
        onProgress: (GitProgress) -> Unit,
    ): GitResult<Triple<String, String, String>> = withContext(Dispatchers.IO) {
        val cleanUrl = SecurityUtils.validateHttpsRepoUrl(remoteUrl)
            ?: return@withContext GitResult.Failure(GitError.Validation("Only HTTPS URLs without embedded credentials are allowed."))

        lockManager.lockFor(repoId).withLock {
            try {
                if (destDir.exists()) destDir.deleteRecursively()
                destDir.mkdirs()
                val creds = authProvider.credentialsFor(cleanUrl, authKeyId)
                val cmd = Git.cloneRepository()
                    .setURI(cleanUrl)
                    .setDirectory(destDir)
                    .setCredentialsProvider(creds)
                    .setProgressMonitor(ThrottledProgressMonitor(isActive, onProgress))
                if (!branch.isNullOrBlank()) {
                    cmd.setBranch(branch.trim())
                }
                if (shallow) {
                    cmd.setDepth(1)
                } else {
                    cmd.setCloneAllBranches(true)
                }
                cmd.call().use { git ->
                    val repo = git.repository
                    // Ensure fetch refspec always tracks all branches on origin
                    repo.config.setString("remote", "origin", "fetch", "+refs/heads/*:refs/remotes/origin/*")
                    repo.config.save()
                    val currentBranch = repo.branch ?: branch?.ifBlank { "main" } ?: "main"
                    val headSha = repo.resolve(Constants.HEAD)?.name.orEmpty()
                    GitResult.Success(Triple(currentBranch, currentBranch, headSha))
                }
            } catch (t: Throwable) {
                if (destDir.exists()) destDir.deleteRecursively()
                GitResult.Failure(GitErrorMapper.map(t))
            }
        }
    }

    suspend fun fetchRepo(
        repoId: String,
        repoDir: File,
        remoteUrl: String,
        authKeyId: String?,
        isActive: () -> Boolean,
        onProgress: (GitProgress) -> Unit,
    ): GitResult<AheadBehind> = withContext(Dispatchers.IO) {
        lockManager.lockFor(repoId).withLock {
            try {
                Git.open(repoDir).use { git ->
                    val creds = authProvider.credentialsFor(remoteUrl, authKeyId)
                    git.fetch()
                        .setCredentialsProvider(creds)
                        .setRefSpecs(RefSpec("+refs/heads/*:refs/remotes/origin/*"))
                        .setTagOpt(TagOpt.FETCH_TAGS)
                        .setRemoveDeletedRefs(true)
                        .setProgressMonitor(ThrottledProgressMonitor(isActive, onProgress))
                        .call()
                    val ab = computeAheadBehind(git.repository)
                    GitResult.Success(ab)
                }
            } catch (t: Throwable) {
                GitResult.Failure(GitErrorMapper.map(t))
            }
        }
    }

    /**
     * Fetches a single remote branch ref directly into `refs/remotes/origin/<name>` without touching HEAD
     * or the working tree. Works cleanly on shallow clones as well as full clones.
     */
    suspend fun fetchSingleBranch(
        repoId: String,
        repoDir: File,
        remoteUrl: String,
        branchShortName: String,
        authKeyId: String?,
        isActive: () -> Boolean = { true },
        onProgress: (GitProgress) -> Unit = {},
    ): GitResult<String> = withContext(Dispatchers.IO) {
        val remoteBranch = branchShortName
            .removePrefix(Constants.R_REMOTES)
            .removePrefix(Constants.R_HEADS)
            .let { if (it.startsWith("origin/")) it.removePrefix("origin/") else it }
            .trim()
        if (remoteBranch.isEmpty()) {
            return@withContext GitResult.Failure(GitError.Validation("Invalid branch name."))
        }
        lockManager.lockFor(repoId).withLock {
            try {
                Git.open(repoDir).use { git ->
                    val creds = authProvider.credentialsFor(remoteUrl, authKeyId)
                    git.fetch()
                        .setCredentialsProvider(creds)
                        .setRefSpecs(RefSpec("+refs/heads/$remoteBranch:refs/remotes/origin/$remoteBranch"))
                        .setProgressMonitor(ThrottledProgressMonitor(isActive, onProgress))
                        .call()
                    val remoteSha = git.repository.resolve("refs/remotes/origin/$remoteBranch")?.name.orEmpty()
                    GitResult.Success(remoteSha)
                }
            } catch (t: Throwable) {
                GitResult.Failure(GitErrorMapper.map(t))
            }
        }
    }

    suspend fun pullFastForward(
        repoId: String,
        repoDir: File,
        remoteUrl: String,
        authKeyId: String?,
        isActive: () -> Boolean,
        onProgress: (GitProgress) -> Unit,
    ): GitResult<PullOutcome> = withContext(Dispatchers.IO) {
        lockManager.lockFor(repoId).withLock {
            try {
                Git.open(repoDir).use { git ->
                    val repo = git.repository
                    val oldHead = repo.resolve(Constants.HEAD)?.name.orEmpty()
                    val creds = authProvider.credentialsFor(remoteUrl, authKeyId)
                    val pullResult = git.pull()
                        .setFastForward(MergeCommand.FastForwardMode.FF_ONLY)
                        .setCredentialsProvider(creds)
                        .setProgressMonitor(ThrottledProgressMonitor(isActive, onProgress))
                        .call()

                    if (!pullResult.isSuccessful) {
                        val status = pullResult.mergeResult?.mergeStatus?.name ?: "FAILED"
                        return@withContext if (status.contains("CONFLICT") || status.contains("FAILED") || status.contains("ABORTED")) {
                            GitResult.Failure(
                                GitError.NonFastForward(
                                    "Cannot fast-forward pull ($status). Fetch first or review local changes.",
                                ),
                            )
                        } else {
                            GitResult.Failure(GitError.Unknown("Pull did not complete ($status)."))
                        }
                    }

                    val newHead = repo.resolve(Constants.HEAD)?.name.orEmpty()
                    val changedPaths = if (oldHead.isNotEmpty() && newHead.isNotEmpty() && oldHead != newHead) {
                        diffChangedPaths(repo, oldHead, newHead)
                    } else {
                        emptyList()
                    }
                    val commitsPulled = if (oldHead.isNotEmpty() && newHead.isNotEmpty() && oldHead != newHead) {
                        countCommitsBetween(repo, oldHead, newHead)
                    } else {
                        0
                    }
                    GitResult.Success(
                        PullOutcome(
                            oldHeadSha = oldHead,
                            newHeadSha = newHead,
                            changedPaths = changedPaths,
                            commitsPulled = commitsPulled,
                            upToDate = oldHead == newHead,
                        ),
                    )
                }
            } catch (t: Throwable) {
                GitResult.Failure(GitErrorMapper.map(t))
            }
        }
    }

    /**
     * Tries a fast-forward pull first; if branches have diverged, falls back to a standard merge.
     * Returns PullOutcome.hasConflicts = true when merge conflicts need manual resolution.
     */
    suspend fun pullWithMergeFallback(
        repoId: String,
        repoDir: File,
        remoteUrl: String,
        authKeyId: String?,
        isActive: () -> Boolean,
        onProgress: (GitProgress) -> Unit,
    ): GitResult<PullOutcome> = withContext(Dispatchers.IO) {
        lockManager.lockFor(repoId).withLock {
            try {
                Git.open(repoDir).use { git ->
                    val repo = git.repository
                    val oldHead = repo.resolve(Constants.HEAD)?.name.orEmpty()
                    val creds = authProvider.credentialsFor(remoteUrl, authKeyId)
                    val monitor = ThrottledProgressMonitor(isActive, onProgress)

                    val ffResult = git.pull()
                        .setFastForward(MergeCommand.FastForwardMode.FF_ONLY)
                        .setCredentialsProvider(creds)
                        .setProgressMonitor(monitor)
                        .call()

                    if (ffResult.isSuccessful) {
                        val newHead = repo.resolve(Constants.HEAD)?.name.orEmpty()
                        val changedPaths = if (oldHead.isNotEmpty() && newHead.isNotEmpty() && oldHead != newHead) {
                            diffChangedPaths(repo, oldHead, newHead)
                        } else emptyList()
                        val commitsPulled = if (oldHead.isNotEmpty() && newHead.isNotEmpty() && oldHead != newHead) {
                            countCommitsBetween(repo, oldHead, newHead)
                        } else 0
                        return@withContext GitResult.Success(
                            PullOutcome(
                                oldHeadSha = oldHead,
                                newHeadSha = newHead,
                                changedPaths = changedPaths,
                                commitsPulled = commitsPulled,
                                upToDate = oldHead == newHead,
                                merged = false,
                            ),
                        )
                    }

                    val ffStatus = ffResult.mergeResult?.mergeStatus
                    if (ffStatus == MergeResult.MergeStatus.ABORTED) {
                        // Diverged history — fall back to a regular merge commit
                        onProgress(GitProgress("Branches diverged — merging…"))
                        val mergePull = git.pull()
                            .setFastForward(MergeCommand.FastForwardMode.FF)
                            .setCredentialsProvider(creds)
                            .setProgressMonitor(monitor)
                            .call()

                        val mStatus = mergePull.mergeResult?.mergeStatus
                        if (mStatus == MergeResult.MergeStatus.CONFLICTING) {
                            val conflicted = git.status().call().conflicting.sorted()
                            return@withContext GitResult.Success(
                                PullOutcome(
                                    oldHeadSha = oldHead,
                                    newHeadSha = oldHead,
                                    changedPaths = conflicted,
                                    commitsPulled = 0,
                                    upToDate = false,
                                    merged = true,
                                    hasConflicts = true,
                                    conflictedPaths = conflicted,
                                ),
                            )
                        }
                        if (!mergePull.isSuccessful) {
                            val reason = mStatus?.name ?: "MERGE_FAILED"
                            return@withContext GitResult.Failure(
                                GitError.NonFastForward("Merge pull could not complete ($reason). Review local changes or stash first."),
                            )
                        }

                        val newHead = repo.resolve(Constants.HEAD)?.name.orEmpty()
                        val changedPaths = if (oldHead.isNotEmpty() && newHead.isNotEmpty() && oldHead != newHead) {
                            diffChangedPaths(repo, oldHead, newHead)
                        } else emptyList()
                        val commitsPulled = if (oldHead.isNotEmpty() && newHead.isNotEmpty() && oldHead != newHead) {
                            countCommitsBetween(repo, oldHead, newHead)
                        } else 0
                        return@withContext GitResult.Success(
                            PullOutcome(
                                oldHeadSha = oldHead,
                                newHeadSha = newHead,
                                changedPaths = changedPaths,
                                commitsPulled = commitsPulled,
                                upToDate = oldHead == newHead,
                                merged = true,
                            ),
                        )
                    }

                    val statusName = ffStatus?.name ?: "FAILED"
                    GitResult.Failure(
                        GitError.NonFastForward("Cannot pull ($statusName). Commit, stash, or discard local changes first."),
                    )
                }
            } catch (t: Throwable) {
                GitResult.Failure(GitErrorMapper.map(t))
            }
        }
    }

    suspend fun isMergeInProgress(repoDir: File): Boolean = withContext(Dispatchers.IO) {
        try {
            File(repoDir, ".git/MERGE_HEAD").exists()
        } catch (_: Exception) {
            false
        }
    }

    suspend fun resolveConflictFile(
        repoId: String,
        repoDir: File,
        path: String,
        resolution: ConflictResolution,
    ): GitResult<Unit> = withContext(Dispatchers.IO) {
        if (SecurityUtils.isInsideGitDir(path)) {
            return@withContext GitResult.Failure(GitError.Validation("Refusing to touch .git directory."))
        }
        lockManager.lockFor(repoId).withLock {
            try {
                Git.open(repoDir).use { git ->
                    val stage = if (resolution == ConflictResolution.OURS) {
                        CheckoutCommand.Stage.OURS
                    } else {
                        CheckoutCommand.Stage.THEIRS
                    }
                    try {
                        git.checkout()
                            .addPath(path)
                            .setStage(stage)
                            .call()
                        git.add().addFilepattern(path).call()
                    } catch (_: Exception) {
                        // One side may have deleted the file in the merge conflict
                        val targetFile = File(repoDir, path)
                        if (targetFile.exists()) {
                            git.add().addFilepattern(path).call()
                        } else {
                            git.rm().addFilepattern(path).call()
                        }
                    }
                }
                GitResult.Success(Unit)
            } catch (t: Throwable) {
                GitResult.Failure(GitErrorMapper.map(t))
            }
        }
    }

    suspend fun completeMergeCommit(
        repoId: String,
        repoDir: File,
        message: String,
        authorName: String,
        authorEmail: String,
    ): GitResult<String> = withContext(Dispatchers.IO) {
        if (authorName.isBlank() || authorEmail.isBlank()) {
            return@withContext GitResult.Failure(GitError.Validation("Set your Git author name and email in Settings first."))
        }
        lockManager.lockFor(repoId).withLock {
            try {
                Git.open(repoDir).use { git ->
                    val remaining = git.status().call().conflicting
                    if (remaining.isNotEmpty()) {
                        return@withContext GitResult.Failure(
                            GitError.Validation("Resolve all ${remaining.size} remaining conflict(s) before committing."),
                        )
                    }
                    val person = PersonIdent(authorName.trim(), authorEmail.trim())
                    val commitMsg = message.trim().ifBlank { "Merge remote-tracking branch" }
                    val rev = git.commit()
                        .setMessage(commitMsg)
                        .setAuthor(person)
                        .setCommitter(person)
                        .call()
                    GitResult.Success(rev.name)
                }
            } catch (t: Throwable) {
                GitResult.Failure(GitErrorMapper.map(t))
            }
        }
    }

    suspend fun abortMerge(repoId: String, repoDir: File): GitResult<Unit> = withContext(Dispatchers.IO) {
        lockManager.lockFor(repoId).withLock {
            try {
                Git.open(repoDir).use { git ->
                    git.reset()
                        .setMode(ResetCommand.ResetType.HARD)
                        .setRef(Constants.HEAD)
                        .call()
                    val gitDir = git.repository.directory
                    File(gitDir, "MERGE_HEAD").delete()
                    File(gitDir, "MERGE_MSG").delete()
                    File(gitDir, "MERGE_MODE").delete()
                }
                GitResult.Success(Unit)
            } catch (t: Throwable) {
                GitResult.Failure(GitErrorMapper.map(t))
            }
        }
    }

    suspend fun discardFile(repoId: String, repoDir: File, path: String): GitResult<Unit> = withContext(Dispatchers.IO) {
        if (SecurityUtils.isInsideGitDir(path)) {
            return@withContext GitResult.Failure(GitError.Validation("Refusing to modify .git directory."))
        }
        lockManager.lockFor(repoId).withLock {
            try {
                Git.open(repoDir).use { git ->
                    val st = git.status().call()
                    if (path in st.untracked) {
                        val file = File(repoDir, path)
                        if (file.canonicalPath.startsWith(repoDir.canonicalPath) && file.exists()) {
                            file.deleteRecursively()
                        }
                    } else {
                        try {
                            git.reset().addPath(path).call()
                        } catch (_: Exception) {
                        }
                        git.checkout()
                            .setStartPoint(Constants.HEAD)
                            .addPath(path)
                            .call()
                    }
                }
                GitResult.Success(Unit)
            } catch (t: Throwable) {
                GitResult.Failure(GitErrorMapper.map(t))
            }
        }
    }

    suspend fun discardAllChanges(repoId: String, repoDir: File): GitResult<Unit> = withContext(Dispatchers.IO) {
        lockManager.lockFor(repoId).withLock {
            try {
                Git.open(repoDir).use { git ->
                    git.reset()
                        .setMode(ResetCommand.ResetType.HARD)
                        .setRef(Constants.HEAD)
                        .call()
                    git.clean()
                        .setCleanDirectories(true)
                        .setIgnore(true)
                        .call()
                }
                GitResult.Success(Unit)
            } catch (t: Throwable) {
                GitResult.Failure(GitErrorMapper.map(t))
            }
        }
    }

    suspend fun listStashes(repoDir: File): List<StashEntry> = withContext(Dispatchers.IO) {
        try {
            Git.open(repoDir).use { git ->
                git.stashList().call().mapIndexed { idx, commit ->
                    StashEntry(
                        index = idx,
                        refName = "stash@{$idx}",
                        sha = commit.name,
                        shortMessage = commit.shortMessage.ifBlank { "WIP stash" },
                        authorName = commit.authorIdent?.name.orEmpty(),
                        timeEpochMs = commit.commitTime.toLong() * 1000L,
                    )
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    suspend fun createStash(
        repoId: String,
        repoDir: File,
        message: String,
        includeUntracked: Boolean = true,
    ): GitResult<String> = withContext(Dispatchers.IO) {
        lockManager.lockFor(repoId).withLock {
            try {
                Git.open(repoDir).use { git ->
                    val cmd = git.stashCreate()
                        .setIncludeUntracked(includeUntracked)
                    val trimmed = message.trim()
                    if (trimmed.isNotEmpty()) {
                        cmd.setWorkingDirectoryMessage(trimmed)
                        cmd.setIndexMessage(trimmed)
                    }
                    val stash = cmd.call()
                        ?: return@withContext GitResult.Failure(GitError.Validation("No uncommitted changes to stash."))
                    GitResult.Success(stash.name)
                }
            } catch (t: Throwable) {
                GitResult.Failure(GitErrorMapper.map(t))
            }
        }
    }

    suspend fun applyStash(
        repoId: String,
        repoDir: File,
        stashIndex: Int,
        dropAfter: Boolean = false,
    ): GitResult<Unit> = withContext(Dispatchers.IO) {
        lockManager.lockFor(repoId).withLock {
            try {
                Git.open(repoDir).use { git ->
                    git.stashApply()
                        .setStashRef("stash@{$stashIndex}")
                        .call()
                    if (dropAfter) {
                        git.stashDrop()
                            .setStashRef(stashIndex)
                            .call()
                    }
                }
                GitResult.Success(Unit)
            } catch (t: Throwable) {
                GitResult.Failure(GitErrorMapper.map(t))
            }
        }
    }

    suspend fun dropStash(
        repoId: String,
        repoDir: File,
        stashIndex: Int,
    ): GitResult<Unit> = withContext(Dispatchers.IO) {
        lockManager.lockFor(repoId).withLock {
            try {
                Git.open(repoDir).use { git ->
                    git.stashDrop()
                        .setStashRef(stashIndex)
                        .call()
                }
                GitResult.Success(Unit)
            } catch (t: Throwable) {
                GitResult.Failure(GitErrorMapper.map(t))
            }
        }
    }

    suspend fun deleteLocalBranch(
        repoId: String,
        repoDir: File,
        branchShortName: String,
        force: Boolean = true,
    ): GitResult<Unit> = withContext(Dispatchers.IO) {
        lockManager.lockFor(repoId).withLock {
            try {
                Git.open(repoDir).use { git ->
                    val current = git.repository.branch
                    if (current == branchShortName) {
                        return@withContext GitResult.Failure(
                            GitError.Validation("Cannot delete the active branch ($current). Switch to another branch first."),
                        )
                    }
                    git.branchDelete()
                        .setBranchNames(branchShortName)
                        .setForce(force)
                        .call()
                }
                GitResult.Success(Unit)
            } catch (t: Throwable) {
                GitResult.Failure(GitErrorMapper.map(t))
            }
        }
    }

    suspend fun deleteRemoteBranch(
        repoId: String,
        repoDir: File,
        remoteUrl: String,
        branchShortName: String,
        authKeyId: String?,
        isActive: () -> Boolean = { true },
    ): GitResult<Unit> = withContext(Dispatchers.IO) {
        val cleanName = branchShortName
            .removePrefix(Constants.R_REMOTES)
            .removePrefix("origin/")
            .trim()
        if (cleanName.isBlank()) {
            return@withContext GitResult.Failure(GitError.Validation("Invalid remote branch name."))
        }
        lockManager.lockFor(repoId).withLock {
            try {
                Git.open(repoDir).use { git ->
                    val creds = authProvider.credentialsFor(remoteUrl, authKeyId)
                    val results = git.push()
                        .setRemote("origin")
                        .setRefSpecs(RefSpec(":refs/heads/$cleanName"))
                        .setCredentialsProvider(creds)
                        .setProgressMonitor(ThrottledProgressMonitor(isActive, {}))
                        .call()
                    val failed = results.flatMap { it.remoteUpdates }.firstOrNull {
                        it.status != RemoteRefUpdate.Status.OK && it.status != RemoteRefUpdate.Status.NON_EXISTING
                    }
                    if (failed != null) {
                        val reason = SecurityUtils.scrubTokens(failed.message ?: failed.status.name)
                        return@withContext GitResult.Failure(GitError.Unknown("Remote delete failed: $reason"))
                    }
                    // Also prune local tracking ref so branch disappears right away
                    try {
                        git.branchDelete()
                            .setBranchNames("${Constants.R_REMOTES}origin/$cleanName")
                            .setForce(true)
                            .call()
                    } catch (_: Exception) {
                    }
                }
                GitResult.Success(Unit)
            } catch (t: Throwable) {
                GitResult.Failure(GitErrorMapper.map(t))
            }
        }
    }

    suspend fun searchFiles(
        repoDir: File,
        query: String,
        limit: Int = 100,
    ): List<RepoFileEntry> = withContext(Dispatchers.IO) {
        val q = query.trim().lowercase()
        if (q.isEmpty() || !repoDir.exists()) return@withContext emptyList()
        val matches = mutableListOf<RepoFileEntry>()
        val rootPath = repoDir.canonicalPath.trimEnd(File.separatorChar) + File.separatorChar
        fun walk(dir: File) {
            if (matches.size >= limit) return
            val children = dir.listFiles() ?: return
            for (child in children) {
                if (matches.size >= limit) return
                if (child.name == ".git") continue
                val rel = try {
                    val canon = child.canonicalPath
                    if (!canon.startsWith(rootPath)) continue
                    canon.removePrefix(rootPath).replace(File.separatorChar, '/')
                } catch (_: Exception) {
                    continue
                }
                if (child.isDirectory) {
                    if (rel.lowercase().contains(q) || child.name.lowercase().contains(q)) {
                        matches.add(RepoFileEntry(child.name, rel, true, 0L, child.lastModified()))
                    }
                    walk(child)
                } else {
                    if (rel.lowercase().contains(q) || child.name.lowercase().contains(q)) {
                        matches.add(RepoFileEntry(child.name, rel, false, child.length(), child.lastModified()))
                    }
                }
            }
        }
        walk(repoDir)
        matches.sortedWith(compareBy<RepoFileEntry>({ !it.isDirectory }, { it.relativePath.lowercase() }))
    }

    suspend fun getLogPage(
        repoDir: File,
        skip: Int = 0,
        limit: Int = 50,
        branchRef: String? = null,
        excludeRef: String? = null,
    ): GitResult<List<CommitItem>> = withContext(Dispatchers.IO) {
        try {
            Git.open(repoDir).use { git ->
                val repo = git.repository
                val headId = repo.resolve(Constants.HEAD)
                val targetId = if (!branchRef.isNullOrBlank()) {
                    repo.resolve(branchRef) ?: return@withContext GitResult.Success(emptyList())
                } else {
                    headId ?: return@withContext GitResult.Success(emptyList())
                }
                val excludeId = if (!excludeRef.isNullOrBlank()) {
                    repo.resolve(excludeRef)
                } else {
                    null
                }
                val refsBySha = buildRefMap(repo, headId)
                val commits = mutableListOf<CommitItem>()
                RevWalk(repo).use { rw ->
                    rw.sort(RevSort.COMMIT_TIME_DESC)
                    rw.markStart(rw.parseCommit(targetId))
                    if (excludeId != null && excludeId != targetId) {
                        rw.markUninteresting(rw.parseCommit(excludeId))
                    }
                    var skipped = 0
                    for (commit in rw) {
                        if (skipped < skip) {
                            skipped++
                            continue
                        }
                        if (commits.size >= limit) break
                        val sha = commit.name
                        commits.add(
                            CommitItem(
                                sha = sha,
                                shortSha = sha.take(7),
                                shortMessage = commit.shortMessage.orEmpty(),
                                fullMessage = commit.fullMessage.orEmpty().trim(),
                                authorName = commit.authorIdent?.name.orEmpty().ifBlank { "Unknown" },
                                authorEmail = commit.authorIdent?.emailAddress.orEmpty(),
                                commitTimeEpochMs = commit.commitTime.toLong() * 1000L,
                                parentShas = commit.parents.map { it.name },
                                refs = refsBySha[sha].orEmpty(),
                            ),
                        )
                    }
                }
                GitResult.Success(commits)
            }
        } catch (t: Throwable) {
            GitResult.Failure(GitErrorMapper.map(t))
        }
    }

    suspend fun getDefaultBranchRef(repoDir: File): String? = withContext(Dispatchers.IO) {
        try {
            Git.open(repoDir).use { git ->
                val repo = git.repository
                val originHead = repo.exactRef("${Constants.R_REMOTES}origin/HEAD")
                if (originHead != null && originHead.isSymbolic) {
                    val target = originHead.target.name
                    val localEquiv = "${Constants.R_HEADS}${target.removePrefix("${Constants.R_REMOTES}origin/")}"
                    if (repo.resolve(localEquiv) != null) return@withContext localEquiv
                    if (repo.resolve(target) != null) return@withContext target
                }
                val candidates = listOf(
                    "${Constants.R_HEADS}main",
                    "${Constants.R_HEADS}master",
                    "${Constants.R_REMOTES}origin/main",
                    "${Constants.R_REMOTES}origin/master",
                )
                candidates.firstOrNull { repo.resolve(it) != null }
            }
        } catch (_: Exception) {
            null
        }
    }

    suspend fun getRawCommitDiff(
        repoDir: File,
        commitSha: String,
    ): GitResult<String> = withContext(Dispatchers.IO) {
        try {
            Git.open(repoDir).use { git ->
                val repo = git.repository
                val commitId = repo.resolve(commitSha)
                    ?: return@withContext GitResult.Failure(GitError.Validation("Commit not found: ${commitSha.take(7)}"))
                RevWalk(repo).use { revWalk ->
                    val commit = revWalk.parseCommit(commitId)
                    val out = ByteArrayOutputStream()
                    DiffFormatter(out).use { df ->
                        df.setRepository(repo)
                        df.setDetectRenames(true)
                        df.setContext(3)
                        val newTree = CanonicalTreeParser().apply {
                            repo.newObjectReader().use { reader -> reset(reader, commit.tree.id) }
                        }
                        if (commit.parentCount == 0) {
                            df.format(EmptyTreeIterator(), newTree)
                        } else {
                            val parent = revWalk.parseCommit(commit.getParent(0).id)
                            val oldTree = CanonicalTreeParser().apply {
                                repo.newObjectReader().use { reader -> reset(reader, parent.tree.id) }
                            }
                            df.format(oldTree, newTree)
                        }
                    }
                    GitResult.Success(out.toString(Charsets.UTF_8.name()))
                }
            }
        } catch (t: Throwable) {
            GitResult.Failure(GitErrorMapper.map(t))
        }
    }

    suspend fun getRawWorkingTreeDiff(
        repoDir: File,
        filePath: String?,
        staged: Boolean = false,
    ): GitResult<String> = withContext(Dispatchers.IO) {
        try {
            Git.open(repoDir).use { git ->
                val out = ByteArrayOutputStream()
                val cmd = git.diff()
                    .setOutputStream(out)
                    .setCached(staged)
                    .setContextLines(3)
                if (!filePath.isNullOrBlank()) {
                    cmd.setPathFilter(PathFilter.create(filePath))
                }
                cmd.call()
                GitResult.Success(out.toString(Charsets.UTF_8.name()))
            }
        } catch (t: Throwable) {
            GitResult.Failure(GitErrorMapper.map(t))
        }
    }

    suspend fun getWorkingTreeStatus(repoDir: File): GitResult<WorkingTreeStatus> = withContext(Dispatchers.IO) {
        try {
            Git.open(repoDir).use { git ->
                val st = git.status().call()
                val staged = (st.added + st.changed + st.removed).filterNot { SecurityUtils.isInsideGitDir(it) }.sorted()
                val modified = st.modified.filterNot { SecurityUtils.isInsideGitDir(it) }.sorted()
                val untracked = st.untracked.filterNot { SecurityUtils.isInsideGitDir(it) }.sorted()
                val deleted = st.missing.filterNot { SecurityUtils.isInsideGitDir(it) }.sorted()
                val conflicted = st.conflicting.sorted()
                GitResult.Success(WorkingTreeStatus(staged, modified, untracked, deleted, conflicted))
            }
        } catch (t: Throwable) {
            GitResult.Failure(GitErrorMapper.map(t))
        }
    }

    suspend fun stagePaths(repoId: String, repoDir: File, paths: List<String>): GitResult<Unit> = withContext(Dispatchers.IO) {
        lockManager.lockFor(repoId).withLock {
            try {
                Git.open(repoDir).use { git ->
                    val status = git.status().call()
                    val existingPaths = paths.filter { it !in status.missing && !SecurityUtils.isInsideGitDir(it) }
                    val deletedPaths = paths.filter { it in status.missing && !SecurityUtils.isInsideGitDir(it) }
                    if (existingPaths.isNotEmpty()) {
                        val add = git.add()
                        existingPaths.forEach { add.addFilepattern(it) }
                        add.call()
                    }
                    if (deletedPaths.isNotEmpty()) {
                        val rm = git.rm()
                        deletedPaths.forEach { rm.addFilepattern(it) }
                        rm.call()
                    }
                }
                GitResult.Success(Unit)
            } catch (t: Throwable) {
                GitResult.Failure(GitErrorMapper.map(t))
            }
        }
    }

    suspend fun unstagePaths(repoId: String, repoDir: File, paths: List<String>): GitResult<Unit> = withContext(Dispatchers.IO) {
        lockManager.lockFor(repoId).withLock {
            try {
                Git.open(repoDir).use { git ->
                    val reset = git.reset()
                    paths.filterNot { SecurityUtils.isInsideGitDir(it) }.forEach { reset.addPath(it) }
                    reset.call()
                }
                GitResult.Success(Unit)
            } catch (t: Throwable) {
                GitResult.Failure(GitErrorMapper.map(t))
            }
        }
    }

    suspend fun commit(
        repoId: String,
        repoDir: File,
        message: String,
        authorName: String,
        authorEmail: String,
    ): GitResult<String> = withContext(Dispatchers.IO) {
        if (message.isBlank()) {
            return@withContext GitResult.Failure(GitError.Validation("Commit message cannot be empty."))
        }
        if (authorName.isBlank() || authorEmail.isBlank()) {
            return@withContext GitResult.Failure(GitError.Validation("Set your Git author name and email in Settings first."))
        }
        lockManager.lockFor(repoId).withLock {
            try {
                Git.open(repoDir).use { git ->
                    val st = git.status().call()
                    val hasStaged = st.added.isNotEmpty() || st.changed.isNotEmpty() || st.removed.isNotEmpty()
                    if (!hasStaged) {
                        return@withContext GitResult.Failure(GitError.Validation("Stage at least one file before committing."))
                    }
                    val person = PersonIdent(authorName.trim(), authorEmail.trim())
                    val rev = git.commit()
                        .setMessage(message.trim())
                        .setAuthor(person)
                        .setCommitter(person)
                        .call()
                    GitResult.Success(rev.name)
                }
            } catch (t: Throwable) {
                GitResult.Failure(GitErrorMapper.map(t))
            }
        }
    }

    suspend fun push(
        repoId: String,
        repoDir: File,
        remoteUrl: String,
        authKeyId: String?,
        isActive: () -> Boolean,
        onProgress: (GitProgress) -> Unit,
    ): GitResult<PushOutcome> = withContext(Dispatchers.IO) {
        lockManager.lockFor(repoId).withLock {
            try {
                Git.open(repoDir).use { git ->
                    val creds = authProvider.credentialsFor(remoteUrl, authKeyId)
                    val results = git.push()
                        .setCredentialsProvider(creds)
                        .setProgressMonitor(ThrottledProgressMonitor(isActive, onProgress))
                        .call()
                    val updates = results.flatMap { it.remoteUpdates }
                    if (updates.isEmpty()) {
                        return@withContext GitResult.Success(
                            PushOutcome("UP_TO_DATE", upToDate = true, rejectedNonFastForward = false, summary = "Already up to date"),
                        )
                    }
                    val rejected = updates.firstOrNull {
                        it.status == RemoteRefUpdate.Status.REJECTED_NONFASTFORWARD
                    }
                    if (rejected != null) {
                        return@withContext GitResult.Failure(
                            GitError.NonFastForward("Push rejected (non-fast-forward). Pull or fetch remote changes first."),
                        )
                    }
                    val failed = updates.firstOrNull {
                        it.status != RemoteRefUpdate.Status.OK && it.status != RemoteRefUpdate.Status.UP_TO_DATE
                    }
                    if (failed != null) {
                        val reason = SecurityUtils.scrubTokens(failed.message ?: failed.status.name)
                        return@withContext GitResult.Failure(GitError.Unknown("Push failed: $reason"))
                    }
                    val allUpToDate = updates.all { it.status == RemoteRefUpdate.Status.UP_TO_DATE }
                    GitResult.Success(
                        PushOutcome(
                            status = if (allUpToDate) "UP_TO_DATE" else "OK",
                            upToDate = allUpToDate,
                            rejectedNonFastForward = false,
                            summary = if (allUpToDate) "Remote already up to date" else "Pushed successfully",
                        ),
                    )
                }
            } catch (t: Throwable) {
                GitResult.Failure(GitErrorMapper.map(t))
            }
        }
    }

    /**
     * Safely validates, applies, optionally stages and commits a parsed patch file against [repoDir].
     * Snapshots all targeted files beforehand so partial multi-file failures roll back cleanly without
     * affecting unrelated working tree edits.
     */
    suspend fun applyPatch(
        repoId: String,
        repoDir: File,
        parsedPatch: PatchParseResult,
        commitMessage: String,
        authorName: String,
        authorEmail: String,
        shouldCommit: Boolean,
    ): GitResult<PatchApplyOutcome> = withContext(Dispatchers.IO) {
        if (!parsedPatch.isValid) {
            return@withContext GitResult.Failure(
                GitError.Validation(parsedPatch.errorMessage ?: "Invalid patch file."),
            )
        }
        if (shouldCommit) {
            if (commitMessage.isBlank()) {
                return@withContext GitResult.Failure(GitError.Validation("Commit message cannot be empty."))
            }
            if (authorName.isBlank() || authorEmail.isBlank()) {
                return@withContext GitResult.Failure(
                    GitError.Validation("Enter a Git author name and email before committing."),
                )
            }
        }

        val repoRootCanonical = try {
            repoDir.canonicalFile
        } catch (t: Throwable) {
            return@withContext GitResult.Failure(GitErrorMapper.map(t))
        }
        val repoRootPath = repoRootCanonical.toPath()

        val candidateRelPaths = linkedSetOf<String>()
        for (fileSummary in parsedPatch.files) {
            val safeNew = com.example.domain.git.PatchParser.validateRelativePath(fileSummary.path)
                ?: return@withContext GitResult.Failure(
                    GitError.Validation("Unsafe path in patch: ${fileSummary.path}"),
                )
            val safeOld = com.example.domain.git.PatchParser.validateRelativePath(fileSummary.oldPath)
                ?: return@withContext GitResult.Failure(
                    GitError.Validation("Unsafe path in patch: ${fileSummary.oldPath}"),
                )
            candidateRelPaths.add(safeNew)
            candidateRelPaths.add(safeOld)
        }

        // Canonical path containment check to prevent symlink or traversal escapes
        for (rel in candidateRelPaths) {
            val resolved = try {
                File(repoRootCanonical, rel).canonicalFile
            } catch (t: Throwable) {
                return@withContext GitResult.Failure(GitError.Validation("Invalid path in patch: $rel"))
            }
            if (!resolved.toPath().startsWith(repoRootPath) || resolved == repoRootCanonical) {
                return@withContext GitResult.Failure(GitError.Validation("Unsafe path outside repository: $rel"))
            }
        }

        lockManager.lockFor(repoId).withLock {
            // Snapshot original file states for atomic rollback on failure
            val fileSnapshots = LinkedHashMap<String, ByteArray?>()
            val preExistingDirs = linkedSetOf<File>()
            for (rel in candidateRelPaths) {
                val target = File(repoRootCanonical, rel)
                fileSnapshots[rel] = if (target.isFile) {
                    try {
                        target.readBytes()
                    } catch (_: Throwable) {
                        null
                    }
                } else {
                    null
                }
                var parent = target.parentFile
                while (parent != null && parent != repoRootCanonical && parent.toPath().startsWith(repoRootPath)) {
                    if (parent.exists()) preExistingDirs.add(parent)
                    parent = parent.parentFile
                }
            }

            fun restoreSnapshots() {
                for ((rel, originalBytes) in fileSnapshots) {
                    val target = File(repoRootCanonical, rel)
                    try {
                        if (originalBytes != null) {
                            target.parentFile?.mkdirs()
                            target.writeBytes(originalBytes)
                        } else if (target.exists() && target.isFile) {
                            target.delete()
                        }
                    } catch (_: Throwable) {
                        // Best-effort rollback
                    }
                }
                // Remove empty directories created during failed apply
                for (rel in candidateRelPaths) {
                    var parent = File(repoRootCanonical, rel).parentFile
                    while (parent != null && parent != repoRootCanonical && parent.toPath().startsWith(repoRootPath)) {
                        if (parent !in preExistingDirs && parent.isDirectory && parent.listFiles().isNullOrEmpty()) {
                            parent.delete()
                        }
                        parent = parent.parentFile
                    }
                }
            }

            try {
                Git.open(repoDir).use { git ->
                    val updatedRelPaths = linkedSetOf<String>()
                    var jgitFailed = false
                    for (chunk in parsedPatch.patches) {
                        val patchBytes = chunk.unifiedDiffBody.toByteArray(StandardCharsets.UTF_8)
                        val applyResult = try {
                            git.apply()
                                .setPatch(ByteArrayInputStream(patchBytes))
                                .call()
                        } catch (_: PatchApplyException) {
                            jgitFailed = true
                            break
                        } catch (_: PatchFormatException) {
                            jgitFailed = true
                            break
                        }
                        for (updatedFile in applyResult.updatedFiles) {
                            val canon = updatedFile.canonicalFile
                            if (canon.toPath().startsWith(repoRootPath) && canon != repoRootCanonical) {
                                val rel = canon.relativeTo(repoRootCanonical).path.replace(File.separatorChar, '/')
                                if (!SecurityUtils.isInsideGitDir(rel)) {
                                    updatedRelPaths.add(rel)
                                }
                            }
                        }
                    }

                    // Fallback: handle CRLF/LF mismatch, shifted line offsets, stripped blank context lines,
                    // and trailing-whitespace differences while preserving each file's line endings.
                    if (jgitFailed) {
                        restoreSnapshots()
                        updatedRelPaths.clear()
                        when (val fallbackRes = UnifiedPatchApplier.apply(repoRootCanonical, parsedPatch.patches)) {
                            is PatchApplyStepResult.Success -> {
                                updatedRelPaths.addAll(fallbackRes.updatedRelativePaths.filterNot { SecurityUtils.isInsideGitDir(it) })
                            }
                            is PatchApplyStepResult.Failure -> {
                                restoreSnapshots()
                                return@withContext GitResult.Failure(GitError.Validation(fallbackRes.message))
                            }
                        }
                    }

                    val allTouched = (updatedRelPaths + candidateRelPaths)
                        .filterNot { SecurityUtils.isInsideGitDir(it) }
                        .distinct()

                    if (!shouldCommit) {
                        return@withContext GitResult.Success(
                            PatchApplyOutcome(
                                filesChanged = if (updatedRelPaths.isNotEmpty()) updatedRelPaths.toList() else allTouched,
                                commitSha = null,
                                pushed = false,
                                pushSummary = null,
                            ),
                        )
                    }

                    val statusBeforeStage = git.status().call()
                    val toAdd = mutableListOf<String>()
                    val toRm = mutableListOf<String>()
                    for (rel in allTouched) {
                        val existsOnDisk = File(repoRootCanonical, rel).isFile
                        when {
                            existsOnDisk && (
                                rel in statusBeforeStage.untracked ||
                                    rel in statusBeforeStage.modified ||
                                    rel in statusBeforeStage.added ||
                                    rel in statusBeforeStage.changed
                                ) -> toAdd.add(rel)
                            !existsOnDisk && (
                                rel in statusBeforeStage.missing ||
                                    rel in statusBeforeStage.removed
                                ) -> toRm.add(rel)
                        }
                    }
                    if (toAdd.isNotEmpty()) {
                        val add = git.add()
                        toAdd.forEach { add.addFilepattern(it) }
                        add.call()
                    }
                    if (toRm.isNotEmpty()) {
                        val rm = git.rm()
                        toRm.forEach { rm.addFilepattern(it) }
                        rm.call()
                    }

                    val statusAfterStage = git.status().call()
                    val stagedForPatch = (statusAfterStage.added + statusAfterStage.changed + statusAfterStage.removed)
                        .filter { it in allTouched }
                        .distinct()
                    if (stagedForPatch.isEmpty()) {
                        return@withContext GitResult.Failure(
                            GitError.Validation("Patch produced no changes to commit (files may already match the patch)."),
                        )
                    }

                    val person = PersonIdent(authorName.trim(), authorEmail.trim())
                    val rev = git.commit()
                        .setMessage(commitMessage.trim())
                        .setAuthor(person)
                        .setCommitter(person)
                        .call()

                    GitResult.Success(
                        PatchApplyOutcome(
                            filesChanged = stagedForPatch,
                            commitSha = rev.name,
                            pushed = false,
                            pushSummary = null,
                        ),
                    )
                }
            } catch (t: Throwable) {
                restoreSnapshots()
                GitResult.Failure(GitErrorMapper.map(t))
            }
        }
    }

    suspend fun listBranches(repoDir: File): GitResult<List<BranchInfo>> = withContext(Dispatchers.IO) {
        try {
            Git.open(repoDir).use { git ->
                val current = git.repository.branch
                val allRefs = git.branchList()
                    .setListMode(ListBranchCommand.ListMode.ALL)
                    .call()
                val localNames = mutableSetOf<String>()
                val locals = mutableListOf<BranchInfo>()
                val remotes = mutableListOf<BranchInfo>()

                for (ref in allRefs) {
                    val name = ref.name
                    if (name.startsWith(Constants.R_HEADS)) {
                        val short = name.removePrefix(Constants.R_HEADS)
                        localNames.add(short)
                        locals.add(
                            BranchInfo(
                                fullName = name,
                                shortName = short,
                                isCurrent = short == current,
                                isRemote = false,
                                headSha = ref.objectId?.name.orEmpty(),
                            ),
                        )
                    } else if (name.startsWith(Constants.R_REMOTES) && !name.endsWith("/HEAD")) {
                        val shortRemote = name.removePrefix(Constants.R_REMOTES)
                        val strippedLocal = shortRemote.substringAfter('/', shortRemote)
                        // Only show remote branches that don't already have a local branch with the same name
                        if (strippedLocal !in localNames) {
                            remotes.add(
                                BranchInfo(
                                    fullName = name,
                                    shortName = shortRemote,
                                    isCurrent = false,
                                    isRemote = true,
                                    headSha = ref.objectId?.name.orEmpty(),
                                ),
                            )
                        }
                    }
                }
                val combined = locals.sortedWith(compareByDescending<BranchInfo> { it.isCurrent }.thenBy { it.shortName }) +
                    remotes.sortedBy { it.shortName }
                GitResult.Success(combined)
            }
        } catch (t: Throwable) {
            GitResult.Failure(GitErrorMapper.map(t))
        }
    }

    suspend fun getLatestCommit(repoDir: File): CommitItem? = withContext(Dispatchers.IO) {
        try {
            Git.open(repoDir).use { git ->
                val headId = git.repository.resolve(Constants.HEAD) ?: return@withContext null
                val c = git.log().add(headId).setMaxCount(1).call().firstOrNull() ?: return@withContext null
                CommitItem(
                    sha = c.name,
                    shortSha = c.name.take(7),
                    shortMessage = c.shortMessage,
                    fullMessage = c.fullMessage.trim(),
                    authorName = c.authorIdent.name,
                    authorEmail = c.authorIdent.emailAddress,
                    commitTimeEpochMs = c.commitTime.toLong() * 1000L,
                    parentShas = c.parents.map { it.name },
                )
            }
        } catch (_: Exception) {
            null
        }
    }

    suspend fun getBranchesOverview(repoDir: File): GitResult<List<com.example.domain.model.BranchOverviewItem>> =
        withContext(Dispatchers.IO) {
            try {
                val listed = (listBranches(repoDir) as? GitResult.Success)?.data ?: emptyList()
                val baseRef = getDefaultBranchRef(repoDir)
                Git.open(repoDir).use { git ->
                    val repo = git.repository
                    val baseId = baseRef?.let { repo.resolve(it) }
                    val headId = repo.resolve(Constants.HEAD)
                    val refMap = buildRefMap(repo, headId)
                    RevWalk(repo).use { rw ->
                        val items = listed.map { b ->
                            val tipId = repo.resolve(b.fullName)
                            val latest = tipId?.let {
                                val c = rw.parseCommit(it)
                                CommitItem(
                                    sha = c.name,
                                    shortSha = c.name.take(7),
                                    shortMessage = c.shortMessage.orEmpty(),
                                    fullMessage = c.fullMessage.orEmpty().trim(),
                                    authorName = c.authorIdent?.name.orEmpty().ifBlank { "Unknown" },
                                    authorEmail = c.authorIdent?.emailAddress.orEmpty(),
                                    commitTimeEpochMs = c.commitTime.toLong() * 1000L,
                                    parentShas = c.parents.map { p -> p.name },
                                    refs = refMap[c.name].orEmpty(),
                                )
                            }
                            val tracking = if (!b.isRemote) {
                                try {
                                    BranchTrackingStatus.of(repo, b.shortName)
                                } catch (_: Exception) {
                                    null
                                }
                            } else {
                                null
                            }
                            val isBase = baseRef != null && b.fullName == baseRef
                            val uniqueVsBase = if (!isBase && baseId != null && tipId != null && baseId != tipId) {
                                countCommitsBetween(repo, baseId.name, tipId.name)
                            } else {
                                0
                            }
                            val remoteHeadSha = if (b.isRemote) {
                                b.headSha
                            } else {
                                try {
                                    repo.resolve("${Constants.R_REMOTES}origin/${b.shortName}")?.name
                                } catch (_: Exception) {
                                    null
                                }
                            }
                            com.example.domain.model.BranchOverviewItem(
                                branch = b,
                                latestCommit = latest,
                                aheadCount = tracking?.aheadCount ?: 0,
                                behindCount = tracking?.behindCount ?: 0,
                                uniqueCommitsVsBase = uniqueVsBase,
                                isBaseBranch = isBase,
                                remoteHeadSha = remoteHeadSha,
                            )
                        }
                        GitResult.Success(items)
                    }
                }
            } catch (t: Throwable) {
                GitResult.Failure(GitErrorMapper.map(t))
            }
        }

    suspend fun getTimelineCommitsBundle(
        repoDir: File,
        baseLimit: Int = 80,
        perBranchLimit: Int = 25,
    ): Pair<List<CommitItem>, Map<String, List<CommitItem>>> = withContext(Dispatchers.IO) {
        try {
            val baseRef = getDefaultBranchRef(repoDir)
            val listed = (listBranches(repoDir) as? GitResult.Success)?.data ?: emptyList()
            Git.open(repoDir).use { git ->
                val repo = git.repository
                val headId = repo.resolve(Constants.HEAD)
                val refMap = buildRefMap(repo, headId)
                val baseId = (baseRef?.let { repo.resolve(it) }) ?: headId

                val baseCommits = mutableListOf<CommitItem>()
                if (baseId != null) {
                    RevWalk(repo).use { rw ->
                        rw.sort(RevSort.COMMIT_TIME_DESC)
                        rw.markStart(rw.parseCommit(baseId))
                        for (c in rw) {
                            if (baseCommits.size >= baseLimit) break
                            baseCommits.add(
                                CommitItem(
                                    sha = c.name,
                                    shortSha = c.name.take(7),
                                    shortMessage = c.shortMessage.orEmpty(),
                                    fullMessage = c.fullMessage.orEmpty().trim(),
                                    authorName = c.authorIdent?.name.orEmpty().ifBlank { "Unknown" },
                                    authorEmail = c.authorIdent?.emailAddress.orEmpty(),
                                    commitTimeEpochMs = c.commitTime.toLong() * 1000L,
                                    parentShas = c.parents.map { p -> p.name },
                                    refs = refMap[c.name].orEmpty(),
                                ),
                            )
                        }
                    }
                }

                val perBranch = mutableMapOf<String, List<CommitItem>>()
                for (b in listed) {
                    if (b.fullName == baseRef) continue
                    val tipId = repo.resolve(b.fullName) ?: continue
                    val items = mutableListOf<CommitItem>()
                    RevWalk(repo).use { rw ->
                        rw.sort(RevSort.COMMIT_TIME_DESC)
                        rw.markStart(rw.parseCommit(tipId))
                        if (baseId != null && baseId != tipId) {
                            rw.markUninteresting(rw.parseCommit(baseId))
                        }
                        for (c in rw) {
                            if (items.size >= perBranchLimit) break
                            items.add(
                                CommitItem(
                                    sha = c.name,
                                    shortSha = c.name.take(7),
                                    shortMessage = c.shortMessage.orEmpty(),
                                    fullMessage = c.fullMessage.orEmpty().trim(),
                                    authorName = c.authorIdent?.name.orEmpty().ifBlank { "Unknown" },
                                    authorEmail = c.authorIdent?.emailAddress.orEmpty(),
                                    commitTimeEpochMs = c.commitTime.toLong() * 1000L,
                                    parentShas = c.parents.map { p -> p.name },
                                    refs = refMap[c.name].orEmpty(),
                                ),
                            )
                        }
                    }
                    perBranch[b.fullName] = items
                }
                baseCommits to perBranch
            }
        } catch (_: Exception) {
            emptyList<CommitItem>() to emptyMap()
        }
    }

    suspend fun checkoutBranch(
        repoId: String,
        repoDir: File,
        branchName: String,
        isRemote: Boolean = false,
    ): GitResult<Pair<String, String>> = withContext(Dispatchers.IO) {
        lockManager.lockFor(repoId).withLock {
            try {
                Git.open(repoDir).use { git ->
                    val status = git.status().call()
                    val dirty = status.modified.isNotEmpty() || status.added.isNotEmpty() ||
                        status.changed.isNotEmpty() || status.removed.isNotEmpty()
                    if (dirty) {
                        return@withContext GitResult.Failure(
                            GitError.DirtyWorkingTree("Commit or discard local changes before switching branches."),
                        )
                    }
                    val targetLocalName = if (isRemote) {
                        branchName.removePrefix("refs/remotes/").substringAfter('/')
                    } else {
                        branchName
                    }
                    val alreadyLocal = git.repository.findRef("${Constants.R_HEADS}$targetLocalName") != null
                    if (isRemote && !alreadyLocal) {
                        val startPoint = if (branchName.startsWith(Constants.R_REMOTES)) {
                            branchName
                        } else {
                            "${Constants.R_REMOTES}$branchName"
                        }
                        git.checkout()
                            .setCreateBranch(true)
                            .setName(targetLocalName)
                            .setUpstreamMode(CreateBranchCommand.SetupUpstreamMode.TRACK)
                            .setStartPoint(startPoint)
                            .call()
                    } else {
                        git.checkout().setName(targetLocalName).call()
                    }
                    val newHead = git.repository.resolve(Constants.HEAD)?.name.orEmpty()
                    GitResult.Success(targetLocalName to newHead)
                }
            } catch (t: Throwable) {
                GitResult.Failure(GitErrorMapper.map(t))
            }
        }
    }

    suspend fun createAndCheckoutBranch(repoId: String, repoDir: File, newBranchName: String): GitResult<String> = withContext(Dispatchers.IO) {
        val clean = newBranchName.trim()
        if (clean.isEmpty() || clean.contains(' ')) {
            return@withContext GitResult.Failure(GitError.Validation("Branch name cannot be empty or contain spaces."))
        }
        lockManager.lockFor(repoId).withLock {
            try {
                Git.open(repoDir).use { git ->
                    git.checkout().setCreateBranch(true).setName(clean).call()
                    GitResult.Success(git.repository.resolve(Constants.HEAD)?.name.orEmpty())
                }
            } catch (t: Throwable) {
                GitResult.Failure(GitErrorMapper.map(t))
            }
        }
    }

    suspend fun getAheadBehind(repoDir: File): AheadBehind = withContext(Dispatchers.IO) {
        try {
            Git.open(repoDir).use { computeAheadBehind(it.repository) }
        } catch (_: Exception) {
            AheadBehind(0, 0)
        }
    }

    /**
     * Lists incoming commits (including full commit descriptions) and changed file paths
     * on the tracked remote branch that are not yet in local HEAD.
     */
    suspend fun getIncomingUpdates(
        repoDir: File,
        limit: Int = 25,
    ): GitResult<com.example.domain.model.IncomingUpdatesInfo> = withContext(Dispatchers.IO) {
        try {
            Git.open(repoDir).use { git ->
                val repo = git.repository
                val branch = repo.branch ?: return@withContext GitResult.Success(
                    com.example.domain.model.IncomingUpdatesInfo("", emptyList(), emptyList()),
                )
                val tracking = BranchTrackingStatus.of(repo, branch)
                val remoteRefName = tracking?.remoteTrackingBranch
                    ?: "refs/remotes/origin/$branch"
                val remoteId = repo.resolve(remoteRefName)
                val headId = repo.resolve(Constants.HEAD)
                if (remoteId == null || headId == null || remoteId == headId) {
                    return@withContext GitResult.Success(
                        com.example.domain.model.IncomingUpdatesInfo(
                            remoteRefName.removePrefix(Constants.R_REMOTES),
                            emptyList(),
                            emptyList(),
                        ),
                    )
                }

                val refMap = buildRefMap(repo, headId)
                val incoming = mutableListOf<CommitItem>()
                RevWalk(repo).use { rw ->
                    val remoteCommit = rw.parseCommit(remoteId)
                    val headCommit = rw.parseCommit(headId)
                    rw.markStart(remoteCommit)
                    rw.markUninteresting(headCommit)
                    var count = 0
                    for (c in rw) {
                        if (count >= limit) break
                        incoming.add(
                            CommitItem(
                                sha = c.name,
                                shortSha = c.name.take(7),
                                shortMessage = c.shortMessage,
                                fullMessage = c.fullMessage.trim(),
                                authorName = c.authorIdent.name,
                                authorEmail = c.authorIdent.emailAddress,
                                commitTimeEpochMs = c.commitTime.toLong() * 1000L,
                                parentShas = c.parents.map { it.name },
                                refs = refMap[c.name].orEmpty(),
                            ),
                        )
                        count += 1
                    }
                }
                val changedPaths = if (incoming.isNotEmpty()) {
                    diffChangedPaths(repo, headId.name, remoteId.name)
                } else {
                    emptyList()
                }
                GitResult.Success(
                    com.example.domain.model.IncomingUpdatesInfo(
                        remoteBranchName = remoteRefName.removePrefix(Constants.R_REMOTES),
                        commits = incoming,
                        changedFiles = changedPaths,
                    ),
                )
            }
        } catch (t: Throwable) {
            GitResult.Failure(GitErrorMapper.map(t))
        }
    }

    private fun computeAheadBehind(repo: Repository): AheadBehind {
        return try {
            val branch = repo.branch ?: return AheadBehind(0, 0)
            val tracking = BranchTrackingStatus.of(repo, branch) ?: return AheadBehind(0, 0)
            AheadBehind(tracking.aheadCount, tracking.behindCount)
        } catch (_: Exception) {
            AheadBehind(0, 0)
        }
    }

    private fun buildRefMap(repo: Repository, headId: ObjectId?): Map<String, List<RefBadge>> {
        val map = mutableMapOf<String, MutableList<RefBadge>>()
        val currentBranch = try { repo.branch } catch (_: Exception) { null }
        for (ref in repo.refDatabase.refs) {
            val targetId = repo.peel(ref).peeledObjectId ?: ref.objectId ?: continue
            val sha = targetId.name
            val name = ref.name
            when {
                name == Constants.HEAD -> continue
                name.startsWith(Constants.R_HEADS) -> {
                    val short = name.removePrefix(Constants.R_HEADS)
                    map.getOrPut(sha) { mutableListOf() }.add(
                        RefBadge(short, isHead = short == currentBranch && sha == headId?.name),
                    )
                }
                name.startsWith(Constants.R_TAGS) -> {
                    val short = name.removePrefix(Constants.R_TAGS)
                    map.getOrPut(sha) { mutableListOf() }.add(RefBadge(short, isTag = true))
                }
                name.startsWith(Constants.R_REMOTES) -> {
                    val short = name.removePrefix(Constants.R_REMOTES)
                    if (!short.endsWith("/HEAD")) {
                        map.getOrPut(sha) { mutableListOf() }.add(RefBadge(short, isRemote = true))
                    }
                }
            }
        }
        return map
    }

    private fun diffChangedPaths(repo: Repository, oldSha: String, newSha: String): List<String> {
        return try {
            val oldId = repo.resolve(oldSha) ?: return emptyList()
            val newId = repo.resolve(newSha) ?: return emptyList()
            RevWalk(repo).use { rw ->
                val oldCommit = rw.parseCommit(oldId)
                val newCommit = rw.parseCommit(newId)
                val out = ByteArrayOutputStream()
                DiffFormatter(out).use { df ->
                    df.setRepository(repo)
                    val oldTree = CanonicalTreeParser().apply {
                        repo.newObjectReader().use { reset(it, oldCommit.tree.id) }
                    }
                    val newTree = CanonicalTreeParser().apply {
                        repo.newObjectReader().use { reset(it, newCommit.tree.id) }
                    }
                    df.scan(oldTree, newTree)
                        .flatMap { entry ->
                            when (entry.changeType) {
                                DiffEntry.ChangeType.DELETE -> listOf(entry.oldPath)
                                DiffEntry.ChangeType.RENAME -> listOf(entry.oldPath, entry.newPath)
                                else -> listOf(entry.newPath)
                            }
                        }
                        .filterNot { it == DiffEntry.DEV_NULL || SecurityUtils.isInsideGitDir(it) }
                        .distinct()
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun countCommitsBetween(repo: Repository, oldSha: String, newSha: String): Int {
        return try {
            val oldId = repo.resolve(oldSha) ?: return 0
            val newId = repo.resolve(newSha) ?: return 0
            RevWalk(repo).use { rw ->
                rw.markStart(rw.parseCommit(newId))
                rw.markUninteresting(rw.parseCommit(oldId))
                var count = 0
                for (@Suppress("UNUSED_VARIABLE") c: RevCommit in rw) {
                    count++
                    if (count >= 999) break
                }
                count
            }
        } catch (_: Exception) {
            0
        }
    }
}
