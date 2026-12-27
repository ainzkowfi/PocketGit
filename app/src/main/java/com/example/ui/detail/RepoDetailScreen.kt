package com.example.ui.detail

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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.InsertDriveFile
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CompareArrows
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.common.TimeFormatter
import com.example.core.database.CommitBookmarkEntity
import com.example.core.database.RepositoryEntity
import com.example.data.git.JGitRepositoryImpl
import com.example.domain.git.CommitGraphLayoutEngine
import com.example.domain.git.GraphNodeRow
import com.example.domain.model.BranchInfo
import com.example.domain.model.CommitItem
import com.example.domain.model.GitResult
import com.example.domain.model.IncomingUpdatesInfo
import com.example.domain.model.RepoFileEntry
import com.example.domain.model.RepoJobState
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
    onBack: () -> Unit,
    onPull: () -> Unit,
    onPush: () -> Unit,
    onScanSafConflicts: () -> Unit,
    onOpenCommitDiff: (CommitItem) -> Unit,
    onOpenWorkingDiff: (String, Boolean) -> Unit,
    onOpenFileEditor: (String) -> Unit,
    onToggleBookmark: (CommitItem, Boolean) -> Unit,
    onUpdateRepoMeta: (RepositoryEntity) -> Unit,
    onNotify: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val scope = rememberCoroutineScope()
    val extra = PocketGitThemeTokens.extraColors
    val repoDir = remember(repo.localPath) { File(repo.localPath) }
    var selectedTab by remember { mutableIntStateOf(0) } // 0=History, 1=Changes, 2=Files

    var commits by remember { mutableStateOf<List<CommitItem>>(emptyList()) }
    var graphRows by remember { mutableStateOf<List<GraphNodeRow>>(emptyList()) }
    var loadingCommits by remember { mutableStateOf(true) }
    var hasMoreCommits by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf(WorkingTreeStatus(emptyList(), emptyList(), emptyList(), emptyList(), emptyList())) }
    var branches by remember { mutableStateOf<List<BranchInfo>>(emptyList()) }
    var branchMenuOpen by remember { mutableStateOf(false) }
    var showCreateBranchDialog by remember { mutableStateOf(false) }
    var commitMessage by remember { mutableStateOf("") }
    var currentFolderRel by remember { mutableStateOf("") }
    var fileEntries by remember { mutableStateOf<List<RepoFileEntry>>(emptyList()) }
    var incomingInfo by remember { mutableStateOf<IncomingUpdatesInfo?>(null) }

    val bookmarkedShas = remember(bookmarks) { bookmarks.map { it.commitSha }.toSet() }
    val isRunning = jobState is RepoJobState.Running || jobState is RepoJobState.Cancelling

    suspend fun refreshStatusAndBranches() {
        (gitRepo.getWorkingTreeStatus(repoDir) as? GitResult.Success)?.let {
            status = it.data
            if (it.data.totalCount != repo.changedFilesCount) {
                onUpdateRepoMeta(repo.copy(changedFilesCount = it.data.totalCount))
            }
        }
        (gitRepo.listBranches(repoDir) as? GitResult.Success)?.let { branches = it.data }
    }

    suspend fun loadCommits(reset: Boolean) {
        if (reset) loadingCommits = true
        val skip = if (reset) 0 else commits.size
        when (val res = gitRepo.getLogPage(repoDir, skip = skip, limit = 50)) {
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

    LaunchedEffect(repo.repoId, repo.headCommitSha, repo.behindCount, jobState is RepoJobState.Succeeded) {
        loadCommits(reset = true)
        refreshStatusAndBranches()
        loadFiles(currentFolderRel)
        incomingInfo = if (repo.behindCount > 0) {
            (gitRepo.getIncomingUpdates(repoDir) as? GitResult.Success)?.data
        } else {
            null
        }
    }

    LaunchedEffect(currentFolderRel) {
        loadFiles(currentFolderRel)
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
                                .clickable { branchMenuOpen = true }
                                .padding(vertical = 1.dp),
                        ) {
                            BranchPill(label = repo.currentBranch, isHead = true)
                            Icon(Icons.Rounded.KeyboardArrowDown, null, modifier = Modifier.size(16.dp))
                        }
                        DropdownMenu(expanded = branchMenuOpen, onDismissRequest = { branchMenuOpen = false }) {
                            branches.forEach { b ->
                                DropdownMenuItem(
                                    text = { Text(b.shortName, fontFamily = JetBrainsMonoFontFamily, fontSize = 13.sp) },
                                    trailingIcon = if (b.isCurrent) {
                                        { Icon(Icons.Rounded.CheckCircle, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(16.dp)) }
                                    } else null,
                                    onClick = {
                                        branchMenuOpen = false
                                        if (!b.isCurrent) {
                                            scope.launch {
                                                when (val res = gitRepo.checkoutBranch(repo.repoId, repoDir, b.shortName)) {
                                                    is GitResult.Success -> {
                                                        onUpdateRepoMeta(repo.copy(currentBranch = b.shortName, headCommitSha = res.data))
                                                        onNotify("Switched to ${b.shortName}")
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

        // Expressive segmented tab bar
        SingleChoiceSegmentedButtonRow(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
        ) {
            val changeLabel = if (status.totalCount > 0) "Changes (${status.totalCount})" else "Changes"
            listOf("History", changeLabel, "Files").forEachIndexed { idx, label ->
                SegmentedButton(
                    selected = selectedTab == idx,
                    onClick = { selectedTab = idx },
                    shape = SegmentedButtonDefaults.itemShape(idx, 3),
                    modifier = Modifier.testTag("detail_tab_$idx"),
                ) {
                    Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }

        when (selectedTab) {
            0 -> {
                if (loadingCommits) {
                    ShimmerSkeletonList(count = 7)
                } else {
                    LazyColumn(
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(start = 8.dp, end = 12.dp, bottom = 24.dp),
                    ) {
                        val incoming = incomingInfo
                        if (incoming != null && incoming.commits.isNotEmpty()) {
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
                        items(graphRows, key = { it.commit.sha }) { row ->
                            CommitGraphRowItem(
                                row = row,
                                laneColors = extra.branchLanes,
                                isBookmarked = row.commit.sha in bookmarkedShas,
                                onClick = { onOpenCommitDiff(row.commit) },
                                onToggleBookmark = { onToggleBookmark(row.commit, row.commit.sha in bookmarkedShas) },
                            )
                        }
                        if (hasMoreCommits) {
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
            1 -> {
                ChangesTabContent(
                    repo = repo,
                    status = status,
                    commitMessage = commitMessage,
                    onCommitMessageChange = { commitMessage = it },
                    onScanSafConflicts = onScanSafConflicts,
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
                    onNavigateFolder = { currentFolderRel = it },
                    onOpenFile = onOpenFileEditor,
                    modifier = Modifier.weight(1f),
                )
            }
        }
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
    commitMessage: String,
    onCommitMessageChange: (String) -> Unit,
    onScanSafConflicts: () -> Unit,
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
            if (repo.syncMode == RepositoryEntity.SYNC_MODE_MIRROR_TO_SAF && !repo.safAccessLost) {
                item {
                    FilledTonalButton(
                        onClick = onScanSafConflicts,
                        modifier = Modifier.fillMaxWidth().testTag("scan_saf_conflicts_button"),
                        shape = RoundedCornerShape(14.dp),
                    ) {
                        Icon(Icons.Rounded.CompareArrows, null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Sync & Preview Folder Conflicts")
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

                if (status.staged.isNotEmpty()) {
                    item { Text("Staged", style = MaterialTheme.typography.labelLarge, color = PocketGitThemeTokens.extraColors.successAccent) }
                    items(status.staged, key = { "st_$it" }) { path ->
                        ChangeFileRow(path, "S", true, { onToggleStage(path, true) }, { onOpenDiff(path, true) }, { onOpenEditor(path) })
                    }
                }
                if (status.modified.isNotEmpty()) {
                    item { Text("Modified", style = MaterialTheme.typography.labelLarge, color = PocketGitThemeTokens.extraColors.diffHunkAccent) }
                    items(status.modified, key = { "mod_$it" }) { path ->
                        ChangeFileRow(path, "M", false, { onToggleStage(path, false) }, { onOpenDiff(path, false) }, { onOpenEditor(path) })
                    }
                }
                if (status.untracked.isNotEmpty()) {
                    item { Text("Untracked", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.tertiary) }
                    items(status.untracked, key = { "ut_$it" }) { path ->
                        ChangeFileRow(path, "U", false, { onToggleStage(path, false) }, { onOpenEditor(path) }, { onOpenEditor(path) })
                    }
                }
                if (status.deleted.isNotEmpty()) {
                    item { Text("Deleted", style = MaterialTheme.typography.labelLarge, color = PocketGitThemeTokens.extraColors.diffRemovedAccent) }
                    items(status.deleted, key = { "del_$it" }) { path ->
                        ChangeFileRow(path, "D", false, { onToggleStage(path, false) }, { onOpenDiff(path, false) }, {})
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
                        enabled = status.staged.isNotEmpty() && commitMessage.isNotBlank(),
                        modifier = Modifier.weight(1f).height(48.dp).testTag("commit_only_button"),
                        shape = RoundedCornerShape(14.dp),
                    ) {
                        Text("Commit")
                    }
                    Button(
                        onClick = { onCommit(true) },
                        enabled = status.staged.isNotEmpty() && commitMessage.isNotBlank(),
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
            modifier = Modifier.padding(start = 4.dp, end = 8.dp, top = 4.dp, bottom = 4.dp),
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
                TextButton(onClick = onClickEdit) { Text("Edit") }
            }
        }
    }
}

@Composable
private fun FilesTabContent(
    currentFolderRel: String,
    entries: List<RepoFileEntry>,
    onNavigateFolder: (String) -> Unit,
    onOpenFile: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier.fillMaxWidth()) {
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

        LazyColumn(
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (currentFolderRel.isNotEmpty()) {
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
            items(entries, key = { it.relativePath }) { entry ->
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
                    Text(
                        text = entry.name,
                        fontFamily = JetBrainsMonoFontFamily,
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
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
