package com.example.ui

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.FolderCopy
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.AppContainer
import com.example.R
import com.example.core.common.SecurityUtils
import com.example.core.common.TimeFormatter
import com.example.core.database.RepositoryEntity
import com.example.domain.git.UnifiedDiffParser
import com.example.domain.model.BranchOverviewItem
import com.example.domain.model.CommitItem
import com.example.domain.model.FileDiff
import com.example.domain.model.GitResult
import com.example.domain.model.IncomingUpdatesInfo
import com.example.domain.model.RepoJobState
import com.example.domain.model.SyncPlan
import com.example.data.sync.BranchMirrorLink
import com.example.data.update.AppUpdateState
import com.example.domain.model.GitProgress
import com.example.ui.browser.RemoteBrowserScreen
import com.example.ui.components.GlobalJobBanner
import com.example.ui.detail.ApplyPatchSheet
import com.example.ui.detail.RepoDetailScreen
import com.example.ui.detail.SafConflictPreviewSheet
import com.example.ui.diff.DiffViewerScreen
import com.example.ui.editor.FileEditorScreen
import com.example.ui.onboarding.OnboardingScreen
import com.example.ui.repos.AddRepoSheet
import com.example.ui.repos.ClonePrefill
import com.example.ui.repos.RepositoriesScreen
import com.example.ui.settings.SettingsScreen
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.update.AppUpdateSheet
import com.example.ui.update.UpdateAvailableBanner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

private sealed interface SubScreen {
    data class RepoDetail(
        val repoId: String,
        val initialBranchRef: String? = null,
        val initialTab: Int = 0,
    ) : SubScreen
    data class DiffViewer(
        val repoId: String,
        val title: String,
        val subtitle: String,
        val commitSha: String? = null,
        val workingPath: String? = null,
        val staged: Boolean = false,
        val precomputedDiffs: List<FileDiff>? = null,
        val returnTo: SubScreen? = null,
    ) : SubScreen
    data class FileEditor(
        val repoId: String,
        val relativePath: String,
        val returnTo: SubScreen? = null,
    ) : SubScreen
}

@Composable
fun PocketGitRoot(container: AppContainer) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    val repos by container.database.repositoryDao().observeAll().collectAsStateWithLifecycle(initialValue = emptyList())
    val syncLogs by container.database.syncLogDao().observeRecent().collectAsStateWithLifecycle(initialValue = emptyList())
    val credentials by container.credentialVault.credentialsFlow.collectAsStateWithLifecycle(initialValue = emptyList())
    val preferencesOrNull by container.credentialVault.preferencesFlow.collectAsStateWithLifecycle(
        initialValue = null,
    )
    val activeJobs by container.jobCoordinator.activeJobs.collectAsStateWithLifecycle()
    val updateState by container.updateManager.state.collectAsStateWithLifecycle()
    val allMirrorLinks by container.branchMirrorStore.allLinks.collectAsStateWithLifecycle()
    val workspaceRoot by container.branchMirrorStore.workspaceRoot.collectAsStateWithLifecycle()
    val lifecycleOwner = LocalLifecycleOwner.current

    var topTab by remember { mutableIntStateOf(0) } // 0=Repos, 1=Browse, 2=Settings
    var subScreen by remember { mutableStateOf<SubScreen?>(null) }
    var cloneSheetPrefill by remember { mutableStateOf<ClonePrefill?>(null) }
    var safRelinkTarget by remember { mutableStateOf<RepositoryEntity?>(null) }
    var conflictPreviewPlan by remember { mutableStateOf<Pair<RepositoryEntity, SyncPlan>?>(null) }
    var patchTargetRepo by remember { mutableStateOf<RepositoryEntity?>(null) }
    var patchTargetDirtyCount by remember { mutableStateOf(0) }
    LaunchedEffect(patchTargetRepo?.repoId) {
        val target = patchTargetRepo ?: return@LaunchedEffect
        patchTargetDirtyCount = target.changedFilesCount
        val liveCount = (container.gitRepository.getWorkingTreeStatus(File(target.localPath)) as? GitResult.Success)?.data?.totalCount
        if (liveCount != null) {
            patchTargetDirtyCount = liveCount
        }
    }
    var logsDialogRepo by remember { mutableStateOf<RepositoryEntity?>(null) }
    var showUpdateSheet by remember { mutableStateOf(false) }
    var showOnboardingManually by remember { mutableStateOf(false) }
    var incomingUpdatesByRepo by remember { mutableStateOf<Map<String, IncomingUpdatesInfo>>(emptyMap()) }
    var latestCommitsByRepo by remember { mutableStateOf<Map<String, CommitItem>>(emptyMap()) }
    var branchCountsByRepo by remember { mutableStateOf<Map<String, Int>>(emptyMap()) }
    var branchOverviewsByRepo by remember { mutableStateOf<Map<String, List<BranchOverviewItem>>>(emptyMap()) }
    var syncingBranchKey by remember { mutableStateOf<String?>(null) }
    var syncingBranchProgress by remember { mutableStateOf<GitProgress?>(null) }

    val reposMetaSignature = remember(repos) {
        repos.map { "${it.repoId}:${it.headCommitSha}:${it.behindCount}:${it.lastFetchedEpochMs}:${it.currentBranch}" }
    }
    LaunchedEffect(reposMetaSignature) {
        val loadedIncoming = mutableMapOf<String, IncomingUpdatesInfo>()
        val loadedLatest = mutableMapOf<String, CommitItem>()
        val loadedBranchCounts = mutableMapOf<String, Int>()
        val loadedBranchOverviews = mutableMapOf<String, List<BranchOverviewItem>>()
        repos.forEach { r ->
            val dir = File(r.localPath)
            container.gitRepository.getLatestCommit(dir)?.let { loadedLatest[r.repoId] = it }
            val overviews = (container.gitRepository.getBranchesOverview(dir) as? GitResult.Success)?.data
            if (overviews != null) {
                loadedBranchOverviews[r.repoId] = overviews
                loadedBranchCounts[r.repoId] = overviews.size
            } else {
                (container.gitRepository.listBranches(dir) as? GitResult.Success)?.let {
                    loadedBranchCounts[r.repoId] = it.data.size
                }
            }
            if (r.behindCount > 0) {
                val res = container.gitRepository.getIncomingUpdates(dir, limit = 10)
                if (res is GitResult.Success && res.data.commits.isNotEmpty()) {
                    loadedIncoming[r.repoId] = res.data
                }
            }
        }
        incomingUpdatesByRepo = loadedIncoming
        latestCommitsByRepo = loadedLatest
        branchCountsByRepo = loadedBranchCounts
        branchOverviewsByRepo = loadedBranchOverviews
    }

    LaunchedEffect(Unit) {
        container.jobCoordinator.events.collect { msg ->
            snackbarHostState.showSnackbar(msg)
        }
    }

    val preferences = preferencesOrNull
    if (preferences == null) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background),
        )
        return
    }

    if (!preferences.onboardingCompleted || showOnboardingManually) {
        OnboardingScreen(
            savedCredentials = credentials,
            vault = container.credentialVault,
            apiClient = container.remoteApiClient,
            updateManager = container.updateManager,
            branchMirrorStore = container.branchMirrorStore,
            safSyncEngine = container.safSyncEngine,
            onFinish = {
                showOnboardingManually = false
                scope.launch {
                    container.credentialVault.setOnboardingCompleted(true)
                }
            },
        )
        return
    }

    // Version awareness: check on every app open/resume and refresh install permission status
    DisposableEffect(lifecycleOwner, preferences.autoCheckUpdates, preferences.updateRepoOverride, preferences.updateCredId) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                container.updateManager.refreshInstallPermissionState()
                if (preferences.autoCheckUpdates) {
                    scope.launch {
                        container.updateManager.checkForUpdates(
                            repoOverride = preferences.updateRepoOverride,
                            credId = preferences.updateCredId,
                            manual = false,
                        )
                    }
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // Periodic foreground check every few minutes while using the app
    LaunchedEffect(preferences.autoCheckUpdates, preferences.updateCheckIntervalMinutes, preferences.updateRepoOverride, preferences.updateCredId) {
        if (!preferences.autoCheckUpdates) return@LaunchedEffect
        val intervalMs = preferences.updateCheckIntervalMinutes.coerceIn(2, 60) * 60_000L
        while (true) {
            delay(intervalMs)
            container.updateManager.checkForUpdates(
                repoOverride = preferences.updateRepoOverride,
                credId = preferences.updateCredId,
                manual = false,
            )
        }
    }

    val relinkPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri: Uri? ->
        val target = safRelinkTarget
        safRelinkTarget = null
        if (uri != null && target != null) {
            try {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
                )
            } catch (_: Exception) {
            }
            val display = container.safSyncEngine.resolveTreeDisplayName(uri)
            scope.launch {
                container.database.repositoryDao().update(
                    target.copy(
                        safTreeUri = uri.toString(),
                        safDisplayName = display,
                        safAccessLost = false,
                        syncMode = RepositoryEntity.SYNC_MODE_MIRROR_TO_SAF,
                    ),
                )
                snackbarHostState.showSnackbar("Linked folder: $display")
            }
        }
    }

    val workspaceFolderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        try {
            context.contentResolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
            )
        } catch (_: Exception) {
        }
        scope.launch {
            val pickedName = container.safSyncEngine.resolveTreeDisplayName(uri)
            val subfolder = workspaceRoot?.rootFolderName?.ifBlank { "PocketGit" } ?: "PocketGit"
            if (container.safSyncEngine.matchesFolderName(uri, subfolder)) {
                container.branchMirrorStore.setWorkspaceRoot(
                    treeUri = uri.toString(),
                    displayName = pickedName,
                    rootFolderName = "",
                )
                snackbarHostState.showSnackbar("Using working directory: $pickedName")
            } else {
                when (val res = container.safSyncEngine.ensureNestedDirDocId(uri, listOf(subfolder))) {
                    is GitResult.Success -> {
                        container.branchMirrorStore.setWorkspaceRoot(
                            treeUri = uri.toString(),
                            displayName = pickedName,
                            rootFolderName = subfolder,
                        )
                        snackbarHostState.showSnackbar("Working directory ready: ${res.data.second}")
                    }
                    is GitResult.Failure -> {
                        snackbarHostState.showSnackbar(res.error.message)
                    }
                }
            }
        }
    }

    fun syncBranchMirror(repo: RepositoryEntity, link: BranchMirrorLink) {
        if (syncingBranchKey != null) return
        val key = "${repo.repoId}:${link.branchFullName}"
        scope.launch {
            syncingBranchKey = key
            syncingBranchProgress = GitProgress("Checking ${link.branchShortName}…")
            val repoDir = File(repo.localPath)
            val parentUriStr = workspaceRoot?.treeUri?.takeIf { it.isNotBlank() } ?: link.parentTreeUri
            val parentUri = Uri.parse(parentUriStr)

            val fetchRes = if (repo.remoteUrl.isNotBlank()) {
                container.gitRepository.fetchSingleBranch(
                    repoId = repo.repoId,
                    repoDir = repoDir,
                    remoteUrl = repo.remoteUrl,
                    branchShortName = link.branchShortName,
                    authKeyId = repo.authKeyId,
                    isActive = { true },
                    onProgress = { syncingBranchProgress = it },
                )
            } else null

            val remoteSha = (fetchRes as? GitResult.Success)?.data.orEmpty()
            val remoteBranchShort = link.branchShortName
                .removePrefix("origin/")
                .removePrefix("refs/remotes/origin/")
                .removePrefix("refs/heads/")
            val isRemoteLink = link.branchFullName.startsWith("refs/remotes/")
            val localAheadCount = branchOverviewsByRepo[repo.repoId]
                ?.firstOrNull { it.branch.fullName == link.branchFullName }
                ?.aheadCount ?: 0
            val exportRef = when {
                isRemoteLink -> link.branchFullName
                localAheadCount > 0 -> link.branchFullName
                remoteSha.isNotBlank() -> "refs/remotes/origin/$remoteBranchShort"
                else -> link.branchFullName
            }
            val fetchNote = if (fetchRes is GitResult.Failure) " (offline — checked local copy)" else ""

            syncingBranchProgress = GitProgress("Syncing ${link.branchShortName}…")
            when (
                val res = container.safSyncEngine.exportBranchTreeToSaf(
                    repoDir = repoDir,
                    branchFullName = exportRef,
                    branchShortName = link.branchShortName,
                    parentTreeUri = parentUri,
                    repoFolderName = repo.displayName,
                    workspaceSubfolderName = workspaceRoot?.rootFolderName,
                    skipIfCommitShaEquals = link.lastSyncedCommitSha,
                    existingFilesCount = link.filesCount,
                    onProgress = { syncingBranchProgress = it },
                )
            ) {
                is GitResult.Success -> {
                    container.branchMirrorStore.upsert(
                        link.copy(
                            parentTreeUri = parentUri.toString(),
                            subfolderName = res.data.subfolderName,
                            displayPath = res.data.folderDisplayPath,
                            lastSyncedCommitSha = res.data.syncedCommitSha,
                            lastSyncedEpochMs = System.currentTimeMillis(),
                            filesCount = res.data.filesExported,
                            repoFolderName = res.data.repoFolderName,
                        ),
                    )
                    (container.gitRepository.getBranchesOverview(repoDir) as? GitResult.Success)?.let { updatedOverviews ->
                        branchOverviewsByRepo = branchOverviewsByRepo + (repo.repoId to updatedOverviews.data)
                        branchCountsByRepo = branchCountsByRepo + (repo.repoId to updatedOverviews.data.size)
                    }
                    val msg = if (res.data.skippedUnchanged) {
                        "${link.branchShortName} is already up to date$fetchNote"
                    } else {
                        "Updated ${res.data.filesExported} files in ${link.branchShortName}$fetchNote"
                    }
                    snackbarHostState.showSnackbar(msg)
                }
                is GitResult.Failure -> {
                    if (res.error.isSafError) {
                        container.database.repositoryDao().update(repo.copy(safAccessLost = true))
                    }
                    snackbarHostState.showSnackbar(res.error.message)
                }
            }
            syncingBranchKey = null
            syncingBranchProgress = null
        }
    }

    fun openConflictPreview(repo: RepositoryEntity) {
        val treeUri = repo.safTreeUri
        if (treeUri.isNullOrBlank()) {
            safRelinkTarget = repo
            relinkPicker.launch(null)
            return
        }
        scope.launch {
            snackbarHostState.showSnackbar("Scanning ${repo.displayName} folder…")
            when (val res = container.safSyncEngine.buildSyncPlan(repo.repoId, File(repo.localPath), treeUri)) {
                is GitResult.Success -> conflictPreviewPlan = repo to res.data
                is GitResult.Failure -> {
                    if (res.error.isSafError) {
                        container.database.repositoryDao().update(repo.copy(safAccessLost = true))
                    }
                    snackbarHostState.showSnackbar(res.error.message)
                }
            }
        }
    }

    val activeRunningBannerJob = remember(activeJobs) {
        activeJobs.values.filterIsInstance<RepoJobState.Running>().firstOrNull()
    }

    // Sub-screen back handling
    BackHandler(enabled = subScreen != null) {
        subScreen = when (val cur = subScreen) {
            is SubScreen.DiffViewer -> cur.returnTo ?: SubScreen.RepoDetail(cur.repoId)
            is SubScreen.FileEditor -> cur.returnTo ?: SubScreen.RepoDetail(cur.repoId)
            is SubScreen.RepoDetail -> null
            null -> null
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useRail = maxWidth >= 600.dp

        Scaffold(
            contentWindowInsets = WindowInsets.safeDrawing,
            snackbarHost = {
                SnackbarHost(
                    hostState = snackbarHostState,
                    modifier = Modifier.padding(bottom = if (activeRunningBannerJob != null) 76.dp else 0.dp),
                )
            },
            bottomBar = {
                if (!useRail && subScreen == null) {
                    NavigationBar(modifier = Modifier.navigationBarsPadding()) {
                        NavigationBarItem(
                            selected = topTab == 0,
                            onClick = { topTab = 0 },
                            icon = { Icon(Icons.Rounded.FolderCopy, null) },
                            label = { Text(stringResource(R.string.nav_repos)) },
                            modifier = Modifier.testTag("nav_tab_repos"),
                        )
                        NavigationBarItem(
                            selected = topTab == 1,
                            onClick = { topTab = 1 },
                            icon = { Icon(Icons.Rounded.Explore, null) },
                            label = { Text(stringResource(R.string.nav_browse)) },
                            modifier = Modifier.testTag("nav_tab_browse"),
                        )
                        NavigationBarItem(
                            selected = topTab == 2,
                            onClick = { topTab = 2 },
                            icon = { Icon(Icons.Rounded.Settings, null) },
                            label = { Text(stringResource(R.string.nav_settings)) },
                            modifier = Modifier.testTag("nav_tab_settings"),
                        )
                    }
                }
            },
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
            ) {
                if (useRail && subScreen == null) {
                    NavigationRail(modifier = Modifier.fillMaxHeight()) {
                        NavigationRailItem(
                            selected = topTab == 0,
                            onClick = { topTab = 0 },
                            icon = { Icon(Icons.Rounded.FolderCopy, null) },
                            label = { Text(stringResource(R.string.nav_repos)) },
                        )
                        NavigationRailItem(
                            selected = topTab == 1,
                            onClick = { topTab = 1 },
                            icon = { Icon(Icons.Rounded.Explore, null) },
                            label = { Text(stringResource(R.string.nav_browse)) },
                        )
                        NavigationRailItem(
                            selected = topTab == 2,
                            onClick = { topTab = 2 },
                            icon = { Icon(Icons.Rounded.Settings, null) },
                            label = { Text(stringResource(R.string.nav_settings)) },
                        )
                    }
                }

                Column(modifier = Modifier.weight(1f).fillMaxHeight()) {
                    // Non-intrusive top update banner placed above screen chrome so it never covers TopAppBar
                    if (subScreen == null) {
                        UpdateAvailableBanner(
                            state = updateState,
                            dismissedTag = preferences.dismissedUpdateTag,
                            onOpenSheet = { showUpdateSheet = true },
                            onDismiss = { tag ->
                                scope.launch { container.credentialVault.dismissUpdateTag(tag) }
                            },
                        )
                    }

                    Box(modifier = Modifier.weight(1f)) {
                        when (val screen = subScreen) {
                            is SubScreen.RepoDetail -> {
                                val repo = repos.firstOrNull { it.repoId == screen.repoId }
                                if (repo != null) {
                                    val bookmarks by container.database.commitBookmarkDao()
                                        .observeForRepo(repo.repoId)
                                        .collectAsStateWithLifecycle(initialValue = emptyList())
                                    RepoDetailScreen(
                                        repo = repo,
                                        jobState = activeJobs[repo.repoId] ?: RepoJobState.Idle,
                                        bookmarks = bookmarks,
                                        authorName = preferences.authorName,
                                        authorEmail = preferences.authorEmail,
                                        gitRepo = container.gitRepository,
                                        safSyncEngine = container.safSyncEngine,
                                        branchMirrorStore = container.branchMirrorStore,
                                        apiClient = container.remoteApiClient,
                                        credentialVault = container.credentialVault,
                                        initialTab = screen.initialTab,
                                        initialBranchRef = screen.initialBranchRef,
                                        onBack = { subScreen = null },
                                        onPull = { container.jobCoordinator.startPull(repo) },
                                        onPush = { container.jobCoordinator.startPush(repo) },
                                        onApplyPatch = { patchTargetRepo = repo },
                                        onScanSafConflicts = { openConflictPreview(repo) },
                                        onOpenCommitDiff = { commit ->
                                            subScreen = SubScreen.DiffViewer(
                                                repoId = repo.repoId,
                                                title = commit.shortMessage,
                                                subtitle = "${commit.shortSha} · ${commit.authorName}",
                                                commitSha = commit.sha,
                                                returnTo = screen,
                                            )
                                        },
                                        onOpenWorkingDiff = { path, staged ->
                                            subScreen = SubScreen.DiffViewer(
                                                repoId = repo.repoId,
                                                title = path.substringAfterLast('/'),
                                                subtitle = if (staged) "Staged diff · $path" else "Working diff · $path",
                                                workingPath = path,
                                                staged = staged,
                                                returnTo = screen,
                                            )
                                        },
                                        onOpenFileEditor = { relPath ->
                                            subScreen = SubScreen.FileEditor(repo.repoId, relPath, returnTo = screen)
                                        },
                                        onToggleBookmark = { commit, already ->
                                            scope.launch {
                                                if (already) {
                                                    container.database.commitBookmarkDao().delete(repo.repoId, commit.sha)
                                                } else {
                                                    container.database.commitBookmarkDao().insert(
                                                        com.example.core.database.CommitBookmarkEntity(
                                                            repoId = repo.repoId,
                                                            commitSha = commit.sha,
                                                            shortMessage = commit.shortMessage,
                                                        ),
                                                    )
                                                }
                                            }
                                        },
                                        onUpdateRepoMeta = { updated ->
                                            scope.launch { container.database.repositoryDao().update(updated) }
                                        },
                                        onNotify = { msg -> scope.launch { snackbarHostState.showSnackbar(msg) } },
                                    )
                                } else {
                                    subScreen = null
                                }
                            }

                            is SubScreen.DiffViewer -> {
                                val repo = repos.firstOrNull { it.repoId == screen.repoId }
                                if (repo != null) {
                                    DiffViewerScreen(
                                        title = screen.title,
                                        subtitle = screen.subtitle,
                                        precomputedDiffs = screen.precomputedDiffs,
                                        loadRawDiff = {
                                            val dir = File(repo.localPath)
                                            val res = if (screen.commitSha != null) {
                                                container.gitRepository.getRawCommitDiff(dir, screen.commitSha)
                                            } else {
                                                container.gitRepository.getRawWorkingTreeDiff(dir, screen.workingPath, screen.staged)
                                            }
                                            (res as? GitResult.Success)?.data
                                        },
                                        onBack = { subScreen = screen.returnTo ?: SubScreen.RepoDetail(repo.repoId) },
                                        onOpenInEditor = { path ->
                                            subScreen = SubScreen.FileEditor(repo.repoId, path, returnTo = screen)
                                        },
                                    )
                                } else {
                                    subScreen = null
                                }
                            }

                            is SubScreen.FileEditor -> {
                                val repo = repos.firstOrNull { it.repoId == screen.repoId }
                                if (repo != null) {
                                    FileEditorScreen(
                                        repo = repo,
                                        relativePath = screen.relativePath,
                                        gitRepo = container.gitRepository,
                                        safSyncEngine = container.safSyncEngine,
                                        onBack = { subScreen = screen.returnTo ?: SubScreen.RepoDetail(repo.repoId) },
                                        onViewDiff = { path ->
                                            subScreen = SubScreen.DiffViewer(
                                                repoId = repo.repoId,
                                                title = path.substringAfterLast('/'),
                                                subtitle = "Working diff · $path",
                                                workingPath = path,
                                                staged = false,
                                                returnTo = screen,
                                            )
                                        },
                                        onNotify = { msg -> scope.launch { snackbarHostState.showSnackbar(msg) } },
                                    )
                                } else {
                                    subScreen = null
                                }
                            }

                            null -> {
                                when (topTab) {
                                    0 -> RepositoriesScreen(
                                        repos = repos,
                                        activeJobs = activeJobs,
                                        incomingUpdates = incomingUpdatesByRepo,
                                        latestCommits = latestCommitsByRepo,
                                        branchCounts = branchCountsByRepo,
                                        branchOverviews = branchOverviewsByRepo,
                                        mirrorLinks = allMirrorLinks,
                                        syncingBranchKey = syncingBranchKey,
                                        syncingBranchProgress = syncingBranchProgress,
                                        onSyncBranchMirror = { repo, link -> syncBranchMirror(repo, link) },
                                        onUnlinkBranchMirror = { link ->
                                            scope.launch {
                                                container.branchMirrorStore.remove(link.repoId, link.branchFullName)
                                                snackbarHostState.showSnackbar("Unlinked ${link.branchShortName} folder")
                                            }
                                        },
                                        onRepoClick = { subScreen = SubScreen.RepoDetail(it.repoId) },
                                        onOpenBranch = { repo, branchRef ->
                                            subScreen = SubScreen.RepoDetail(
                                                repoId = repo.repoId,
                                                initialBranchRef = branchRef,
                                                initialTab = 0,
                                            )
                                        },
                                        onOpenBranchesTab = { repo ->
                                            subScreen = SubScreen.RepoDetail(
                                                repoId = repo.repoId,
                                                initialTab = 3,
                                            )
                                        },
                                        onPull = { container.jobCoordinator.startPull(it) },
                                        onFetch = { container.jobCoordinator.startFetch(it) },
                                        onApplyPatch = { patchTargetRepo = it },
                                        onOpenSafSync = { openConflictPreview(it) },
                                        onRelinkFolder = { repo ->
                                            safRelinkTarget = repo
                                            relinkPicker.launch(null)
                                        },
                                        onViewLogs = { logsDialogRepo = it },
                                        onDeleteRepo = { repo ->
                                            scope.launch {
                                                container.branchMirrorStore.removeForRepo(repo.repoId)
                                                container.jobCoordinator.deleteRepo(repo)
                                            }
                                        },
                                        onOpenCloneSheet = { cloneSheetPrefill = ClonePrefill() },
                                        onOpenBrowser = { topTab = 1 },
                                        onFixAuth = { topTab = 2 },
                                    )
                                    1 -> RemoteBrowserScreen(
                                        credentials = credentials,
                                        vault = container.credentialVault,
                                        apiClient = container.remoteApiClient,
                                        repoCache = container.remoteRepoCache,
                                        onCloneRemoteRepo = { remoteRepo, credId ->
                                            cloneSheetPrefill = ClonePrefill(
                                                url = remoteRepo.cloneUrl,
                                                name = remoteRepo.name,
                                                branch = remoteRepo.defaultBranch,
                                                credentialId = credId,
                                            )
                                        },
                                    )
                                    2 -> SettingsScreen(
                                        preferences = preferences,
                                        credentials = credentials,
                                        syncLogs = syncLogs,
                                        reposRootDir = container.jobCoordinator.reposRootDir,
                                        repoCount = repos.size,
                                        workspaceRoot = workspaceRoot,
                                        onPickWorkspaceFolder = { workspaceFolderPicker.launch(null) },
                                        vault = container.credentialVault,
                                        apiClient = container.remoteApiClient,
                                        updateManager = container.updateManager,
                                        updateState = updateState,
                                        onOpenUpdateSheet = { showUpdateSheet = true },
                                        onOpenSetupGuide = { showOnboardingManually = true },
                                        onNotify = { msg -> scope.launch { snackbarHostState.showSnackbar(msg) } },
                                    )
                                }
                            }
                        }

                        // Global Persistent Job Banner anchored at bottom above nav/safe area
                        if (activeRunningBannerJob != null) {
                            GlobalJobBanner(
                                visible = true,
                                repoName = activeRunningBannerJob.repoName,
                                phaseTitle = activeRunningBannerJob.phaseTitle,
                                detail = activeRunningBannerJob.detail,
                                fraction = activeRunningBannerJob.fraction,
                                onCancel = { container.jobCoordinator.cancel(activeRunningBannerJob.repoId) },
                                modifier = Modifier.align(Alignment.BottomCenter),
                            )
                        }
                    }
                }
            }
        }
    }

    if (showUpdateSheet) {
        AppUpdateSheet(
            currentVersion = container.updateManager.currentVersionName,
            state = updateState,
            onDownload = { release ->
                container.updateManager.startDownload(release, preferences.updateCredId)
            },
            onCancelDownload = { container.updateManager.cancelDownload() },
            onInstall = { ready ->
                val launched = container.updateManager.launchApkInstaller(ready.apkFile)
                if (!launched) {
                    context.startActivity(container.updateManager.openInstallUnknownAppsSettings())
                }
            },
            onRequestPermissionAndInstall = {
                context.startActivity(container.updateManager.openInstallUnknownAppsSettings())
            },
            onDismiss = { showUpdateSheet = false },
        )
    }

    cloneSheetPrefill?.let { prefill ->
        AddRepoSheet(
            prefill = prefill,
            credentials = credentials,
            vault = container.credentialVault,
            workspaceRoot = workspaceRoot,
            onDismiss = { cloneSheetPrefill = null },
            onStartClone = { url, name, branch, credId, shallow ->
                container.jobCoordinator.startClone(
                    remoteUrl = url,
                    displayName = name,
                    branch = branch,
                    authKeyId = credId,
                    safTreeUri = null,
                    safDisplayName = null,
                    shallow = shallow,
                )
                topTab = 0
            },
        )
    }

    patchTargetRepo?.let { targetRepo ->
        val latestRepo = repos.firstOrNull { it.repoId == targetRepo.repoId } ?: targetRepo
        val job = activeJobs[latestRepo.repoId]
        val isBusy = job is RepoJobState.Running || job is RepoJobState.Cancelling
        ApplyPatchSheet(
            repo = latestRepo,
            defaultAuthorName = preferences.authorName,
            defaultAuthorEmail = preferences.authorEmail,
            uncommittedChangesCount = patchTargetDirtyCount,
            isBusy = isBusy,
            onDismiss = { patchTargetRepo = null },
            onSubmit = { patchText, sourceName, commitMessage, authorName, authorEmail, commitAndPush ->
                container.jobCoordinator.startApplyPatch(
                    repo = latestRepo,
                    patchText = patchText,
                    sourceName = sourceName,
                    commitMessage = commitMessage,
                    authorName = authorName,
                    authorEmail = authorEmail,
                    commitAndPush = commitAndPush,
                    onFinished = { success, _ ->
                        if (success) {
                            patchTargetRepo = null
                        }
                    },
                )
            },
        )
    }

    conflictPreviewPlan?.let { (repo, plan) ->
        SafConflictPreviewSheet(
            plan = plan,
            folderName = repo.safDisplayName ?: "Mirror Folder",
            onCompareConflict = { item ->
                scope.launch {
                    val diff = withContext(Dispatchers.IO) {
                        val intFile = SecurityUtils.resolveSafeRepoFile(File(repo.localPath), item.relativePath)
                        val intText = if (intFile != null && intFile.exists()) intFile.readText(Charsets.UTF_8) else ""
                        val extText = repo.safTreeUri?.let { container.safSyncEngine.readSafFileText(it, item.relativePath) }.orEmpty()
                        UnifiedDiffParser.diffTexts(
                            relativePath = item.relativePath,
                            leftLabel = "Phone Repo",
                            rightLabel = "Mirror Folder",
                            leftText = intText,
                            rightText = extText,
                        )
                    }
                    conflictPreviewPlan = null
                    subScreen = SubScreen.DiffViewer(
                        repoId = repo.repoId,
                        title = "Conflict: ${item.relativePath.substringAfterLast('/')}",
                        subtitle = "Phone Repo vs. Mirror Folder",
                        precomputedDiffs = listOf(diff),
                        returnTo = SubScreen.RepoDetail(repo.repoId),
                    )
                }
            },
            onApply = { choices ->
                conflictPreviewPlan = null
                container.jobCoordinator.applyApprovedSafPlan(repo, plan, choices)
            },
            onDismiss = { conflictPreviewPlan = null },
        )
    }

    logsDialogRepo?.let { repo ->
        val logs = remember(syncLogs, repo.repoId) { syncLogs.filter { it.repoId == repo.repoId }.take(20) }
        AlertDialog(
            onDismissRequest = { logsDialogRepo = null },
            title = { Text("${repo.displayName} Activity") },
            text = {
                if (logs.isEmpty()) {
                    Text("No recorded sync events yet.", style = MaterialTheme.typography.bodyMedium)
                } else {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 280.dp)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        logs.forEach { log ->
                            Text(
                                text = "${log.operation} (${log.status}) · ${TimeFormatter.relative(log.timestampEpochMs)}\n${log.message}",
                                fontFamily = JetBrainsMonoFontFamily,
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.padding(vertical = 2.dp),
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { logsDialogRepo = null }) { Text("Close") }
            },
        )
    }
}
