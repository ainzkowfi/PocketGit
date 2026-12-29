package com.example.data.service

import android.content.Context
import android.net.Uri
import com.example.core.common.SecurityUtils
import com.example.core.database.RepositoryDao
import com.example.core.database.RepositoryEntity
import com.example.core.database.SyncLogDao
import com.example.core.database.SyncLogEntity
import com.example.data.git.JGitRepositoryImpl
import com.example.data.sync.BranchMirrorLink
import com.example.data.sync.BranchMirrorStore
import com.example.data.sync.SafSyncEngineImpl
import com.example.domain.git.PatchParser
import com.example.domain.model.ConflictChoice
import com.example.domain.model.GitError
import com.example.domain.model.GitResult
import com.example.domain.model.JobOperation
import com.example.domain.model.RepoJobState
import com.example.domain.model.SyncPlan
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

class GitJobCoordinator(
    private val context: Context,
    private val repositoryDao: RepositoryDao,
    private val syncLogDao: SyncLogDao,
    private val gitRepo: JGitRepositoryImpl,
    private val safSyncEngine: SafSyncEngineImpl,
    private val branchMirrorStore: BranchMirrorStore,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val handles = ConcurrentHashMap<String, Job>()

    private val _activeJobs = MutableStateFlow<Map<String, RepoJobState>>(emptyMap())
    val activeJobs: StateFlow<Map<String, RepoJobState>> = _activeJobs.asStateFlow()

    private val _events = MutableSharedFlow<String>(extraBufferCapacity = 16)
    val events: SharedFlow<String> = _events.asSharedFlow()

    val reposRootDir: File get() = File(context.filesDir, "repos").apply { mkdirs() }

    fun cancel(repoId: String) {
        val current = _activeJobs.value[repoId]
        if (current is RepoJobState.Running) {
            setJobState(repoId, RepoJobState.Cancelling(repoId, current.repoName))
        }
        handles[repoId]?.cancel()
    }

    fun clearTerminalState(repoId: String) {
        _activeJobs.update { map ->
            val st = map[repoId]
            if (st is RepoJobState.Succeeded || st is RepoJobState.Failed || st is RepoJobState.Cancelled) {
                map - repoId
            } else {
                map
            }
        }
    }

    fun startClone(
        remoteUrl: String,
        displayName: String,
        branch: String?,
        authKeyId: String?,
        safTreeUri: String?,
        safDisplayName: String?,
        shallow: Boolean,
        onComplete: (Boolean, String?) -> Unit = { _, _ -> },
    ) {
        val repoId = UUID.randomUUID().toString()
        val destDir = File(reposRootDir, repoId)
        val cleanName = displayName.trim().ifEmpty { SecurityUtils.extractRepoName(remoteUrl) }
        val startMs = System.currentTimeMillis()

        val job = scope.launch {
            updateRunning(repoId, cleanName, JobOperation.CLONE, "Preparing clone…", null, null)
            val result = gitRepo.cloneRepo(
                repoId = repoId,
                remoteUrl = remoteUrl,
                destDir = destDir,
                branch = branch,
                authKeyId = authKeyId,
                shallow = shallow,
                isActive = { isActive },
                onProgress = { p ->
                    updateRunning(repoId, cleanName, JobOperation.CLONE, p.taskTitle, p.detail, p.fraction)
                },
            )
            when (result) {
                is GitResult.Success -> {
                    val (defaultBr, currentBr, headSha) = result.data
                    val syncMode = if (!safTreeUri.isNullOrBlank()) {
                        RepositoryEntity.SYNC_MODE_MIRROR_TO_SAF
                    } else {
                        RepositoryEntity.SYNC_MODE_INTERNAL_ONLY
                    }
                    val entity = RepositoryEntity(
                        repoId = repoId,
                        displayName = cleanName,
                        remoteUrl = remoteUrl.trim(),
                        localPath = destDir.absolutePath,
                        defaultBranch = defaultBr,
                        currentBranch = currentBr,
                        headCommitSha = headSha,
                        safTreeUri = safTreeUri,
                        safDisplayName = safDisplayName,
                        syncMode = syncMode,
                        authKeyId = authKeyId,
                        lastFetchedEpochMs = System.currentTimeMillis(),
                        isShallow = shallow,
                    )
                    repositoryDao.upsert(entity)
                    safSyncEngine.recordInitialBaseline(repoId, destDir)

                    var safNote = ""
                    val workspaceRoot = branchMirrorStore.getWorkspaceRoot()
                    if (workspaceRoot != null) {
                        val exported = autoExportToWorkspace(
                            repo = entity,
                            branchFullName = "refs/heads/$currentBr",
                            branchShortName = currentBr,
                            exportRef = "refs/heads/$currentBr",
                            workspaceTreeUri = workspaceRoot.treeUri,
                            workspaceSubfolderName = workspaceRoot.rootFolderName,
                            forceFull = true,
                            isActiveCheck = { isActive },
                        )
                        if (exported != null) {
                            repositoryDao.update(entity.copy(lastSyncedCommitSha = headSha, safAccessLost = false))
                            safNote = " · ${exported.first} files saved to working directory"
                        } else {
                            safNote = " (working directory export failed)"
                        }
                    } else if (!safTreeUri.isNullOrBlank()) {
                        updateRunning(repoId, cleanName, JobOperation.SAF_SYNC, "Mirroring to folder…", null, null)
                        val relFiles = collectAllRelativeFiles(destDir)
                        when (val exportRes = safSyncEngine.exportSpecificPaths(
                            repoId, destDir, safTreeUri, relFiles,
                            isActive = { isActive },
                            onProgress = { p ->
                                updateRunning(repoId, cleanName, JobOperation.SAF_SYNC, p.taskTitle, p.detail, p.fraction)
                            },
                        )) {
                            is GitResult.Success -> {
                                repositoryDao.update(entity.copy(lastSyncedCommitSha = headSha, safAccessLost = false))
                                safNote = " · ${exportRes.data} files mirrored"
                            }
                            is GitResult.Failure -> {
                                repositoryDao.update(entity.copy(safAccessLost = exportRes.error.isSafError))
                                safNote = " (folder mirror pending)"
                            }
                        }
                    }

                    val summary = "Cloned $cleanName$safNote"
                    log(repoId, "CLONE", "SUCCESS", summary, null, headSha, 0, System.currentTimeMillis() - startMs)
                    setJobState(repoId, RepoJobState.Succeeded(repoId, summary))
                    _events.tryEmit(summary)
                    withContext(Dispatchers.Main) { onComplete(true, repoId) }
                }
                is GitResult.Failure -> {
                    withContext(NonCancellable) {
                        if (destDir.exists()) destDir.deleteRecursively()
                    }
                    if (result.error is GitError.Cancelled) {
                        setJobState(repoId, RepoJobState.Cancelled(repoId))
                        _events.tryEmit("Clone cancelled — partial files removed")
                    } else {
                        setJobState(repoId, RepoJobState.Failed(repoId, result.error))
                        _events.tryEmit(result.error.message)
                    }
                    withContext(Dispatchers.Main) { onComplete(false, null) }
                }
            }
            cleanupHandle(repoId)
        }
        handles[repoId] = job
    }

    fun startFetch(repo: RepositoryEntity) {
        if (handles.containsKey(repo.repoId)) return
        val startMs = System.currentTimeMillis()
        val job = scope.launch {
            updateRunning(repo.repoId, repo.displayName, JobOperation.FETCH, "Fetching updates…", null, null)
            val res = gitRepo.fetchRepo(
                repoId = repo.repoId,
                repoDir = File(repo.localPath),
                remoteUrl = repo.remoteUrl,
                authKeyId = repo.authKeyId,
                isActive = { isActive },
                onProgress = { p -> updateRunning(repo.repoId, repo.displayName, JobOperation.FETCH, p.taskTitle, p.detail, p.fraction) },
            )
            when (res) {
                is GitResult.Success -> {
                    val ab = res.data
                    val updated = repo.copy(
                        aheadCount = ab.ahead,
                        behindCount = ab.behind,
                        lastFetchedEpochMs = System.currentTimeMillis(),
                    )
                    repositoryDao.update(updated)
                    val summary = when {
                        ab.behind > 0 -> "${ab.behind} commit(s) available to pull"
                        ab.ahead > 0 -> "${ab.ahead} local commit(s) ahead"
                        else -> "Up to date"
                    }
                    log(repo.repoId, "FETCH", "SUCCESS", summary, repo.headCommitSha, repo.headCommitSha, 0, System.currentTimeMillis() - startMs)
                    setJobState(repo.repoId, RepoJobState.Succeeded(repo.repoId, summary))
                    _events.tryEmit("${repo.displayName}: $summary")
                }
                is GitResult.Failure -> handleFailure(repo.repoId, "FETCH", res.error, startMs)
            }
            cleanupHandle(repo.repoId)
        }
        handles[repo.repoId] = job
    }

    fun startPull(repo: RepositoryEntity, onFinished: () -> Unit = {}) {
        if (handles.containsKey(repo.repoId)) return
        val startMs = System.currentTimeMillis()
        val job = scope.launch {
            updateRunning(repo.repoId, repo.displayName, JobOperation.PULL, "Pulling changes…", null, null)
            val res = gitRepo.pullWithMergeFallback(
                repoId = repo.repoId,
                repoDir = File(repo.localPath),
                remoteUrl = repo.remoteUrl,
                authKeyId = repo.authKeyId,
                isActive = { isActive },
                onProgress = { p -> updateRunning(repo.repoId, repo.displayName, JobOperation.PULL, p.taskTitle, p.detail, p.fraction) },
            )
            when (res) {
                is GitResult.Success -> {
                    val outcome = res.data
                    val statusCount = (gitRepo.getWorkingTreeStatus(File(repo.localPath)) as? GitResult.Success)?.data?.totalCount ?: 0
                    val ab = gitRepo.getAheadBehind(File(repo.localPath))
                    var safSynced = 0
                    var safLost = repo.safAccessLost
                    val workspaceRoot = branchMirrorStore.getWorkspaceRoot()
                    var branchesUpdated = 0
                    var branchesUpToDate = 0
                    if (!outcome.hasConflicts && workspaceRoot != null) {
                        val repoDir = File(repo.localPath)
                        val updatedRepo = repo.copy(headCommitSha = outcome.newHeadSha)

                        // Fetch all remote branches so new or updated non-current branches appear locally
                        if (repo.remoteUrl.isNotBlank() && isActive) {
                            updateRunning(repo.repoId, repo.displayName, JobOperation.FETCH, "Fetching all branches…", null, null)
                            gitRepo.fetchRepo(
                                repoId = repo.repoId,
                                repoDir = repoDir,
                                remoteUrl = repo.remoteUrl,
                                authKeyId = repo.authKeyId,
                                isActive = { isActive },
                                onProgress = { p ->
                                    updateRunning(repo.repoId, repo.displayName, JobOperation.FETCH, p.taskTitle, p.detail, p.fraction)
                                },
                            )
                        }

                        val overviews = (gitRepo.getBranchesOverview(repoDir) as? GitResult.Success)?.data.orEmpty()
                        val branchesToSync = if (overviews.isNotEmpty()) {
                            overviews
                        } else {
                            // Fallback: at least sync current branch
                            emptyList()
                        }

                        if (branchesToSync.isEmpty()) {
                            val exported = autoExportToWorkspace(
                                repo = updatedRepo,
                                branchFullName = "refs/heads/${repo.currentBranch}",
                                branchShortName = repo.currentBranch,
                                exportRef = "refs/heads/${repo.currentBranch}",
                                workspaceTreeUri = workspaceRoot.treeUri,
                                workspaceSubfolderName = workspaceRoot.rootFolderName,
                                forceFull = false,
                                isActiveCheck = { isActive },
                            )
                            if (exported != null) {
                                if (exported.second) branchesUpToDate++ else {
                                    branchesUpdated++
                                    safSynced += exported.first
                                }
                                safLost = false
                            }
                        } else {
                            var anyFailed = false
                            branchesToSync.forEachIndexed { idx, item ->
                                if (!isActive) return@forEachIndexed
                                val b = item.branch
                                val remoteShort = b.shortName
                                    .removePrefix("origin/")
                                    .removePrefix("refs/remotes/origin/")
                                    .removePrefix("refs/heads/")
                                val exportRef = when {
                                    b.isRemote -> b.fullName
                                    b.isCurrent -> b.fullName
                                    item.aheadCount > 0 -> b.fullName
                                    !item.remoteHeadSha.isNullOrBlank() -> "refs/remotes/origin/$remoteShort"
                                    else -> b.fullName
                                }
                                updateRunning(
                                    repo.repoId,
                                    repo.displayName,
                                    JobOperation.SAF_SYNC,
                                    "Syncing branch ${idx + 1}/${branchesToSync.size}: ${b.shortName}",
                                    null,
                                    null,
                                )
                                val exported = autoExportToWorkspace(
                                    repo = updatedRepo,
                                    branchFullName = b.fullName,
                                    branchShortName = b.shortName,
                                    exportRef = exportRef,
                                    workspaceTreeUri = workspaceRoot.treeUri,
                                    workspaceSubfolderName = workspaceRoot.rootFolderName,
                                    forceFull = false,
                                    isActiveCheck = { isActive },
                                )
                                if (exported != null) {
                                    if (exported.second) {
                                        branchesUpToDate++
                                    } else {
                                        branchesUpdated++
                                        safSynced += exported.first
                                    }
                                } else {
                                    anyFailed = true
                                }
                            }
                            if (!anyFailed || branchesUpdated > 0 || branchesUpToDate > 0) {
                                safLost = false
                            }
                        }
                    } else if (!outcome.hasConflicts && !outcome.upToDate && repo.syncMode == RepositoryEntity.SYNC_MODE_MIRROR_TO_SAF && !repo.safTreeUri.isNullOrBlank()) {
                        updateRunning(repo.repoId, repo.displayName, JobOperation.SAF_SYNC, "Syncing updated files…", null, null)
                        when (val exp = safSyncEngine.exportSpecificPaths(
                            repo.repoId,
                            File(repo.localPath),
                            repo.safTreeUri,
                            outcome.changedPaths,
                            isActive = { isActive },
                            onProgress = { p -> updateRunning(repo.repoId, repo.displayName, JobOperation.SAF_SYNC, p.taskTitle, p.detail, p.fraction) },
                        )) {
                            is GitResult.Success -> {
                                safSynced = exp.data
                                safLost = false
                            }
                            is GitResult.Failure -> {
                                if (exp.error.isSafError) safLost = true
                            }
                        }
                    }
                    repositoryDao.update(
                        repo.copy(
                            headCommitSha = outcome.newHeadSha,
                            aheadCount = ab.ahead,
                            behindCount = ab.behind,
                            changedFilesCount = statusCount,
                            safAccessLost = safLost,
                            lastSyncedCommitSha = if (!outcome.hasConflicts && !safLost && (workspaceRoot != null || (repo.safTreeUri != null && !outcome.upToDate))) outcome.newHeadSha else repo.lastSyncedCommitSha,
                            lastFetchedEpochMs = System.currentTimeMillis(),
                        ),
                    )
                    val branchSummary = buildString {
                        if (branchesUpdated > 0) append("$branchesUpdated branch(es) updated")
                        if (branchesUpToDate > 0) {
                            if (isNotEmpty()) append(", ")
                            append("$branchesUpToDate up to date")
                        }
                    }
                    val summary = when {
                        outcome.hasConflicts -> "${outcome.conflictedPaths.size} merge conflict(s) — open Changes to resolve"
                        outcome.upToDate -> {
                            if (workspaceRoot != null && branchSummary.isNotEmpty()) "Up to date · $branchSummary"
                            else "Already up to date"
                        }
                        outcome.merged -> {
                            val extraPart = if (branchSummary.isNotEmpty()) " · $branchSummary"
                            else if (safSynced > 0) " · $safSynced files synced" else ""
                            "Merged ${outcome.commitsPulled.coerceAtLeast(1)} commit(s)$extraPart"
                        }
                        else -> {
                            val extraPart = if (branchSummary.isNotEmpty()) " · $branchSummary"
                            else if (safSynced > 0) " · $safSynced files synced" else ""
                            "Pulled ${outcome.commitsPulled.coerceAtLeast(1)} commit(s)$extraPart"
                        }
                    }
                    log(repo.repoId, "PULL", "SUCCESS", summary, outcome.oldHeadSha, outcome.newHeadSha, outcome.changedPaths.size, System.currentTimeMillis() - startMs)
                    setJobState(repo.repoId, RepoJobState.Succeeded(repo.repoId, summary))
                    _events.tryEmit("${repo.displayName}: $summary")
                    withContext(Dispatchers.Main) { onFinished() }
                }
                is GitResult.Failure -> {
                    handleFailure(repo.repoId, "PULL", res.error, startMs)
                    withContext(Dispatchers.Main) { onFinished() }
                }
            }
            cleanupHandle(repo.repoId)
        }
        handles[repo.repoId] = job
    }

    fun startPush(repo: RepositoryEntity, onFinished: (Boolean) -> Unit = {}) {
        if (handles.containsKey(repo.repoId)) return
        val startMs = System.currentTimeMillis()
        val job = scope.launch {
            updateRunning(repo.repoId, repo.displayName, JobOperation.PUSH, "Pushing commits…", null, null)
            val res = gitRepo.push(
                repoId = repo.repoId,
                repoDir = File(repo.localPath),
                remoteUrl = repo.remoteUrl,
                authKeyId = repo.authKeyId,
                isActive = { isActive },
                onProgress = { p -> updateRunning(repo.repoId, repo.displayName, JobOperation.PUSH, p.taskTitle, p.detail, p.fraction) },
            )
            when (res) {
                is GitResult.Success -> {
                    val ab = gitRepo.getAheadBehind(File(repo.localPath))
                    repositoryDao.update(repo.copy(aheadCount = ab.ahead, behindCount = ab.behind))
                    log(repo.repoId, "PUSH", "SUCCESS", res.data.summary, repo.headCommitSha, repo.headCommitSha, 0, System.currentTimeMillis() - startMs)
                    setJobState(repo.repoId, RepoJobState.Succeeded(repo.repoId, res.data.summary))
                    _events.tryEmit("${repo.displayName}: ${res.data.summary}")
                    withContext(Dispatchers.Main) { onFinished(true) }
                }
                is GitResult.Failure -> {
                    handleFailure(repo.repoId, "PUSH", res.error, startMs)
                    withContext(Dispatchers.Main) { onFinished(false) }
                }
            }
            cleanupHandle(repo.repoId)
        }
        handles[repo.repoId] = job
    }

    fun startApplyPatch(
        repo: RepositoryEntity,
        patchText: String,
        sourceName: String?,
        commitMessage: String,
        authorName: String,
        authorEmail: String,
        commitAndPush: Boolean,
        onFinished: (Boolean, String) -> Unit = { _, _ -> },
    ) {
        if (handles.containsKey(repo.repoId)) {
            onFinished(false, "Another job is already running for ${repo.displayName}.")
            return
        }
        val startMs = System.currentTimeMillis()
        val job = scope.launch {
            val repoDir = File(repo.localPath)
            updateRunning(repo.repoId, repo.displayName, JobOperation.APPLY_PATCH, "Parsing patch file…", sourceName, null)
            val parsed = PatchParser.parse(patchText, sourceName)
            if (!parsed.isValid) {
                val err = GitError.Validation(parsed.errorMessage ?: "Invalid patch file.")
                handleFailure(repo.repoId, "PATCH_APPLY", err, startMs)
                withContext(Dispatchers.Main) { onFinished(false, err.message) }
                cleanupHandle(repo.repoId)
                return@launch
            }

            updateRunning(
                repo.repoId,
                repo.displayName,
                JobOperation.APPLY_PATCH,
                if (commitAndPush) "Applying & committing ${parsed.files.size} file(s)…" else "Applying ${parsed.files.size} file(s)…",
                null,
                null,
            )

            val applyRes = gitRepo.applyPatch(
                repoId = repo.repoId,
                repoDir = repoDir,
                parsedPatch = parsed,
                commitMessage = commitMessage,
                authorName = authorName,
                authorEmail = authorEmail,
                shouldCommit = commitAndPush,
            )

            when (applyRes) {
                is GitResult.Failure -> {
                    handleFailure(
                        repo.repoId,
                        if (commitAndPush) "PATCH_PUSH" else "PATCH_APPLY",
                        applyRes.error,
                        startMs,
                    )
                    withContext(Dispatchers.Main) { onFinished(false, applyRes.error.message) }
                }
                is GitResult.Success -> {
                    val outcome = applyRes.data
                    val statusCount = (gitRepo.getWorkingTreeStatus(repoDir) as? GitResult.Success)?.data?.totalCount ?: 0

                    if (!commitAndPush) {
                        val summary = "Applied patch to ${outcome.filesChanged.size} file(s)"
                        repositoryDao.update(repo.copy(changedFilesCount = statusCount))
                        log(repo.repoId, "PATCH_APPLY", "SUCCESS", summary, repo.headCommitSha, repo.headCommitSha, outcome.filesChanged.size, System.currentTimeMillis() - startMs)
                        setJobState(repo.repoId, RepoJobState.Succeeded(repo.repoId, summary))
                        _events.tryEmit("${repo.displayName}: $summary")
                        withContext(Dispatchers.Main) { onFinished(true, summary) }
                    } else {
                        val newSha = outcome.commitSha ?: repo.headCommitSha
                        val updatedRepoAfterCommit = repo.copy(
                            headCommitSha = newSha,
                            changedFilesCount = statusCount,
                        )
                        val abBeforePush = gitRepo.getAheadBehind(repoDir)
                        repositoryDao.update(
                            updatedRepoAfterCommit.copy(
                                aheadCount = abBeforePush.ahead,
                                behindCount = abBeforePush.behind,
                            ),
                        )

                        updateRunning(repo.repoId, repo.displayName, JobOperation.PUSH, "Pushing patched changes…", newSha.take(7), null)
                        val pushRes = gitRepo.push(
                            repoId = repo.repoId,
                            repoDir = repoDir,
                            remoteUrl = repo.remoteUrl,
                            authKeyId = repo.authKeyId,
                            isActive = { isActive },
                            onProgress = { p ->
                                updateRunning(repo.repoId, repo.displayName, JobOperation.PUSH, p.taskTitle, p.detail, p.fraction)
                            },
                        )

                        when (pushRes) {
                            is GitResult.Success -> {
                                val abAfter = gitRepo.getAheadBehind(repoDir)
                                var safNote = ""
                                val workspaceRoot = branchMirrorStore.getWorkspaceRoot()
                                if (workspaceRoot != null && isActive) {
                                    updateRunning(repo.repoId, repo.displayName, JobOperation.SAF_SYNC, "Updating working directory…", repo.currentBranch, null)
                                    val exported = autoExportToWorkspace(
                                        repo = updatedRepoAfterCommit,
                                        branchFullName = "refs/heads/${repo.currentBranch}",
                                        branchShortName = repo.currentBranch,
                                        exportRef = "refs/heads/${repo.currentBranch}",
                                        workspaceTreeUri = workspaceRoot.treeUri,
                                        workspaceSubfolderName = workspaceRoot.rootFolderName,
                                        forceFull = false,
                                        isActiveCheck = { isActive },
                                    )
                                    if (exported != null && !exported.second) {
                                        safNote = " · folder updated"
                                    }
                                }
                                repositoryDao.update(
                                    updatedRepoAfterCommit.copy(
                                        aheadCount = abAfter.ahead,
                                        behindCount = abAfter.behind,
                                        lastSyncedCommitSha = if (workspaceRoot != null) newSha else repo.lastSyncedCommitSha,
                                    ),
                                )
                                val summary = "Applied & pushed ${outcome.filesChanged.size} file(s) (${newSha.take(7)})$safNote"
                                log(repo.repoId, "PATCH_PUSH", "SUCCESS", summary, repo.headCommitSha, newSha, outcome.filesChanged.size, System.currentTimeMillis() - startMs)
                                setJobState(repo.repoId, RepoJobState.Succeeded(repo.repoId, summary))
                                _events.tryEmit("${repo.displayName}: $summary")
                                withContext(Dispatchers.Main) { onFinished(true, summary) }
                            }
                            is GitResult.Failure -> {
                                val summary = "Committed ${newSha.take(7)} locally, but push failed: ${pushRes.error.message}"
                                log(repo.repoId, "PATCH_PUSH", "FAILED", summary, repo.headCommitSha, newSha, outcome.filesChanged.size, System.currentTimeMillis() - startMs)
                                setJobState(repo.repoId, RepoJobState.Failed(repo.repoId, GitError.Unknown(summary)))
                                _events.tryEmit("${repo.displayName}: $summary")
                                withContext(Dispatchers.Main) { onFinished(false, summary) }
                            }
                        }
                    }
                }
            }
            cleanupHandle(repo.repoId)
        }
        handles[repo.repoId] = job
    }

    fun applyApprovedSafPlan(
        repo: RepositoryEntity,
        plan: SyncPlan,
        choices: Map<String, ConflictChoice>,
        onFinished: (Boolean) -> Unit = {},
    ) {
        val treeUri = repo.safTreeUri ?: return
        if (handles.containsKey(repo.repoId)) return
        val startMs = System.currentTimeMillis()
        val job = scope.launch {
            updateRunning(repo.repoId, repo.displayName, JobOperation.SAF_SYNC, "Applying folder sync…", null, 0f)
            val res = safSyncEngine.applySyncPlan(
                repoId = repo.repoId,
                repoDir = File(repo.localPath),
                treeUriString = treeUri,
                plan = plan,
                resolvedChoices = choices,
                isActive = { isActive },
                onProgress = { p -> updateRunning(repo.repoId, repo.displayName, JobOperation.SAF_SYNC, p.taskTitle, p.detail, p.fraction) },
            )
            when (res) {
                is GitResult.Success -> {
                    val statusCount = (gitRepo.getWorkingTreeStatus(File(repo.localPath)) as? GitResult.Success)?.data?.totalCount ?: 0
                    repositoryDao.update(
                        repo.copy(
                            changedFilesCount = statusCount,
                            safAccessLost = false,
                            lastSyncedCommitSha = repo.headCommitSha,
                        ),
                    )
                    val op = if (plan.conflicts.isNotEmpty()) "SAF_CONFLICT_RESOLVED" else "SAF_SYNC"
                    val summary = "Synced ${res.data} file(s)" + if (plan.conflicts.isNotEmpty()) " (${plan.conflicts.size} conflicts resolved)" else ""
                    log(repo.repoId, op, "SUCCESS", summary, repo.headCommitSha, repo.headCommitSha, res.data, System.currentTimeMillis() - startMs)
                    setJobState(repo.repoId, RepoJobState.Succeeded(repo.repoId, summary))
                    _events.tryEmit("${repo.displayName}: $summary")
                    withContext(Dispatchers.Main) { onFinished(true) }
                }
                is GitResult.Failure -> {
                    if (res.error.isSafError) {
                        repositoryDao.update(repo.copy(safAccessLost = true))
                    }
                    handleFailure(repo.repoId, "SAF_SYNC", res.error, startMs)
                    withContext(Dispatchers.Main) { onFinished(false) }
                }
            }
            cleanupHandle(repo.repoId)
        }
        handles[repo.repoId] = job
    }

    suspend fun deleteRepo(repo: RepositoryEntity) = withContext(Dispatchers.IO) {
        cancel(repo.repoId)
        repositoryDao.deleteById(repo.repoId)
        val dir = File(repo.localPath)
        if (dir.exists()) dir.deleteRecursively()
        _events.tryEmit("Removed ${repo.displayName}")
    }

    private fun updateRunning(
        repoId: String,
        repoName: String,
        op: JobOperation,
        phase: String,
        detail: String?,
        fraction: Float?,
    ) {
        setJobState(repoId, RepoJobState.Running(repoId, repoName, op, phase, detail, fraction))
        GitSyncForegroundService.showProgress(
            context = context,
            repoId = repoId,
            title = "$repoName · ${op.label}",
            text = if (!detail.isNullOrBlank()) "$phase ($detail)" else phase,
            fraction = fraction,
        )
    }

    private suspend fun handleFailure(repoId: String, op: String, error: GitError, startMs: Long) {
        val status = if (error is GitError.Cancelled) "CANCELLED" else "FAILED"
        log(repoId, op, status, error.message, null, null, 0, System.currentTimeMillis() - startMs)
        if (error is GitError.Cancelled) {
            setJobState(repoId, RepoJobState.Cancelled(repoId))
        } else {
            setJobState(repoId, RepoJobState.Failed(repoId, error))
        }
        _events.tryEmit(error.message)
    }

    private fun setJobState(repoId: String, state: RepoJobState) {
        _activeJobs.update { it + (repoId to state) }
    }

    private fun cleanupHandle(repoId: String) {
        handles.remove(repoId)
        val anyRunning = _activeJobs.value.values.any { it is RepoJobState.Running || it is RepoJobState.Cancelling }
        if (!anyRunning) {
            GitSyncForegroundService.stop(context)
        }
    }

    private suspend fun log(
        repoId: String,
        operation: String,
        status: String,
        message: String,
        fromSha: String?,
        toSha: String?,
        filesChanged: Int,
        durationMs: Long,
    ) {
        syncLogDao.insert(
            SyncLogEntity(
                repoId = repoId,
                operation = operation,
                status = status,
                message = SecurityUtils.scrubTokens(message),
                fromSha = fromSha,
                toSha = toSha,
                filesChanged = filesChanged,
                durationMs = durationMs,
            ),
        )
    }

    /**
     * Exports a single branch into `<workspace>/<repo>/<branch>/` and upserts its [BranchMirrorLink].
     * Returns `(filesCount, skippedUnchanged)` on success, or `null` on failure.
     */
    private suspend fun autoExportToWorkspace(
        repo: RepositoryEntity,
        branchFullName: String,
        branchShortName: String,
        exportRef: String,
        workspaceTreeUri: String,
        workspaceSubfolderName: String,
        forceFull: Boolean,
        isActiveCheck: () -> Boolean,
    ): Pair<Int, Boolean>? {
        val existingLink = branchMirrorStore.linksForRepo(repo.repoId)[branchFullName]
        return when (
            val res = safSyncEngine.exportBranchTreeToSaf(
                repoDir = File(repo.localPath),
                branchFullName = exportRef,
                branchShortName = branchShortName,
                parentTreeUri = Uri.parse(workspaceTreeUri),
                repoFolderName = repo.displayName,
                workspaceSubfolderName = workspaceSubfolderName,
                skipIfCommitShaEquals = if (forceFull) null else existingLink?.lastSyncedCommitSha,
                existingFilesCount = existingLink?.filesCount ?: 0,
                isActive = isActiveCheck,
                onProgress = { p ->
                    updateRunning(repo.repoId, repo.displayName, JobOperation.SAF_SYNC, p.taskTitle, p.detail, p.fraction)
                },
            )
        ) {
            is GitResult.Success -> {
                branchMirrorStore.upsert(
                    BranchMirrorLink(
                        repoId = repo.repoId,
                        branchFullName = branchFullName,
                        branchShortName = branchShortName,
                        parentTreeUri = workspaceTreeUri,
                        subfolderName = res.data.subfolderName,
                        displayPath = res.data.folderDisplayPath,
                        lastSyncedCommitSha = res.data.syncedCommitSha,
                        lastSyncedEpochMs = System.currentTimeMillis(),
                        filesCount = res.data.filesExported,
                        repoFolderName = res.data.repoFolderName,
                    ),
                )
                res.data.filesExported to res.data.skippedUnchanged
            }
            is GitResult.Failure -> null
        }
    }

    private fun collectAllRelativeFiles(root: File): List<String> {
        val out = mutableListOf<String>()
        root.walkTopDown()
            .onEnter { !it.name.equals(".git", ignoreCase = true) }
            .filter { it.isFile }
            .forEach { file ->
                out.add(file.relativeTo(root).path.replace(File.separatorChar, '/'))
            }
        return out
    }
}
