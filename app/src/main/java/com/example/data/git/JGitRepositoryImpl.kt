package com.example.data.git

import com.example.core.common.SecurityUtils
import com.example.core.security.CredentialVault
import com.example.core.security.RemoteProviderType
import com.example.domain.model.AheadBehind
import com.example.domain.model.BranchInfo
import com.example.domain.model.CommitItem
import com.example.domain.model.GitError
import com.example.domain.model.GitProgress
import com.example.domain.model.GitResult
import com.example.domain.model.PullOutcome
import com.example.domain.model.PushOutcome
import com.example.domain.model.RefBadge
import com.example.domain.model.WorkingTreeStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.eclipse.jgit.api.Git
import org.eclipse.jgit.api.MergeCommand
import org.eclipse.jgit.diff.DiffEntry
import org.eclipse.jgit.diff.DiffFormatter
import org.eclipse.jgit.lib.BranchTrackingStatus
import org.eclipse.jgit.lib.Constants
import org.eclipse.jgit.lib.ObjectId
import org.eclipse.jgit.lib.PersonIdent
import org.eclipse.jgit.lib.ProgressMonitor
import org.eclipse.jgit.lib.Repository
import org.eclipse.jgit.revwalk.RevCommit
import org.eclipse.jgit.revwalk.RevWalk
import org.eclipse.jgit.transport.CredentialsProvider
import org.eclipse.jgit.transport.RemoteRefUpdate
import org.eclipse.jgit.transport.UsernamePasswordCredentialsProvider
import org.eclipse.jgit.treewalk.CanonicalTreeParser
import org.eclipse.jgit.treewalk.EmptyTreeIterator
import org.eclipse.jgit.treewalk.filter.PathFilter
import java.io.ByteArrayOutputStream
import java.io.File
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
                }
                cmd.call().use { git ->
                    val repo = git.repository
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

    suspend fun getLogPage(
        repoDir: File,
        skip: Int = 0,
        limit: Int = 50,
        branchRef: String? = null,
    ): GitResult<List<CommitItem>> = withContext(Dispatchers.IO) {
        try {
            Git.open(repoDir).use { git ->
                val repo = git.repository
                val headId = repo.resolve(Constants.HEAD)
                val refsBySha = buildRefMap(repo, headId)
                val cmd = git.log().setSkip(skip).setMaxCount(limit)
                if (!branchRef.isNullOrBlank()) {
                    repo.resolve(branchRef)?.let { cmd.add(it) }
                } else {
                    cmd.all()
                }
                val commits = cmd.call().map { commit ->
                    val sha = commit.name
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
                    )
                }
                GitResult.Success(commits)
            }
        } catch (t: Throwable) {
            GitResult.Failure(GitErrorMapper.map(t))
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

    suspend fun listBranches(repoDir: File): GitResult<List<BranchInfo>> = withContext(Dispatchers.IO) {
        try {
            Git.open(repoDir).use { git ->
                val current = git.repository.branch
                val local = git.branchList().call().map { ref ->
                    val short = Repository.shortenRefName(ref.name)
                    BranchInfo(
                        fullName = ref.name,
                        shortName = short,
                        isCurrent = short == current,
                        isRemote = false,
                        headSha = ref.objectId?.name.orEmpty(),
                    )
                }
                GitResult.Success(local.sortedWith(compareByDescending<BranchInfo> { it.isCurrent }.thenBy { it.shortName }))
            }
        } catch (t: Throwable) {
            GitResult.Failure(GitErrorMapper.map(t))
        }
    }

    suspend fun checkoutBranch(repoId: String, repoDir: File, branchName: String): GitResult<String> = withContext(Dispatchers.IO) {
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
                    git.checkout().setName(branchName).call()
                    val newHead = git.repository.resolve(Constants.HEAD)?.name.orEmpty()
                    GitResult.Success(newHead)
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
