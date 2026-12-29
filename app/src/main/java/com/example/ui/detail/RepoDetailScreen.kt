package com.example.ui.detail

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.InsertDriveFile
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Archive
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.CompareArrows
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.RestoreFromTrash
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.AccountTree
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material.icons.rounded.ViewList
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.core.common.TimeFormatter
import com.example.core.database.CommitBookmarkEntity
import com.example.core.database.RepositoryEntity
import com.example.core.security.CredentialVault
import com.example.core.security.RemoteProviderType
import com.example.data.git.JGitRepositoryImpl
import com.example.data.remote.RemoteHostApiClient
import com.example.data.sync.BranchMirrorLink
import com.example.data.sync.BranchMirrorStore
import com.example.data.sync.SafSyncEngineImpl
import com.example.domain.git.BranchTimelineBuilder
import com.example.domain.git.BranchTimelineModel
import com.example.domain.git.CommitGraphLayoutEngine
import com.example.domain.git.GraphNodeRow
import com.example.domain.model.BranchInfo
import com.example.domain.model.BranchOverviewItem
import com.example.domain.model.CommitItem
import com.example.domain.model.ConflictResolution
import com.example.domain.model.GitProgress
import com.example.domain.model.GitResult
import com.example.domain.model.IncomingUpdatesInfo
import com.example.domain.model.PullRequestFileChange
import com.example.domain.model.PullRequestItem
import com.example.domain.model.RepoFileEntry
import com.example.domain.model.RepoJobState
import com.example.domain.model.StashEntry
import com.example.domain.model.TimelineBranchTrack
import com.example.domain.model.WorkingTreeStatus
import com.example.ui.components.BranchPill
import com.example.ui.components.CircularWavyBadge
import com.example.ui.components.ShaBadge
import com.example.ui.components.ShimmerSkeletonList
import com.example.ui.components.WavySyncProgressBar
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.PocketGitThemeTokens
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RepoDetailScreen(
    repo: RepositoryEntity,
    jobState: RepoJobState,
    bookmarks: List<CommitBookmarkEntity>,
    authorName: String,
    authorEmail: String,
    gitRepo: JGitRepositoryImpl,
    safSyncEngine: SafSyncEngineImpl,
    branchMirrorStore: BranchMirrorStore,
    apiClient: RemoteHostApiClient,
    credentialVault: CredentialVault,
    initialTab: Int = 0,
    initialBranchRef: String? = null,
    onBack: () -> Unit,
    onPull: () -> Unit,
    onPush: () -> Unit,
    onApplyPatch: () -> Unit,
    onScanSafConflicts: () -> Unit,
    onOpenCommitDiff: (CommitItem) -> Unit,
    onOpenWorkingDiff: (String, Boolean) -> Unit,
    onOpenFileEditor: (String) -> Unit,
    onToggleBookmark: (CommitItem, Boolean) -> Unit,
    onUpdateRepoMeta: (RepositoryEntity) -> Unit,
    onNotify: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val extra = PocketGitThemeTokens.extraColors
    val repoDir = remember(repo.localPath) { File(repo.localPath) }
    var selectedTab by remember(repo.repoId, initialTab) { mutableIntStateOf(initialTab.coerceIn(0, 3)) } // 0=History, 1=Changes, 2=Files, 3=Branches
    // Default to draggable horizontal Map view unless jumping directly into a specific branch's commit list
    var historyViewMode by remember(repo.repoId, initialBranchRef) {
        mutableIntStateOf(if (initialBranchRef.isNullOrBlank()) 0 else 1) // 0=Map, 1=List
    }

    var commits by remember { mutableStateOf<List<CommitItem>>(emptyList()) }
    var graphRows by remember { mutableStateOf<List<GraphNodeRow>>(emptyList()) }
    var loadingCommits by remember { mutableStateOf(true) }
    var hasMoreCommits by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf(WorkingTreeStatus(emptyList(), emptyList(), emptyList(), emptyList(), emptyList())) }
    var branches by remember { mutableStateOf<List<BranchInfo>>(emptyList()) }
    var branchOverviews by remember { mutableStateOf<List<BranchOverviewItem>>(emptyList()) }
    var loadingBranchOverviews by remember { mutableStateOf(true) }
    var timelineBaseCommits by remember { mutableStateOf<List<CommitItem>>(emptyList()) }
    var timelineBranchCommits by remember { mutableStateOf<Map<String, List<CommitItem>>>(emptyMap()) }
    var pullRequests by remember { mutableStateOf<List<PullRequestItem>>(emptyList()) }
    var loadingPrs by remember { mutableStateOf(false) }
    var prStatusMessage by remember { mutableStateOf<String?>(null) }
    var selectedTrack by remember { mutableStateOf<TimelineBranchTrack?>(null) }
    var selectedTrackPrFiles by remember { mutableStateOf<List<PullRequestFileChange>>(emptyList()) }
    var loadingPrFiles by remember { mutableStateOf(false) }
    var isMergingPr by remember { mutableStateOf(false) }
    var mergeError by remember { mutableStateOf<String?>(null) }
    var hasTokenForHost by remember { mutableStateOf(false) }
    var branchMenuOpen by remember { mutableStateOf(false) }
    var fetchingBranches by remember { mutableStateOf(false) }
    var lastObservedCurrentBranch by remember(repo.repoId) { mutableStateOf(repo.currentBranch) }
    var historyBranchRef by remember(repo.repoId, initialBranchRef) {
        mutableStateOf(initialBranchRef?.takeIf { it.isNotBlank() } ?: "refs/heads/${repo.currentBranch}")
    }
    var baseBranchRef by remember(repo.repoId) { mutableStateOf<String?>(null) }
    var uniqueOnly by remember(repo.repoId) { mutableStateOf(false) }
    var showCreateBranchDialog by remember { mutableStateOf(false) }
    var commitMessage by remember { mutableStateOf("") }
    var currentFolderRel by remember { mutableStateOf("") }
    var fileEntries by remember { mutableStateOf<List<RepoFileEntry>>(emptyList()) }
    var fileSearchQuery by remember(repo.repoId) { mutableStateOf("") }
    var fileSearchResults by remember(repo.repoId) { mutableStateOf<List<RepoFileEntry>>(emptyList()) }
    var commitSearchQuery by remember(repo.repoId) { mutableStateOf("") }
    var incomingInfo by remember { mutableStateOf<IncomingUpdatesInfo?>(null) }
    var exportingBranchFullName by remember { mutableStateOf<String?>(null) }
    var syncingAllMirrors by remember { mutableStateOf(false) }
    var exportProgress by remember { mutableStateOf<GitProgress?>(null) }
    var pendingExportAfterPick by remember { mutableStateOf<BranchOverviewItem?>(null) }
    var stashes by remember(repo.repoId) { mutableStateOf<List<StashEntry>>(emptyList()) }
    var showStashSheet by remember { mutableStateOf(false) }
    var showConflictSheet by remember { mutableStateOf(false) }
    var mergeInProgress by remember(repo.repoId) { mutableStateOf(false) }
    var workingTreeActionBusy by remember { mutableStateOf(false) }
    var confirmDiscardFilePath by remember { mutableStateOf<String?>(null) }
    var confirmDiscardAll by remember { mutableStateOf(false) }
    var confirmDeleteBranchItem by remember { mutableStateOf<BranchOverviewItem?>(null) }

    val bookmarkedShas = remember(bookmarks) { bookmarks.map { it.commitSha }.toSet() }
    val isRunning = jobState is RepoJobState.Running || jobState is RepoJobState.Cancelling
    val currentBranchRef = "refs/heads/${repo.currentBranch}"
    val viewingCurrentBranch = historyBranchRef == currentBranchRef
    val viewingBranchLabel = remember(historyBranchRef, branches, repo.currentBranch) {
        branches.firstOrNull { it.fullName == historyBranchRef }?.shortName
            ?: historyBranchRef.removePrefix("refs/heads/").removePrefix("refs/remotes/").ifBlank { repo.currentBranch }
    }
    val baseBranchLabel = remember(baseBranchRef) {
        baseBranchRef?.removePrefix("refs/heads/")?.removePrefix("refs/remotes/")
    }
    val canFilterUnique = baseBranchRef != null && baseBranchRef != historyBranchRef
    val allMirrorLinks by branchMirrorStore.allLinks.collectAsStateWithLifecycle()
    val workspaceRoot by branchMirrorStore.workspaceRoot.collectAsStateWithLifecycle()
    val repoMirrorLinks = remember(allMirrorLinks, repo.repoId) {
        allMirrorLinks
            .filter { it.repoId == repo.repoId }
            .associateBy { it.branchFullName }
    }
    val effectiveWorkspaceUri = workspaceRoot?.treeUri?.takeIf { it.isNotBlank() }
        ?: repo.safTreeUri?.takeIf { !repo.safAccessLost && it.isNotBlank() }
    val effectiveWorkspaceName = workspaceRoot?.effectiveDisplayPath?.takeIf { it.isNotBlank() }
        ?: repo.safDisplayName?.takeIf { !repo.safAccessLost && it.isNotBlank() }
    val hasValidMirrorParent = !effectiveWorkspaceUri.isNullOrBlank()

    suspend fun resolveCredential(): Pair<RemoteProviderType?, String?> {
        val meta = repo.authKeyId?.let { credentialVault.getCredentialById(it) }
        val token = repo.authKeyId?.let { credentialVault.getToken(it) }
        hasTokenForHost = !token.isNullOrBlank()
        return meta?.providerType to token
    }

    suspend fun loadPullRequests() {
        loadingPrs = true
        val (provider, token) = resolveCredential()
        when (val res = apiClient.fetchPullRequests(repo.remoteUrl, provider, token)) {
            is GitResult.Success -> {
                pullRequests = res.data
                prStatusMessage = if (res.data.isEmpty()) "No PRs/MRs found on host" else null
            }
            is GitResult.Failure -> {
                prStatusMessage = res.error.message
            }
        }
        loadingPrs = false
    }

    val timelineModel: BranchTimelineModel = remember(
        branchOverviews,
        timelineBaseCommits,
        timelineBranchCommits,
        pullRequests,
        repo.currentBranch,
        extra.branchLanes.size,
    ) {
        BranchTimelineBuilder.build(
            branchOverviews = branchOverviews,
            baseCommits = timelineBaseCommits,
            branchCommitsByFullName = timelineBranchCommits,
            pullRequests = pullRequests,
            baseBranchNameFallback = repo.currentBranch,
            paletteSize = extra.branchLanes.size,
        )
    }

    suspend fun refreshStatusAndBranches(): Int {
        (gitRepo.getWorkingTreeStatus(repoDir) as? GitResult.Success)?.let {
            status = it.data
            if (it.data.totalCount != repo.changedFilesCount) {
                onUpdateRepoMeta(repo.copy(changedFilesCount = it.data.totalCount))
            }
        }
        val fetchedBranches = (gitRepo.listBranches(repoDir) as? GitResult.Success)?.data
        if (fetchedBranches != null) {
            branches = fetchedBranches
        }
        baseBranchRef = gitRepo.getDefaultBranchRef(repoDir)
        (gitRepo.getBranchesOverview(repoDir) as? GitResult.Success)?.let {
            branchOverviews = it.data
        }
        val (baseC, perBranchC) = gitRepo.getTimelineCommitsBundle(repoDir)
        timelineBaseCommits = baseC
        timelineBranchCommits = perBranchC
        stashes = gitRepo.listStashes(repoDir)
        mergeInProgress = gitRepo.isMergeInProgress(repoDir)
        loadingBranchOverviews = false
        return fetchedBranches?.size ?: branches.size
    }

    fun runSyncAllMirrors() {
        val targets = repoMirrorLinks.values.toList()
        if (targets.isEmpty() || syncingAllMirrors || exportingBranchFullName != null) return
        scope.launch {
            syncingAllMirrors = true
            var updatedCount = 0
            var unchangedCount = 0
            var failCount = 0
            targets.forEachIndexed { idx, link ->
                exportingBranchFullName = link.branchFullName
                exportProgress = GitProgress("Checking ${idx + 1}/${targets.size}: ${link.branchShortName}…")
                val parentUri = Uri.parse(effectiveWorkspaceUri ?: link.parentTreeUri)
                val fetchRes = if (repo.remoteUrl.isNotBlank()) {
                    gitRepo.fetchSingleBranch(
                        repoId = repo.repoId,
                        repoDir = repoDir,
                        remoteUrl = repo.remoteUrl,
                        branchShortName = link.branchShortName,
                        authKeyId = repo.authKeyId,
                        isActive = { true },
                        onProgress = { exportProgress = it },
                    )
                } else null
                val remoteSha = (fetchRes as? GitResult.Success)?.data.orEmpty()
                val remoteBranchShort = link.branchShortName
                    .removePrefix("origin/")
                    .removePrefix("refs/remotes/origin/")
                    .removePrefix("refs/heads/")
                val isRemoteLink = link.branchFullName.startsWith("refs/remotes/")
                val localAheadCount = branchOverviews.firstOrNull { it.branch.fullName == link.branchFullName }?.aheadCount ?: 0
                val exportRef = when {
                    isRemoteLink -> link.branchFullName
                    localAheadCount > 0 -> link.branchFullName
                    remoteSha.isNotBlank() -> "refs/remotes/origin/$remoteBranchShort"
                    else -> link.branchFullName
                }
                when (
                    val res = safSyncEngine.exportBranchTreeToSaf(
                        repoDir = repoDir,
                        branchFullName = exportRef,
                        branchShortName = link.branchShortName,
                        parentTreeUri = parentUri,
                        repoFolderName = repo.displayName,
                        workspaceSubfolderName = workspaceRoot?.rootFolderName,
                        skipIfCommitShaEquals = link.lastSyncedCommitSha,
                        existingFilesCount = link.filesCount,
                        onProgress = { exportProgress = it },
                    )
                ) {
                    is GitResult.Success -> {
                        branchMirrorStore.upsert(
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
                        if (res.data.skippedUnchanged) unchangedCount++ else updatedCount++
                    }
                    is GitResult.Failure -> {
                        failCount++
                        if (res.error.isSafError) {
                            onUpdateRepoMeta(repo.copy(safAccessLost = true))
                        }
                    }
                }
            }
            exportingBranchFullName = null
            exportProgress = null
            syncingAllMirrors = false
            refreshStatusAndBranches()
            val summary = buildString {
                if (updatedCount > 0) append("Updated $updatedCount folder(s)")
                if (unchangedCount > 0) {
                    if (isNotEmpty()) append(" · ")
                    append("$unchangedCount already up to date")
                }
                if (failCount > 0) {
                    if (isNotEmpty()) append(" · ")
                    append("$failCount failed")
                }
                if (isEmpty()) append("Nothing to sync")
            }
            onNotify(summary)
        }
    }

    fun runFetchAndMirrorBranch(
        item: BranchOverviewItem,
        parentTreeUri: Uri,
        workspaceSubfolderOverride: String? = workspaceRoot?.rootFolderName,
    ) {
        scope.launch {
            val existingLink = repoMirrorLinks[item.branch.fullName]
            exportingBranchFullName = item.branch.fullName
            exportProgress = GitProgress("Checking ${item.branch.shortName}…")

            // Step 1: targeted single-branch fetch (never switches HEAD, works on shallow clones too)
            val fetchRes = if (repo.remoteUrl.isNotBlank()) {
                gitRepo.fetchSingleBranch(
                    repoId = repo.repoId,
                    repoDir = repoDir,
                    remoteUrl = repo.remoteUrl,
                    branchShortName = item.branch.shortName,
                    authKeyId = repo.authKeyId,
                    isActive = { true },
                    onProgress = { exportProgress = it },
                )
            } else {
                null
            }
            val remoteSha = (fetchRes as? GitResult.Success)?.data.orEmpty()
            val remoteBranchShort = item.branch.shortName
                .removePrefix("origin/")
                .removePrefix("refs/remotes/origin/")
                .removePrefix("refs/heads/")
            val exportRef = when {
                item.branch.isRemote -> item.branch.fullName
                item.aheadCount > 0 -> item.branch.fullName
                remoteSha.isNotBlank() -> "refs/remotes/origin/$remoteBranchShort"
                else -> item.branch.fullName
            }
            val fetchNote = if (fetchRes is GitResult.Failure) " (offline — checked local copy)" else ""

            // Step 2: export into <Workspace>/<repoName>/<branchName>/ (skips rewriting files if SHA is unchanged & folder exists)
            exportProgress = GitProgress("Syncing ${item.branch.shortName}…")
            when (
                val res = safSyncEngine.exportBranchTreeToSaf(
                    repoDir = repoDir,
                    branchFullName = exportRef,
                    branchShortName = item.branch.shortName,
                    parentTreeUri = parentTreeUri,
                    repoFolderName = repo.displayName,
                    workspaceSubfolderName = workspaceSubfolderOverride,
                    skipIfCommitShaEquals = existingLink?.lastSyncedCommitSha,
                    existingFilesCount = existingLink?.filesCount ?: 0,
                    onProgress = { exportProgress = it },
                )
            ) {
                is GitResult.Success -> {
                    branchMirrorStore.upsert(
                        BranchMirrorLink(
                            repoId = repo.repoId,
                            branchFullName = item.branch.fullName,
                            branchShortName = item.branch.shortName,
                            parentTreeUri = parentTreeUri.toString(),
                            subfolderName = res.data.subfolderName,
                            displayPath = res.data.folderDisplayPath,
                            lastSyncedCommitSha = res.data.syncedCommitSha,
                            lastSyncedEpochMs = System.currentTimeMillis(),
                            filesCount = res.data.filesExported,
                            repoFolderName = res.data.repoFolderName,
                        ),
                    )
                    refreshStatusAndBranches()
                    val msg = if (res.data.skippedUnchanged) {
                        "${item.branch.shortName} is already up to date (${res.data.folderDisplayPath})$fetchNote"
                    } else {
                        "Updated ${res.data.filesExported} files in ${res.data.folderDisplayPath}$fetchNote"
                    }
                    onNotify(msg)
                }
                is GitResult.Failure -> {
                    if (res.error.isSafError) {
                        onUpdateRepoMeta(repo.copy(safAccessLost = true))
                    }
                    onNotify(res.error.message)
                }
            }
            exportingBranchFullName = null
            exportProgress = null
        }
    }

    val branchExportFolderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri: Uri? ->
        val pending = pendingExportAfterPick
        pendingExportAfterPick = null
        if (uri != null) {
            try {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
                )
            } catch (_: Exception) {
            }
            val display = safSyncEngine.resolveTreeDisplayName(uri)
            val subfolder = workspaceRoot?.rootFolderName?.ifBlank { "PocketGit" } ?: "PocketGit"
            scope.launch {
                val alreadyNamed = safSyncEngine.matchesFolderName(uri, subfolder)
                val targetSubfolder = if (alreadyNamed) "" else subfolder
                val readyPath = if (alreadyNamed) {
                    GitResult.Success("" to display)
                } else {
                    safSyncEngine.ensureNestedDirDocId(uri, listOf(subfolder))
                }
                if (readyPath is GitResult.Success) {
                    branchMirrorStore.setWorkspaceRoot(
                        treeUri = uri.toString(),
                        displayName = display,
                        rootFolderName = targetSubfolder,
                    )
                    if (repo.safTreeUri.isNullOrBlank() || repo.safAccessLost) {
                        onUpdateRepoMeta(
                            repo.copy(
                                safTreeUri = uri.toString(),
                                safDisplayName = display,
                                safAccessLost = false,
                            ),
                        )
                    }
                    if (pending != null) {
                        runFetchAndMirrorBranch(pending, uri, workspaceSubfolderOverride = targetSubfolder)
                    } else {
                        onNotify("Working directory ready: ${readyPath.data.second}")
                    }
                } else if (readyPath is GitResult.Failure) {
                    onNotify(readyPath.error.message)
                }
            }
        }
    }

    suspend fun loadCommits(reset: Boolean) {
        if (reset) loadingCommits = true
        val skip = if (reset) 0 else commits.size
        val excludeRef = if (uniqueOnly && canFilterUnique) baseBranchRef else null
        when (
            val res = gitRepo.getLogPage(
                repoDir = repoDir,
                skip = skip,
                limit = 50,
                branchRef = historyBranchRef,
                excludeRef = excludeRef,
            )
        ) {
            is GitResult.Success -> {
                val combined = if (reset) res.data else (commits + res.data).distinctBy { it.sha }
                commits = combined
                hasMoreCommits = res.data.size >= 50
                graphRows = withContext(Dispatchers.Default) {
                    CommitGraphLayoutEngine.compute(combined, extra.branchLanes.size)
                }
            }
            is GitResult.Failure -> onNotify(res.error.message)
        }
        loadingCommits = false
    }

    suspend fun loadFiles(rel: String) {
        fileEntries = withContext(Dispatchers.IO) {
            val dir = if (rel.isEmpty()) repoDir else File(repoDir, rel)
            val children = dir.listFiles()?.filterNot { it.name.equals(".git", ignoreCase = true) }.orEmpty()
            children
                .sortedWith(compareByDescending<File> { it.isDirectory }.thenBy { it.name.lowercase() })
                .map { f ->
                    RepoFileEntry(
                        name = f.name,
                        relativePath = f.relativeTo(repoDir).path.replace(File.separatorChar, '/'),
                        isDirectory = f.isDirectory,
                        sizeBytes = if (f.isFile) f.length() else 0L,
                        lastModifiedMs = f.lastModified(),
                    )
                }
        }
    }

    // Only reset History branch filter when the user actually switches/creates a branch while viewing this screen
    LaunchedEffect(repo.repoId, repo.currentBranch) {
        if (repo.currentBranch != lastObservedCurrentBranch) {
            lastObservedCurrentBranch = repo.currentBranch
            historyBranchRef = "refs/heads/${repo.currentBranch}"
            uniqueOnly = false
        }
    }

    LaunchedEffect(repo.repoId, repo.headCommitSha, repo.behindCount, jobState is RepoJobState.Succeeded) {
        refreshStatusAndBranches()
        loadCommits(reset = true)
        loadFiles(currentFolderRel)
        incomingInfo = if (repo.behindCount > 0) {
            (gitRepo.getIncomingUpdates(repoDir) as? GitResult.Success)?.data
        } else {
            null
        }
    }

    LaunchedEffect(repo.repoId, repo.remoteUrl, repo.authKeyId) {
        loadPullRequests()
    }

    LaunchedEffect(selectedTrack?.id) {
        val pr = selectedTrack?.pullRequest
        mergeError = null
        if (pr != null) {
            loadingPrFiles = true
            selectedTrackPrFiles = emptyList()
            val (provider, token) = resolveCredential()
            when (val res = apiClient.fetchPullRequestFiles(repo.remoteUrl, provider, token, pr.number)) {
                is GitResult.Success -> selectedTrackPrFiles = res.data
                is GitResult.Failure -> Unit
            }
            loadingPrFiles = false
        } else {
            selectedTrackPrFiles = emptyList()
            loadingPrFiles = false
        }
    }

    LaunchedEffect(historyBranchRef, uniqueOnly, baseBranchRef) {
        loadCommits(reset = true)
    }

    LaunchedEffect(currentFolderRel) {
        loadFiles(currentFolderRel)
    }

    LaunchedEffect(fileSearchQuery, repo.repoId) {
        val q = fileSearchQuery.trim()
        fileSearchResults = if (q.isEmpty()) emptyList() else gitRepo.searchFiles(repoDir, q)
    }

    Column(modifier = modifier.fillMaxSize()) {
        TopAppBar(
            navigationIcon = {
                IconButton(onClick = onBack, modifier = Modifier.testTag("detail_back_button")) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back to repositories")
                }
            },
            title = {
                Column {
                    Text(
                        text = repo.displayName,
                        style = MaterialTheme.typography.titleLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Box {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .clickable {
                                    branchMenuOpen = true
                                    scope.launch { refreshStatusAndBranches() }
                                }
                                .padding(vertical = 1.dp),
                        ) {
                            BranchPill(label = repo.currentBranch, isHead = true)
                            if (branches.size > 1) {
                                Text(
                                    text = " +${branches.size - 1}",
                                    fontSize = 10.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Icon(Icons.Rounded.KeyboardArrowDown, null, modifier = Modifier.size(16.dp))
                        }
                        DropdownMenu(expanded = branchMenuOpen, onDismissRequest = { branchMenuOpen = false }) {
                            DropdownMenuItem(
                                text = { Text(if (fetchingBranches) "Fetching branches…" else "Fetch all branches", color = MaterialTheme.colorScheme.primary) },
                                leadingIcon = {
                                    if (fetchingBranches) CircularWavyBadge(size = 16.dp)
                                    else Icon(Icons.Rounded.Refresh, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                                },
                                enabled = !fetchingBranches,
                                onClick = {
                                    scope.launch {
                                        fetchingBranches = true
                                        when (
                                            val fRes = gitRepo.fetchRepo(
                                                repoId = repo.repoId,
                                                repoDir = repoDir,
                                                remoteUrl = repo.remoteUrl,
                                                authKeyId = repo.authKeyId,
                                                isActive = { true },
                                                onProgress = {},
                                            )
                                        ) {
                                            is GitResult.Success -> {
                                                val count = refreshStatusAndBranches()
                                                onUpdateRepoMeta(
                                                    repo.copy(
                                                        aheadCount = fRes.data.ahead,
                                                        behindCount = fRes.data.behind,
                                                        lastFetchedEpochMs = System.currentTimeMillis(),
                                                    ),
                                                )
                                                onNotify("Fetched $count branches")
                                            }
                                            is GitResult.Failure -> onNotify(fRes.error.message)
                                        }
                                        fetchingBranches = false
                                    }
                                },
                            )
                            branches.forEach { b ->
                                DropdownMenuItem(
                                    text = {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        ) {
                                            Text(b.shortName, fontFamily = JetBrainsMonoFontFamily, fontSize = 13.sp)
                                            if (b.isRemote) {
                                                Text(
                                                    text = "remote",
                                                    fontSize = 10.sp,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    modifier = Modifier
                                                        .clip(RoundedCornerShape(4.dp))
                                                        .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                                                        .padding(horizontal = 4.dp, vertical = 1.dp),
                                                )
                                            }
                                        }
                                    },
                                    leadingIcon = if (b.isRemote) {
                                        { Icon(Icons.Rounded.Cloud, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(16.dp)) }
                                    } else null,
                                    trailingIcon = if (b.isCurrent) {
                                        { Icon(Icons.Rounded.CheckCircle, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(16.dp)) }
                                    } else null,
                                    onClick = {
                                        branchMenuOpen = false
                                        if (!b.isCurrent) {
                                            scope.launch {
                                                when (val res = gitRepo.checkoutBranch(repo.repoId, repoDir, b.shortName, isRemote = b.isRemote)) {
                                                    is GitResult.Success -> {
                                                        val (localBranch, newHead) = res.data
                                                        onUpdateRepoMeta(repo.copy(currentBranch = localBranch, headCommitSha = newHead))
                                                        refreshStatusAndBranches()
                                                        onNotify("Switched to $localBranch")
                                                    }
                                                    is GitResult.Failure -> onNotify(res.error.message)
                                                }
                                            }
                                        }
                                    },
                                )
                            }
                            DropdownMenuItem(
                                text = { Text("+ New branch…", color = MaterialTheme.colorScheme.primary) },
                                leadingIcon = { Icon(Icons.Rounded.Add, null, tint = MaterialTheme.colorScheme.primary) },
                                onClick = {
                                    branchMenuOpen = false
                                    showCreateBranchDialog = true
                                },
                            )
                        }
                    }
                }
            },
            actions = {
                IconButton(
                    onClick = onPull,
                    enabled = !isRunning,
                    modifier = Modifier.testTag("detail_pull_button"),
                ) {
                    if (isRunning) CircularWavyBadge(size = 18.dp)
                    else Icon(Icons.Rounded.Sync, contentDescription = "Pull")
                }
                IconButton(
                    onClick = onPush,
                    enabled = !isRunning,
                    modifier = Modifier.testTag("detail_push_button"),
                ) {
                    Icon(Icons.Rounded.ArrowUpward, contentDescription = "Push")
                }
            },
            colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent),
        )

        if (jobState is RepoJobState.Running) {
            Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                Text(
                    "${jobState.phaseTitle}${jobState.detail?.let { " · $it" }.orEmpty()}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                )
                WavySyncProgressBar(fraction = jobState.fraction)
            }
        }

        val latestCommitMs = commits.firstOrNull()?.commitTimeEpochMs
        val lastUpdateMs = when {
            latestCommitMs != null && latestCommitMs > 0L -> latestCommitMs
            repo.lastFetchedEpochMs > 0L -> repo.lastFetchedEpochMs
            else -> 0L
        }
        if (lastUpdateMs > 0L) {
            val labelPrefix = if (latestCommitMs != null && latestCommitMs > 0L) {
                "Last commit on $viewingBranchLabel"
            } else {
                "Last synced"
            }
            Text(
                text = "$labelPrefix · ${TimeFormatter.timestampWithGap(lastUpdateMs)}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp),
            )
        }

        // 4-tab bar: History, Changes, Files, Branches
        PrimaryTabRow(
            selectedTabIndex = selectedTab,
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 4.dp),
        ) {
            val changeLabel = if (status.totalCount > 0) "Changes (${status.totalCount})" else "Changes"
            val branchLabel = if (branches.size > 1) "Branches (${branches.size})" else "Branches"
            listOf("History", changeLabel, "Files", branchLabel).forEachIndexed { idx, label ->
                Tab(
                    selected = selectedTab == idx,
                    onClick = { selectedTab = idx },
                    text = {
                        Text(
                            text = label,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            fontSize = 12.sp,
                        )
                    },
                    modifier = Modifier.testTag("detail_tab_$idx"),
                )
            }
        }

        when (selectedTab) {
            0 -> {
                Column(modifier = Modifier.weight(1f)) {
                    // Map / List view mode switch
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        FilterChip(
                            selected = historyViewMode == 0,
                            onClick = { historyViewMode = 0 },
                            leadingIcon = { Icon(Icons.Rounded.AccountTree, contentDescription = null, modifier = Modifier.size(16.dp)) },
                            label = { Text("Branch history", fontSize = 12.sp) },
                            modifier = Modifier.testTag("history_mode_map"),
                        )
                        FilterChip(
                            selected = historyViewMode == 1,
                            onClick = { historyViewMode = 1 },
                            leadingIcon = { Icon(Icons.Rounded.ViewList, contentDescription = null, modifier = Modifier.size(16.dp)) },
                            label = { Text("Commit list", fontSize = 12.sp) },
                            modifier = Modifier.testTag("history_mode_list"),
                        )
                    }

                    if (historyViewMode == 0) {
                        val incoming = incomingInfo
                        if (incoming != null && incoming.commits.isNotEmpty()) {
                            IncomingUpdatesCard(
                                info = incoming,
                                isPulling = isRunning,
                                onPull = onPull,
                                onInspectCommit = onOpenCommitDiff,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                            )
                        }
                        BranchTimelineMap(
                            model = timelineModel,
                            prCount = pullRequests.size,
                            loadingPrs = loadingPrs,
                            prStatusMessage = prStatusMessage,
                            onRefreshPrs = {
                                scope.launch {
                                    loadPullRequests()
                                    refreshStatusAndBranches()
                                }
                            },
                            onTrackClick = { track ->
                                selectedTrack = track
                            },
                            modifier = Modifier.weight(1f),
                        )
                    } else {
                    if (branches.size > 1) {
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.testTag("history_branch_filter_row"),
                        ) {
                            items(branches, key = { it.fullName }) { b ->
                                val selected = historyBranchRef == b.fullName
                                FilterChip(
                                    selected = selected,
                                    onClick = {
                                        historyBranchRef = b.fullName
                                        if (b.fullName == baseBranchRef) uniqueOnly = false
                                    },
                                    label = {
                                        Text(
                                            text = if (b.isCurrent) "${b.shortName} (HEAD)" else b.shortName,
                                            fontFamily = JetBrainsMonoFontFamily,
                                            fontSize = 12.sp,
                                            maxLines = 1,
                                        )
                                    },
                                    leadingIcon = if (b.isRemote) {
                                        { Icon(Icons.Rounded.Cloud, null, modifier = Modifier.size(14.dp)) }
                                    } else null,
                                    modifier = Modifier.testTag("history_branch_chip_${b.shortName}"),
                                )
                            }
                        }
                    }

                    if (canFilterUnique && baseBranchLabel != null) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            FilterChip(
                                selected = !uniqueOnly,
                                onClick = { uniqueOnly = false },
                                label = { Text("Full branch", fontSize = 12.sp) },
                                modifier = Modifier.testTag("history_scope_full"),
                            )
                            FilterChip(
                                selected = uniqueOnly,
                                onClick = { uniqueOnly = true },
                                label = { Text("Only $viewingBranchLabel", fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                modifier = Modifier.testTag("history_scope_unique"),
                            )
                        }
                    }

                    if (commits.isNotEmpty() || commitSearchQuery.isNotEmpty()) {
                        OutlinedTextField(
                            value = commitSearchQuery,
                            onValueChange = { commitSearchQuery = it },
                            placeholder = { Text("Search commits, authors, or SHA…", fontSize = 13.sp) },
                            leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null, modifier = Modifier.size(18.dp)) },
                            trailingIcon = if (commitSearchQuery.isNotEmpty()) {
                                {
                                    IconButton(onClick = { commitSearchQuery = "" }) {
                                        Icon(Icons.Rounded.Close, contentDescription = "Clear search", modifier = Modifier.size(18.dp))
                                    }
                                }
                            } else null,
                            singleLine = true,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 4.dp)
                                .testTag("history_search_input"),
                        )
                    }

                    val filteredGraphRows = remember(graphRows, commitSearchQuery) {
                        val q = commitSearchQuery.trim().lowercase()
                        if (q.isEmpty()) graphRows
                        else graphRows.filter { row ->
                            val c = row.commit
                            c.shortMessage.lowercase().contains(q) ||
                                c.fullMessage.lowercase().contains(q) ||
                                c.authorName.lowercase().contains(q) ||
                                c.sha.lowercase().contains(q)
                        }
                    }

                    if (loadingCommits) {
                        ShimmerSkeletonList(count = 7)
                    } else if (filteredGraphRows.isEmpty()) {
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth()
                                .padding(24.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(
                                    text = when {
                                        commitSearchQuery.isNotBlank() -> "No commits matching \"$commitSearchQuery\""
                                        uniqueOnly && baseBranchLabel != null -> "No commits unique to $viewingBranchLabel yet"
                                        else -> "No commits on $viewingBranchLabel"
                                    },
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                Text(
                                    text = when {
                                        commitSearchQuery.isNotBlank() -> "Try a different message, author, or SHA prefix."
                                        uniqueOnly && baseBranchLabel != null -> "This branch matches $baseBranchLabel with no separate commits."
                                        else -> "Fetch or pull to load commit history for this branch."
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                if (uniqueOnly) {
                                    FilledTonalButton(onClick = { uniqueOnly = false }) {
                                        Text("Show full branch history")
                                    }
                                }
                            }
                        }
                    } else {
                        LazyColumn(
                            modifier = Modifier.weight(1f),
                            contentPadding = PaddingValues(start = 8.dp, end = 12.dp, bottom = 24.dp),
                        ) {
                            val incoming = incomingInfo
                            if (viewingCurrentBranch && incoming != null && incoming.commits.isNotEmpty() && commitSearchQuery.isBlank()) {
                                item(key = "incoming_updates_card") {
                                    IncomingUpdatesCard(
                                        info = incoming,
                                        isPulling = isRunning,
                                        onPull = onPull,
                                        onInspectCommit = onOpenCommitDiff,
                                        modifier = Modifier.padding(start = 8.dp, end = 4.dp, bottom = 10.dp),
                                    )
                                }
                            }
                            items(filteredGraphRows, key = { it.commit.sha }) { row ->
                                CommitGraphRowItem(
                                    row = row,
                                    laneColors = extra.branchLanes,
                                    isBookmarked = row.commit.sha in bookmarkedShas,
                                    onClick = { onOpenCommitDiff(row.commit) },
                                    onToggleBookmark = { onToggleBookmark(row.commit, row.commit.sha in bookmarkedShas) },
                                )
                            }
                            if (hasMoreCommits && commitSearchQuery.isBlank()) {
                                item {
                                    Box(
                                        modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        FilledTonalButton(onClick = { scope.launch { loadCommits(reset = false) } }) {
                                            Text("Load older commits")
                                        }
                                    }
                                }
                            }
                        }
                    }
                    }
                }
            }
            1 -> {
                ChangesTabContent(
                    repo = repo,
                    status = status,
                    stashCount = stashes.size,
                    mergeInProgress = mergeInProgress || status.conflicted.isNotEmpty(),
                    commitMessage = commitMessage,
                    onCommitMessageChange = { commitMessage = it },
                    onScanSafConflicts = onScanSafConflicts,
                    onOpenStash = {
                        scope.launch {
                            stashes = gitRepo.listStashes(repoDir)
                            showStashSheet = true
                        }
                    },
                    onApplyPatch = onApplyPatch,
                    onOpenConflictResolver = { showConflictSheet = true },
                    onDiscardAll = { confirmDiscardAll = true },
                    onDiscardFile = { path -> confirmDiscardFilePath = path },
                    onStageAll = {
                        scope.launch {
                            val all = (status.modified + status.untracked + status.deleted).distinct()
                            gitRepo.stagePaths(repo.repoId, repoDir, all)
                            refreshStatusAndBranches()
                        }
                    },
                    onToggleStage = { path, currentlyStaged ->
                        scope.launch {
                            if (currentlyStaged) gitRepo.unstagePaths(repo.repoId, repoDir, listOf(path))
                            else gitRepo.stagePaths(repo.repoId, repoDir, listOf(path))
                            refreshStatusAndBranches()
                        }
                    },
                    onOpenDiff = onOpenWorkingDiff,
                    onOpenEditor = onOpenFileEditor,
                    onCommit = { andPush ->
                        scope.launch {
                            val effName = repo.gitAuthorName?.takeIf { it.isNotBlank() } ?: authorName
                            val effEmail = repo.gitAuthorEmail?.takeIf { it.isNotBlank() } ?: authorEmail
                            when (val res = gitRepo.commit(repo.repoId, repoDir, commitMessage, effName, effEmail)) {
                                is GitResult.Success -> {
                                    commitMessage = ""
                                    onUpdateRepoMeta(repo.copy(headCommitSha = res.data))
                                    refreshStatusAndBranches()
                                    loadCommits(reset = true)
                                    onNotify("Committed ${res.data.take(7)}")
                                    if (andPush) onPush()
                                }
                                is GitResult.Failure -> onNotify(res.error.message)
                            }
                        }
                    },
                    modifier = Modifier.weight(1f),
                )
            }
            2 -> {
                FilesTabContent(
                    currentFolderRel = currentFolderRel,
                    entries = fileEntries,
                    searchQuery = fileSearchQuery,
                    searchResults = fileSearchResults,
                    onSearchQueryChange = { fileSearchQuery = it },
                    onNavigateFolder = {
                        fileSearchQuery = ""
                        currentFolderRel = it
                    },
                    onOpenFile = onOpenFileEditor,
                    modifier = Modifier.weight(1f),
                )
            }
            3 -> {
                BranchesTabContent(
                    items = branchOverviews,
                    mirrorLinks = repoMirrorLinks,
                    loading = loadingBranchOverviews,
                    fetchingBranches = fetchingBranches,
                    repoDisplayName = repo.displayName,
                    mirrorFolderName = effectiveWorkspaceName,
                    hasLinkedMirror = hasValidMirrorParent,
                    exportingBranchFullName = exportingBranchFullName,
                    syncingAllMirrors = syncingAllMirrors,
                    exportProgress = exportProgress,
                    onFetchAllBranches = {
                        scope.launch {
                            fetchingBranches = true
                            when (
                                val fRes = gitRepo.fetchRepo(
                                    repoId = repo.repoId,
                                    repoDir = repoDir,
                                    remoteUrl = repo.remoteUrl,
                                    authKeyId = repo.authKeyId,
                                    isActive = { true },
                                    onProgress = {},
                                )
                            ) {
                                is GitResult.Success -> {
                                    val count = refreshStatusAndBranches()
                                    onUpdateRepoMeta(
                                        repo.copy(
                                            aheadCount = fRes.data.ahead,
                                            behindCount = fRes.data.behind,
                                            lastFetchedEpochMs = System.currentTimeMillis(),
                                        ),
                                    )
                                    onNotify("Fetched $count branches")
                                }
                                is GitResult.Failure -> onNotify(fRes.error.message)
                            }
                            fetchingBranches = false
                        }
                    },
                    onCreateBranch = { showCreateBranchDialog = true },
                    onViewBranchHistory = { item ->
                        historyBranchRef = item.branch.fullName
                        if (item.isBaseBranch) uniqueOnly = false
                        selectedTab = 0
                    },
                    onCheckoutBranch = { item ->
                        scope.launch {
                            when (
                                val res = gitRepo.checkoutBranch(
                                    repo.repoId,
                                    repoDir,
                                    item.branch.shortName,
                                    isRemote = item.branch.isRemote,
                                )
                            ) {
                                is GitResult.Success -> {
                                    val (localBranch, newHead) = res.data
                                    onUpdateRepoMeta(repo.copy(currentBranch = localBranch, headCommitSha = newHead))
                                    refreshStatusAndBranches()
                                    onNotify("Switched to $localBranch")
                                }
                                is GitResult.Failure -> onNotify(res.error.message)
                            }
                        }
                    },
                    onFetchAndMirrorBranch = { item ->
                        val parentUriStr = effectiveWorkspaceUri
                            ?: repoMirrorLinks[item.branch.fullName]?.parentTreeUri?.takeIf { it.isNotBlank() }
                        if (!parentUriStr.isNullOrBlank()) {
                            runFetchAndMirrorBranch(item, Uri.parse(parentUriStr))
                        } else {
                            pendingExportAfterPick = item
                            branchExportFolderPicker.launch(null)
                        }
                    },
                    onSyncAllMirrors = { runSyncAllMirrors() },
                    onUnlinkBranchMirror = { item ->
                        scope.launch {
                            branchMirrorStore.remove(repo.repoId, item.branch.fullName)
                            onNotify("Unlinked ${item.branch.shortName} folder")
                        }
                    },
                    onDeleteBranch = { item -> confirmDeleteBranchItem = item },
                    onPickMirrorParent = {
                        pendingExportAfterPick = null
                        branchExportFolderPicker.launch(null)
                    },
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }

    selectedTrack?.let { track ->
        BranchTimelineDetailSheet(
            track = track,
            prFiles = selectedTrackPrFiles,
            loadingPrFiles = loadingPrFiles,
            isMergingPr = isMergingPr,
            mergeError = mergeError,
            canMergePr = hasTokenForHost,
            onMergePr = { method, title ->
                val pr = track.pullRequest ?: return@BranchTimelineDetailSheet
                scope.launch {
                    isMergingPr = true
                    mergeError = null
                    val (provider, token) = resolveCredential()
                    when (
                        val res = apiClient.mergePullRequest(
                            remoteUrl = repo.remoteUrl,
                            provider = provider,
                            token = token,
                            number = pr.number,
                            method = method,
                            commitTitle = title,
                        )
                    ) {
                        is GitResult.Success -> {
                            onNotify(res.data)
                            selectedTrack = null
                            // Sync remote Git refs & PR list so the map reflects the merge immediately
                            gitRepo.fetchRepo(
                                repoId = repo.repoId,
                                repoDir = repoDir,
                                remoteUrl = repo.remoteUrl,
                                authKeyId = repo.authKeyId,
                                isActive = { true },
                                onProgress = {},
                            )
                            loadPullRequests()
                            refreshStatusAndBranches()
                        }
                        is GitResult.Failure -> {
                            mergeError = res.error.message
                        }
                    }
                    isMergingPr = false
                }
            },
            onInspectCommit = onOpenCommitDiff,
            onOpenInListView = {
                track.fullBranchRef?.let { ref ->
                    historyBranchRef = ref
                    if (ref == baseBranchRef) uniqueOnly = false
                }
                historyViewMode = 1
            },
            onCheckoutBranch = {
                val ref = track.fullBranchRef ?: return@BranchTimelineDetailSheet
                val branchName = track.shortBranchName.substringAfter(' ')
                scope.launch {
                    when (
                        val res = gitRepo.checkoutBranch(
                            repo.repoId,
                            repoDir,
                            if (track.isRemoteOnly) ref.removePrefix("refs/remotes/") else branchName,
                            isRemote = track.isRemoteOnly,
                        )
                    ) {
                        is GitResult.Success -> {
                            val (localBranch, newHead) = res.data
                            onUpdateRepoMeta(repo.copy(currentBranch = localBranch, headCommitSha = newHead))
                            refreshStatusAndBranches()
                            onNotify("Switched to $localBranch")
                        }
                        is GitResult.Failure -> onNotify(res.error.message)
                    }
                }
            },
            onDismiss = { selectedTrack = null },
        )
    }

    if (showCreateBranchDialog) {
        var newName by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showCreateBranchDialog = false },
            title = { Text("Create new branch") },
            text = {
                OutlinedTextField(
                    value = newName,
                    onValueChange = { newName = it },
                    label = { Text("Branch name") },
                    placeholder = { Text("feature/my-change") },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                Button(onClick = {
                    scope.launch {
                        when (val res = gitRepo.createAndCheckoutBranch(repo.repoId, repoDir, newName)) {
                            is GitResult.Success -> {
                                onUpdateRepoMeta(repo.copy(currentBranch = newName.trim(), headCommitSha = res.data))
                                showCreateBranchDialog = false
                                onNotify("Created & switched to ${newName.trim()}")
                            }
                            is GitResult.Failure -> onNotify(res.error.message)
                        }
                    }
                }) { Text("Create") }
            },
            dismissButton = {
                TextButton(onClick = { showCreateBranchDialog = false }) { Text("Cancel") }
            },
        )
    }

    if (showConflictSheet) {
        ConflictResolverSheet(
            conflictedPaths = status.conflicted,
            branchName = repo.currentBranch,
            isBusy = workingTreeActionBusy,
            onResolveFile = { path, resolution ->
                scope.launch {
                    workingTreeActionBusy = true
                    when (val res = gitRepo.resolveConflictFile(repo.repoId, repoDir, path, resolution)) {
                        is GitResult.Success -> {
                            refreshStatusAndBranches()
                            onNotify(
                                if (resolution == ConflictResolution.OURS) "Kept local version of ${path.substringAfterLast('/')}"
                                else "Took incoming version of ${path.substringAfterLast('/')}",
                            )
                        }
                        is GitResult.Failure -> onNotify(res.error.message)
                    }
                    workingTreeActionBusy = false
                }
            },
            onEditFile = { path ->
                showConflictSheet = false
                onOpenFileEditor(path)
            },
            onCompleteMerge = { msg ->
                scope.launch {
                    workingTreeActionBusy = true
                    val effName = repo.gitAuthorName?.takeIf { it.isNotBlank() } ?: authorName
                    val effEmail = repo.gitAuthorEmail?.takeIf { it.isNotBlank() } ?: authorEmail
                    when (val res = gitRepo.completeMergeCommit(repo.repoId, repoDir, msg, effName, effEmail)) {
                        is GitResult.Success -> {
                            showConflictSheet = false
                            onUpdateRepoMeta(repo.copy(headCommitSha = res.data))
                            refreshStatusAndBranches()
                            loadCommits(reset = true)
                            onNotify("Merge completed (${res.data.take(7)})")
                        }
                        is GitResult.Failure -> onNotify(res.error.message)
                    }
                    workingTreeActionBusy = false
                }
            },
            onAbortMerge = {
                scope.launch {
                    workingTreeActionBusy = true
                    when (val res = gitRepo.abortMerge(repo.repoId, repoDir)) {
                        is GitResult.Success -> {
                            showConflictSheet = false
                            refreshStatusAndBranches()
                            loadCommits(reset = true)
                            onNotify("Merge aborted")
                        }
                        is GitResult.Failure -> onNotify(res.error.message)
                    }
                    workingTreeActionBusy = false
                }
            },
            onDismiss = { showConflictSheet = false },
        )
    }

    if (showStashSheet) {
        StashSheet(
            stashes = stashes,
            hasChangesToStash = !status.isClean,
            isBusy = workingTreeActionBusy,
            onCreateStash = { msg, includeUntracked ->
                scope.launch {
                    workingTreeActionBusy = true
                    when (val res = gitRepo.createStash(repo.repoId, repoDir, msg, includeUntracked)) {
                        is GitResult.Success -> {
                            refreshStatusAndBranches()
                            loadFiles(currentFolderRel)
                            onNotify("Saved changes to stash")
                        }
                        is GitResult.Failure -> onNotify(res.error.message)
                    }
                    workingTreeActionBusy = false
                }
            },
            onApplyStash = { index, dropAfter ->
                scope.launch {
                    workingTreeActionBusy = true
                    when (val res = gitRepo.applyStash(repo.repoId, repoDir, index, dropAfter)) {
                        is GitResult.Success -> {
                            refreshStatusAndBranches()
                            loadFiles(currentFolderRel)
                            onNotify(if (dropAfter) "Popped stash@{$index}" else "Applied stash@{$index}")
                        }
                        is GitResult.Failure -> onNotify(res.error.message)
                    }
                    workingTreeActionBusy = false
                }
            },
            onDropStash = { index ->
                scope.launch {
                    workingTreeActionBusy = true
                    when (val res = gitRepo.dropStash(repo.repoId, repoDir, index)) {
                        is GitResult.Success -> {
                            stashes = gitRepo.listStashes(repoDir)
                            onNotify("Dropped stash@{$index}")
                        }
                        is GitResult.Failure -> onNotify(res.error.message)
                    }
                    workingTreeActionBusy = false
                }
            },
            onDismiss = { showStashSheet = false },
        )
    }

    confirmDiscardFilePath?.let { path ->
        AlertDialog(
            onDismissRequest = { confirmDiscardFilePath = null },
            title = { Text("Discard changes?") },
            text = {
                Text(
                    if (path in status.untracked) "Delete untracked file \"$path\" permanently?"
                    else "Restore \"$path\" back to the last commit? Unsaved edits will be lost.",
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        confirmDiscardFilePath = null
                        scope.launch {
                            when (val res = gitRepo.discardFile(repo.repoId, repoDir, path)) {
                                is GitResult.Success -> {
                                    refreshStatusAndBranches()
                                    loadFiles(currentFolderRel)
                                    onNotify("Discarded ${path.substringAfterLast('/')}")
                                }
                                is GitResult.Failure -> onNotify(res.error.message)
                            }
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                ) {
                    Text("Discard")
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmDiscardFilePath = null }) { Text("Cancel") }
            },
        )
    }

    if (confirmDiscardAll) {
        AlertDialog(
            onDismissRequest = { confirmDiscardAll = false },
            title = { Text("Discard all changes?") },
            text = { Text("This resets all tracked files to HEAD and removes untracked files. This cannot be undone.") },
            confirmButton = {
                Button(
                    onClick = {
                        confirmDiscardAll = false
                        scope.launch {
                            when (val res = gitRepo.discardAllChanges(repo.repoId, repoDir)) {
                                is GitResult.Success -> {
                                    refreshStatusAndBranches()
                                    loadFiles(currentFolderRel)
                                    onNotify("Working tree restored to HEAD")
                                }
                                is GitResult.Failure -> onNotify(res.error.message)
                            }
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                ) {
                    Text("Discard all")
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmDiscardAll = false }) { Text("Cancel") }
            },
        )
    }

    confirmDeleteBranchItem?.let { item ->
        val b = item.branch
        val normalizedShort = b.shortName
            .removePrefix("refs/remotes/origin/")
            .removePrefix("refs/heads/")
            .removePrefix("origin/")
        val matchingLinks = repoMirrorLinks.values.filter { link ->
            link.branchFullName == b.fullName ||
                link.branchShortName
                    .removePrefix("refs/remotes/origin/")
                    .removePrefix("refs/heads/")
                    .removePrefix("origin/")
                    .equals(normalizedShort, ignoreCase = true)
        }
        val willRemoveLocalFolder = matchingLinks.isNotEmpty() || workspaceRoot != null

        AlertDialog(
            onDismissRequest = { confirmDeleteBranchItem = null },
            title = { Text(if (b.isRemote) "Delete remote branch?" else "Delete local branch?") },
            text = {
                Text(
                    buildString {
                        if (b.isRemote) {
                            append("This deletes \"${b.shortName}\" on origin. Other collaborators will no longer see it.")
                        } else {
                            append("This deletes local branch \"${b.shortName}\" from this device. Unmerged local commits may be lost.")
                        }
                        if (willRemoveLocalFolder) {
                            append("\n\nIts local branch folder in your working directory will also be deleted.")
                        }
                    },
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        confirmDeleteBranchItem = null
                        scope.launch {
                            val res = if (b.isRemote) {
                                gitRepo.deleteRemoteBranch(repo.repoId, repoDir, repo.remoteUrl, b.shortName, repo.authKeyId)
                            } else {
                                gitRepo.deleteLocalBranch(repo.repoId, repoDir, b.shortName, force = true)
                            }
                            when (res) {
                                is GitResult.Success -> {
                                    var deletedLocalFolder = false
                                    var folderError: String? = null
                                    val handledTargets = mutableSetOf<String>()

                                    // 1) Delete any explicitly linked branch mirror folder(s)
                                    for (link in matchingLinks) {
                                        val parentUri = Uri.parse(link.parentTreeUri)
                                        val wsSubfolder = if (workspaceRoot?.treeUri == link.parentTreeUri) {
                                            workspaceRoot?.rootFolderName
                                        } else {
                                            null
                                        }
                                        val targetRepoFolder = link.repoFolderName.ifBlank { repo.displayName }
                                        val key = "${link.parentTreeUri}|$wsSubfolder|$targetRepoFolder|${link.subfolderName}".lowercase()
                                        if (handledTargets.add(key)) {
                                            when (
                                                val delRes = safSyncEngine.deleteBranchFolderFromSaf(
                                                    parentTreeUri = parentUri,
                                                    branchShortName = b.shortName,
                                                    repoFolderName = targetRepoFolder,
                                                    workspaceSubfolderName = wsSubfolder,
                                                    explicitSubfolderName = link.subfolderName.takeIf { it.isNotBlank() },
                                                )
                                            ) {
                                                is GitResult.Success -> if (delRes.data) deletedLocalFolder = true
                                                is GitResult.Failure -> folderError = delRes.error.message
                                            }
                                        }
                                        branchMirrorStore.remove(repo.repoId, link.branchFullName)
                                    }

                                    // 2) Fallback: also check the shared working directory even if no link metadata existed
                                    val ws = workspaceRoot
                                    if (ws != null) {
                                        val fallbackKey = "${ws.treeUri}|${ws.rootFolderName}|${repo.displayName}|$normalizedShort".lowercase()
                                        if (handledTargets.add(fallbackKey)) {
                                            when (
                                                val delRes = safSyncEngine.deleteBranchFolderFromSaf(
                                                    parentTreeUri = Uri.parse(ws.treeUri),
                                                    branchShortName = b.shortName,
                                                    repoFolderName = repo.displayName,
                                                    workspaceSubfolderName = ws.rootFolderName,
                                                )
                                            ) {
                                                is GitResult.Success -> if (delRes.data) deletedLocalFolder = true
                                                is GitResult.Failure -> if (folderError == null) folderError = delRes.error.message
                                            }
                                        }
                                    }

                                    // Ensure the deleted ref itself has no stale mirror record
                                    branchMirrorStore.remove(repo.repoId, b.fullName)
                                    refreshStatusAndBranches()
                                    if (historyBranchRef == b.fullName) {
                                        historyBranchRef = "refs/heads/${repo.currentBranch}"
                                    }

                                    val msg = when {
                                        deletedLocalFolder -> "Deleted ${b.shortName} and its local folder"
                                        folderError != null -> "Deleted ${b.shortName} ($folderError)"
                                        else -> "Deleted ${b.shortName}"
                                    }
                                    onNotify(msg)
                                }
                                is GitResult.Failure -> onNotify(res.error.message)
                            }
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                ) {
                    Text("Delete")
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmDeleteBranchItem = null }) { Text("Cancel") }
            },
        )
    }
}

@Composable
private fun IncomingUpdatesCard(
    info: IncomingUpdatesInfo,
    isPulling: Boolean,
    onPull: () -> Unit,
    onInspectCommit: (CommitItem) -> Unit,
    modifier: Modifier = Modifier,
) {
    val extra = PocketGitThemeTokens.extraColors
    var showFiles by remember { mutableStateOf(false) }

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = extra.diffHunkBg.copy(alpha = 0.72f),
        modifier = modifier
            .fillMaxWidth()
            .border(1.dp, extra.diffHunkAccent.copy(alpha = 0.35f), RoundedCornerShape(18.dp))
            .testTag("detail_incoming_updates_card"),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(Icons.Rounded.ArrowDownward, null, tint = extra.diffHunkAccent, modifier = Modifier.size(18.dp))
                    Column {
                        Text(
                            text = "Updates on ${info.remoteBranchName.ifBlank { "remote" }}",
                            style = MaterialTheme.typography.titleSmall,
                            color = extra.diffHunkAccent,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = buildString {
                                append("${info.commits.size} ${if (info.commits.size == 1) "commit" else "commits"}")
                                if (info.changedFiles.isNotEmpty()) {
                                    append(" · ${info.changedFiles.size} ${if (info.changedFiles.size == 1) "file" else "files"} changed")
                                }
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                Button(
                    onClick = onPull,
                    enabled = !isPulling,
                    shape = RoundedCornerShape(12.dp),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                    modifier = Modifier.height(48.dp),
                ) {
                    if (isPulling) CircularWavyBadge(size = 16.dp, color = MaterialTheme.colorScheme.onPrimary)
                    else {
                        Icon(Icons.Rounded.Sync, null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Pull")
                    }
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                info.commits.forEach { commit ->
                    val description = commit.fullMessage
                        .removePrefix(commit.shortMessage)
                        .trim()
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLowest.copy(alpha = 0.85f),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .clickable { onInspectCommit(commit) },
                    ) {
                        Column(
                            modifier = Modifier.padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(3.dp),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                ShaBadge(sha = commit.shortSha)
                                Text(
                                    text = commit.shortMessage,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.weight(1f),
                                )
                            }
                            if (description.isNotBlank()) {
                                Text(
                                    text = description,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 4,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = "${commit.authorName} · ${TimeFormatter.relative(commit.commitTimeEpochMs)}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f),
                                )
                                Text(
                                    text = "View diff →",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary,
                                    fontWeight = FontWeight.SemiBold,
                                )
                            }
                        }
                    }
                }
            }

            if (info.changedFiles.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { showFiles = !showFiles }
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = "Changed files (${info.changedFiles.size})",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Icon(
                            imageVector = if (showFiles) Icons.Rounded.KeyboardArrowUp else Icons.Rounded.KeyboardArrowDown,
                            contentDescription = if (showFiles) "Hide changed files" else "Show changed files",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                    if (showFiles) {
                        info.changedFiles.take(15).forEach { path ->
                            Text(
                                text = "• $path",
                                fontFamily = JetBrainsMonoFontFamily,
                                fontSize = 11.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        if (info.changedFiles.size > 15) {
                            Text(
                                text = "+${info.changedFiles.size - 15} more files",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CommitGraphRowItem(
    row: GraphNodeRow,
    laneColors: List<Color>,
    isBookmarked: Boolean,
    onClick: () -> Unit,
    onToggleBookmark: () -> Unit,
) {
    val graphLaneWidthDp = 16.dp
    val graphColumns = row.maxLanes.coerceIn(1, 6)
    val canvasWidth = graphLaneWidthDp * graphColumns + 8.dp
    val nodeColor = laneColors[row.colorIndex % laneColors.size]

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(74.dp)
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .testTag("commit_row_${row.commit.shortSha}"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Topological commit graph swimlane Canvas
        Canvas(
            modifier = Modifier
                .width(canvasWidth)
                .fillMaxHeight(),
        ) {
            val laneW = graphLaneWidthDp.toPx()
            val midY = size.height / 2f
            val strokeW = 2.6.dp.toPx()
            val nodeX = row.lane * laneW + laneW / 2f + 4.dp.toPx()

            fun xFor(lane: Int): Float = lane * laneW + laneW / 2f + 4.dp.toPx()

            // Straight continuing lanes
            for ((lane, colorIdx) in row.passingTopLanes) {
                val lx = xFor(lane)
                drawLine(
                    color = laneColors[colorIdx % laneColors.size],
                    start = Offset(lx, 0f),
                    end = Offset(lx, size.height),
                    strokeWidth = strokeW,
                    cap = StrokeCap.Round,
                )
            }

            // Incoming edges from above curving into this commit node
            for (edge in row.incomingEdges) {
                val fx = xFor(edge.fromLane)
                val tx = xFor(edge.toLane)
                val c = laneColors[edge.colorIndex % laneColors.size]
                if (edge.fromLane == edge.toLane) {
                    drawLine(c, Offset(fx, 0f), Offset(tx, midY), strokeWidth = strokeW, cap = StrokeCap.Round)
                } else {
                    val p = Path().apply {
                        moveTo(fx, 0f)
                        cubicTo(fx, midY * 0.5f, tx, midY * 0.5f, tx, midY)
                    }
                    drawPath(p, c, style = Stroke(width = strokeW, cap = StrokeCap.Round))
                }
            }

            // Outgoing edges leaving downward toward parent commits
            for (edge in row.outgoingEdges) {
                val fx = xFor(edge.fromLane)
                val tx = xFor(edge.toLane)
                val c = laneColors[edge.colorIndex % laneColors.size]
                if (edge.fromLane == edge.toLane) {
                    drawLine(c, Offset(fx, midY), Offset(tx, size.height), strokeWidth = strokeW, cap = StrokeCap.Round)
                } else {
                    val p = Path().apply {
                        moveTo(fx, midY)
                        cubicTo(fx, midY + (size.height - midY) * 0.5f, tx, midY + (size.height - midY) * 0.5f, tx, size.height)
                    }
                    drawPath(p, c, style = Stroke(width = strokeW, cap = StrokeCap.Round))
                }
            }

            // Commit node dot (ring for merge commits, solid filled otherwise)
            val r = if (row.isMerge) 5.5.dp.toPx() else 4.8.dp.toPx()
            if (row.isMerge) {
                drawCircle(color = nodeColor, radius = r + 1.5.dp.toPx(), center = Offset(nodeX, midY), style = Stroke(width = 2.dp.toPx()))
                drawCircle(color = Color.White, radius = r - 1.dp.toPx(), center = Offset(nodeX, midY))
            } else {
                drawCircle(color = nodeColor, radius = r, center = Offset(nodeX, midY))
            }
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .padding(start = 6.dp, end = 4.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Text(
                text = row.commit.shortMessage,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (row.commit.refs.isNotEmpty()) {
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    row.commit.refs.take(4).forEach { badge ->
                        val c = when {
                            badge.isHead -> nodeColor
                            badge.isTag -> Color(0xFFD97706)
                            badge.isRemote -> MaterialTheme.colorScheme.tertiary
                            else -> MaterialTheme.colorScheme.secondary
                        }
                        BranchPill(label = badge.name, accentColor = c, isHead = badge.isHead)
                    }
                }
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                ShaBadge(sha = row.commit.shortSha)
                Text(
                    text = "${row.commit.authorName} · ${TimeFormatter.relative(row.commit.commitTimeEpochMs)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        IconButton(onClick = onToggleBookmark) {
            Icon(
                imageVector = if (isBookmarked) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder,
                contentDescription = if (isBookmarked) "Remove bookmark" else "Bookmark commit",
                tint = if (isBookmarked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

@Composable
private fun ChangesTabContent(
    repo: RepositoryEntity,
    status: WorkingTreeStatus,
    stashCount: Int,
    mergeInProgress: Boolean,
    commitMessage: String,
    onCommitMessageChange: (String) -> Unit,
    onScanSafConflicts: () -> Unit,
    onOpenStash: () -> Unit,
    onApplyPatch: () -> Unit,
    onOpenConflictResolver: () -> Unit,
    onDiscardAll: () -> Unit,
    onDiscardFile: (String) -> Unit,
    onStageAll: () -> Unit,
    onToggleStage: (String, Boolean) -> Unit,
    onOpenDiff: (String, Boolean) -> Unit,
    onOpenEditor: (String) -> Unit,
    onCommit: (andPush: Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier.fillMaxWidth()) {
        LazyColumn(
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (mergeInProgress) {
                item {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.errorContainer,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Icon(
                                Icons.Rounded.Warning,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier.size(22.dp),
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = if (status.conflicted.isNotEmpty()) {
                                        "${status.conflicted.size} merge conflict(s)"
                                    } else {
                                        "Merge ready to complete"
                                    },
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                )
                                Text(
                                    text = if (status.conflicted.isNotEmpty()) {
                                        "Resolve each file or abort the merge."
                                    } else {
                                        "All conflicts are resolved — finish committing."
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onErrorContainer.copy(alpha = 0.85f),
                                )
                            }
                            Button(
                                onClick = onOpenConflictResolver,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = MaterialTheme.colorScheme.error,
                                    contentColor = MaterialTheme.colorScheme.onError,
                                ),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                modifier = Modifier
                                    .height(48.dp)
                                    .testTag("open_conflict_resolver_button"),
                            ) {
                                Text("Resolve", fontSize = 12.sp)
                            }
                        }
                    }
                }
            }

            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedButton(
                        onClick = onOpenStash,
                        shape = RoundedCornerShape(14.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("open_stash_sheet_button"),
                    ) {
                        Icon(Icons.Rounded.Archive, null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = if (stashCount > 0) "Stash ($stashCount)" else "Stash",
                            fontSize = 12.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    OutlinedButton(
                        onClick = onApplyPatch,
                        shape = RoundedCornerShape(14.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("detail_apply_patch_button"),
                    ) {
                        Icon(Icons.Rounded.UploadFile, null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = if (status.isClean) "Apply patch" else "Patch",
                            fontSize = 12.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (!status.isClean) {
                        OutlinedButton(
                            onClick = onDiscardAll,
                            shape = RoundedCornerShape(14.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("discard_all_button"),
                        ) {
                            Icon(Icons.Rounded.RestoreFromTrash, null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Discard", fontSize = 12.sp, maxLines = 1)
                        }
                    }
                }
            }

            if (status.isClean) {
                item {
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
                    ) {
                        Column(
                            modifier = Modifier.padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Icon(Icons.Rounded.CheckCircle, null, tint = PocketGitThemeTokens.extraColors.successAccent, modifier = Modifier.size(32.dp))
                            Text("Working tree is clean", style = MaterialTheme.typography.titleMedium)
                            Text(
                                "Edit files in the Files tab or sync edits from your linked mirror folder.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            } else {
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text("${status.totalCount} changed file(s)", style = MaterialTheme.typography.titleSmall)
                        TextButton(onClick = onStageAll, modifier = Modifier.testTag("stage_all_button")) {
                            Text("Stage all")
                        }
                    }
                }

                if (status.conflicted.isNotEmpty()) {
                    item { Text("Conflicts", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.error) }
                    items(status.conflicted, key = { "cf_$it" }) { path ->
                        ChangeFileRow(path, "!", false, { onOpenConflictResolver() }, { onOpenConflictResolver() }, { onOpenEditor(path) }, null)
                    }
                }
                if (status.staged.isNotEmpty()) {
                    item { Text("Staged", style = MaterialTheme.typography.labelLarge, color = PocketGitThemeTokens.extraColors.successAccent) }
                    items(status.staged, key = { "st_$it" }) { path ->
                        ChangeFileRow(path, "S", true, { onToggleStage(path, true) }, { onOpenDiff(path, true) }, { onOpenEditor(path) }, { onDiscardFile(path) })
                    }
                }
                if (status.modified.isNotEmpty()) {
                    item { Text("Modified", style = MaterialTheme.typography.labelLarge, color = PocketGitThemeTokens.extraColors.diffHunkAccent) }
                    items(status.modified, key = { "mod_$it" }) { path ->
                        ChangeFileRow(path, "M", false, { onToggleStage(path, false) }, { onOpenDiff(path, false) }, { onOpenEditor(path) }, { onDiscardFile(path) })
                    }
                }
                if (status.untracked.isNotEmpty()) {
                    item { Text("Untracked", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.tertiary) }
                    items(status.untracked, key = { "ut_$it" }) { path ->
                        ChangeFileRow(path, "U", false, { onToggleStage(path, false) }, { onOpenEditor(path) }, { onOpenEditor(path) }, { onDiscardFile(path) })
                    }
                }
                if (status.deleted.isNotEmpty()) {
                    item { Text("Deleted", style = MaterialTheme.typography.labelLarge, color = PocketGitThemeTokens.extraColors.diffRemovedAccent) }
                    items(status.deleted, key = { "del_$it" }) { path ->
                        ChangeFileRow(path, "D", false, { onToggleStage(path, false) }, { onOpenDiff(path, false) }, {}, { onDiscardFile(path) })
                    }
                }
            }
        }

        // Bottom commit dock
        Surface(
            color = MaterialTheme.colorScheme.surfaceContainer,
            tonalElevation = 4.dp,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedTextField(
                    value = commitMessage,
                    onValueChange = onCommitMessageChange,
                    placeholder = { Text("Commit message…") },
                    singleLine = false,
                    maxLines = 3,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth().testTag("commit_message_input"),
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedButton(
                        onClick = { onCommit(false) },
                        enabled = status.staged.isNotEmpty() && commitMessage.isNotBlank() && status.conflicted.isEmpty(),
                        modifier = Modifier.weight(1f).height(48.dp).testTag("commit_only_button"),
                        shape = RoundedCornerShape(14.dp),
                    ) {
                        Text("Commit")
                    }
                    Button(
                        onClick = { onCommit(true) },
                        enabled = status.staged.isNotEmpty() && commitMessage.isNotBlank() && status.conflicted.isEmpty(),
                        modifier = Modifier.weight(1.2f).height(48.dp).testTag("commit_and_push_button"),
                        shape = RoundedCornerShape(14.dp),
                    ) {
                        Text("Commit & Push")
                    }
                }
            }
        }
    }
}

@Composable
private fun ChangeFileRow(
    path: String,
    badge: String,
    staged: Boolean,
    onToggleStage: () -> Unit,
    onClickDiff: () -> Unit,
    onClickEdit: () -> Unit,
    onDiscard: (() -> Unit)?,
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClickDiff),
    ) {
        Row(
            modifier = Modifier.padding(start = 4.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Checkbox(checked = staged, onCheckedChange = { onToggleStage() })
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = path.substringAfterLast('/'),
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (path.contains('/')) {
                    Text(
                        text = path.substringBeforeLast('/'),
                        fontFamily = JetBrainsMonoFontFamily,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Text(
                text = badge,
                fontFamily = JetBrainsMonoFontFamily,
                fontWeight = FontWeight.Bold,
                fontSize = 11.sp,
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                    .padding(horizontal = 6.dp, vertical = 2.dp),
            )
            if (badge != "D") {
                TextButton(onClick = onClickEdit, modifier = Modifier.height(48.dp)) { Text("Edit") }
            }
            if (onDiscard != null) {
                IconButton(
                    onClick = onDiscard,
                    modifier = Modifier.testTag("discard_file_$path"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.DeleteOutline,
                        contentDescription = "Discard $path",
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun FilesTabContent(
    currentFolderRel: String,
    entries: List<RepoFileEntry>,
    searchQuery: String,
    searchResults: List<RepoFileEntry>,
    onSearchQueryChange: (String) -> Unit,
    onNavigateFolder: (String) -> Unit,
    onOpenFile: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val isSearching = searchQuery.isNotBlank()
    val shownEntries = if (isSearching) searchResults else entries

    Column(modifier = modifier.fillMaxWidth()) {
        OutlinedTextField(
            value = searchQuery,
            onValueChange = onSearchQueryChange,
            placeholder = { Text("Search all files & folders…", fontSize = 13.sp) },
            leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null, modifier = Modifier.size(18.dp)) },
            trailingIcon = if (searchQuery.isNotEmpty()) {
                {
                    IconButton(onClick = { onSearchQueryChange("") }) {
                        Icon(Icons.Rounded.Close, contentDescription = "Clear search", modifier = Modifier.size(18.dp))
                    }
                }
            } else null,
            singleLine = true,
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 6.dp)
                .testTag("files_search_input"),
        )

        if (!isSearching) {
            // Breadcrumbs
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = "root",
                    fontFamily = JetBrainsMonoFontFamily,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .clickable { onNavigateFolder("") }
                        .padding(horizontal = 6.dp, vertical = 4.dp),
                )
                if (currentFolderRel.isNotEmpty()) {
                    val parts = currentFolderRel.split('/')
                    parts.forEachIndexed { idx, seg ->
                        Text("/", color = MaterialTheme.colorScheme.onSurfaceVariant)
                        val target = parts.take(idx + 1).joinToString("/")
                        Text(
                            text = seg,
                            fontFamily = JetBrainsMonoFontFamily,
                            style = MaterialTheme.typography.labelMedium,
                            color = if (idx == parts.lastIndex) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.primary,
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .clickable { onNavigateFolder(target) }
                                .padding(horizontal = 6.dp, vertical = 4.dp),
                        )
                    }
                }
            }
        }

        LazyColumn(
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (!isSearching && currentFolderRel.isNotEmpty()) {
                item {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(MaterialTheme.colorScheme.surfaceContainerLow)
                            .clickable {
                                val parent = currentFolderRel.substringBeforeLast('/', "")
                                onNavigateFolder(parent)
                            }
                            .padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(Icons.Rounded.Folder, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                        Text("..", fontFamily = JetBrainsMonoFontFamily, style = MaterialTheme.typography.titleSmall)
                    }
                }
            }
            if (isSearching && shownEntries.isEmpty()) {
                item {
                    Text(
                        text = "No files matching \"$searchQuery\"",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(20.dp),
                    )
                }
            }
            items(shownEntries, key = { it.relativePath }) { entry ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainerLow)
                        .clickable {
                            if (entry.isDirectory) onNavigateFolder(entry.relativePath)
                            else onOpenFile(entry.relativePath)
                        }
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(
                        imageVector = if (entry.isDirectory) Icons.Rounded.Folder else Icons.AutoMirrored.Rounded.InsertDriveFile,
                        contentDescription = null,
                        tint = if (entry.isDirectory) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp),
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = entry.name,
                            fontFamily = JetBrainsMonoFontFamily,
                            style = MaterialTheme.typography.bodyMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (isSearching && entry.relativePath.contains('/')) {
                            Text(
                                text = entry.relativePath.substringBeforeLast('/'),
                                fontFamily = JetBrainsMonoFontFamily,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    if (!entry.isDirectory) {
                        Text(
                            text = TimeFormatter.formatBytes(entry.sizeBytes),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}
