package com.example.ui.repos

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.CallSplit
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.FolderOff
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.example.R
import com.example.core.common.TimeFormatter
import com.example.core.database.RepositoryEntity
import com.example.data.sync.BranchMirrorLink
import com.example.data.sync.WorkspaceRoot
import com.example.domain.model.BranchOverviewItem
import com.example.domain.model.CommitItem
import com.example.domain.model.GitProgress
import com.example.domain.model.IncomingUpdatesInfo
import com.example.domain.model.RepoJobState
import com.example.ui.components.BranchPill
import com.example.ui.components.CircularWavyBadge
import com.example.ui.components.ShaBadge
import com.example.ui.components.WavySyncProgressBar
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.PocketGitThemeTokens

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RepositoriesScreen(
    repos: List<RepositoryEntity>,
    activeJobs: Map<String, RepoJobState>,
    incomingUpdates: Map<String, IncomingUpdatesInfo>,
    latestCommits: Map<String, CommitItem>,
    branchCounts: Map<String, Int>,
    branchOverviews: Map<String, List<BranchOverviewItem>>,
    mirrorLinks: List<BranchMirrorLink>,
    workspaceRoot: WorkspaceRoot?,
    syncingBranchKey: String?,
    syncingBranchProgress: GitProgress?,
    onSyncBranchMirror: (RepositoryEntity, BranchMirrorLink) -> Unit,
    onUnlinkBranchMirror: (BranchMirrorLink) -> Unit,
    onPickWorkspaceFolder: () -> Unit,
    onRepoClick: (RepositoryEntity) -> Unit,
    onOpenBranch: (RepositoryEntity, String) -> Unit,
    onOpenBranchesTab: (RepositoryEntity) -> Unit,
    onPull: (RepositoryEntity) -> Unit,
    onFetch: (RepositoryEntity) -> Unit,
    onOpenSafSync: (RepositoryEntity) -> Unit,
    onRelinkFolder: (RepositoryEntity) -> Unit,
    onViewLogs: (RepositoryEntity) -> Unit,
    onDeleteRepo: (RepositoryEntity) -> Unit,
    onOpenCloneSheet: () -> Unit,
    onOpenBrowser: () -> Unit,
    onFixAuth: (RepositoryEntity) -> Unit,
    modifier: Modifier = Modifier,
) {
    var searchOpen by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var fabExpanded by remember { mutableStateOf(false) }
    var pendingDelete by remember { mutableStateOf<RepositoryEntity?>(null) }

    val linksByRepo = remember(mirrorLinks) {
        mirrorLinks.groupBy { it.repoId }
    }

    val filtered = remember(repos, searchQuery, linksByRepo) {
        val q = searchQuery.trim().lowercase()
        if (q.isEmpty()) repos else repos.filter { repo ->
            repo.displayName.lowercase().contains(q) ||
                repo.remoteUrl.lowercase().contains(q) ||
                repo.currentBranch.lowercase().contains(q) ||
                linksByRepo[repo.repoId].orEmpty().any { it.branchShortName.lowercase().contains(q) }
        }
    }

    Box(modifier = modifier.fillMaxSize()) {
        Column(modifier = Modifier.fillMaxSize()) {
            TopAppBar(
                title = {
                    if (searchOpen) {
                        OutlinedTextField(
                            value = searchQuery,
                            onValueChange = { searchQuery = it },
                            placeholder = { Text("Filter repos…") },
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("repos_search_input"),
                            shape = RoundedCornerShape(14.dp),
                        )
                    } else {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(32.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(
                                        Brush.linearGradient(
                                            listOf(
                                                MaterialTheme.colorScheme.primary,
                                                MaterialTheme.colorScheme.tertiary,
                                            ),
                                        ),
                                    ),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.CallSplit,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onPrimary,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                            Text(
                                text = stringResource(R.string.app_name),
                                style = MaterialTheme.typography.headlineSmall,
                            )
                        }
                    }
                },
                actions = {
                    if (repos.isNotEmpty()) {
                        IconButton(
                            onClick = {
                                if (searchOpen) {
                                    searchQuery = ""
                                    searchOpen = false
                                } else {
                                    searchOpen = true
                                }
                            },
                            modifier = Modifier.testTag("repos_search_toggle"),
                        ) {
                            Icon(
                                imageVector = if (searchOpen) Icons.Rounded.Close else Icons.Rounded.Search,
                                contentDescription = if (searchOpen) "Close search" else "Search repositories",
                            )
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = Color.Transparent,
                ),
            )

            if (repos.isEmpty()) {
                ReposEmptyState(
                    onBrowseClick = onOpenBrowser,
                    onCloneClick = onOpenCloneSheet,
                    modifier = Modifier.weight(1f),
                )
            } else {
                val reposById = remember(repos) { repos.associateBy { it.repoId } }
                val otherBranchEntries = remember(filtered, linksByRepo, reposById) {
                    val visibleIds = filtered.map { it.repoId }.toSet()
                    linksByRepo
                        .filterKeys { it in visibleIds }
                        .flatMap { (repoId, links) ->
                            val repo = reposById[repoId] ?: return@flatMap emptyList()
                            val currentRef = "refs/heads/${repo.currentBranch}"
                            links
                                .filter { it.branchFullName != currentRef }
                                .sortedBy { it.branchShortName.lowercase() }
                                .map { repo to it }
                        }
                }
                val modifiedTotal = repos.sumOf { it.changedFilesCount }
                val behindRepos = repos.count { it.behindCount > 0 }
                val summaryText = buildString {
                    append("${repos.size} ${if (repos.size == 1) "repo" else "repos"}")
                    if (modifiedTotal > 0) append(" · $modifiedTotal modified")
                    if (behindRepos > 0) append(" · $behindRepos behind")
                    if (otherBranchEntries.isNotEmpty()) {
                        append(" · ${otherBranchEntries.size} extra ${if (otherBranchEntries.size == 1) "branch" else "branches"}")
                    }
                }

                LazyColumn(
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 112.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    item(key = "workspace_banner") {
                        WorkspaceDirectoryBanner(
                            workspaceRoot = workspaceRoot,
                            statusSummary = summaryText,
                            onPickWorkspaceFolder = onPickWorkspaceFolder,
                        )
                    }

                    if (filtered.isNotEmpty()) {
                        item(key = "section_repos") {
                            ReposSectionHeader(
                                title = "Repositories",
                                count = filtered.size,
                                modifier = Modifier.padding(top = 4.dp),
                            )
                        }
                    }

                    items(filtered, key = { "repo_${it.repoId}" }) { repo ->
                        val currentLink = linksByRepo[repo.repoId].orEmpty()
                            .firstOrNull { it.branchFullName == "refs/heads/${repo.currentBranch}" }
                        val overviewsForRepo = branchOverviews[repo.repoId].orEmpty()

                        RepoCard(
                            repo = repo,
                            jobState = activeJobs[repo.repoId] ?: RepoJobState.Idle,
                            incomingInfo = incomingUpdates[repo.repoId],
                            latestCommit = latestCommits[repo.repoId],
                            currentBranchLink = currentLink,
                            branchCount = branchCounts[repo.repoId] ?: 1,
                            branchOverviews = overviewsForRepo,
                            onClick = { onRepoClick(repo) },
                            onOpenBranch = { branchRef -> onOpenBranch(repo, branchRef) },
                            onOpenBranchesTab = { onOpenBranchesTab(repo) },
                            onPull = { onPull(repo) },
                            onFetch = { onFetch(repo) },
                            onRelinkFolder = { onRelinkFolder(repo) },
                            onViewLogs = { onViewLogs(repo) },
                            onDelete = { pendingDelete = repo },
                            onFixAuth = { onFixAuth(repo) },
                        )
                    }

                    if (otherBranchEntries.isNotEmpty()) {
                        item(key = "section_other_branches") {
                            ReposSectionHeader(
                                title = "Other branch folders",
                                count = otherBranchEntries.size,
                                modifier = Modifier.padding(top = 8.dp),
                            )
                        }
                        items(
                            items = otherBranchEntries,
                            key = { (repo, link) -> "branch_folder_${repo.repoId}_${link.branchFullName}" },
                        ) { (repo, link) ->
                            val key = "${repo.repoId}:${link.branchFullName}"
                            val matchingOverview = branchOverviews[repo.repoId].orEmpty()
                                .firstOrNull { it.branch.fullName == link.branchFullName }
                            BranchFolderCard(
                                repo = repo,
                                link = link,
                                branchOverview = matchingOverview,
                                isSyncing = syncingBranchKey == key,
                                anyBranchSyncing = syncingBranchKey != null,
                                progress = if (syncingBranchKey == key) syncingBranchProgress else null,
                                onSyncNow = { onSyncBranchMirror(repo, link) },
                                onOpenHistory = { onOpenBranch(repo, link.branchFullName) },
                                onUnlink = { onUnlinkBranchMirror(link) },
                            )
                        }
                    }

                    if (filtered.isEmpty()) {
                        item {
                            Text(
                                text = "No repositories match \"$searchQuery\".",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 32.dp),
                            )
                        }
                    }
                }
            }
        }

        // Expressive expandable FAB menu
        Column(
            horizontalAlignment = Alignment.End,
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = 16.dp, bottom = 16.dp),
        ) {
            AnimatedVisibility(
                visible = fabExpanded,
                enter = fadeIn() + scaleIn(initialScale = 0.85f),
                exit = fadeOut() + scaleOut(targetScale = 0.85f),
            ) {
                Column(
                    horizontalAlignment = Alignment.End,
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerHighest,
                            tonalElevation = 4.dp,
                        ) {
                            Text(
                                text = "Browse GitHub / GitLab",
                                style = MaterialTheme.typography.labelLarge,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                            )
                        }
                        SmallFloatingActionButton(
                            onClick = {
                                fabExpanded = false
                                onOpenBrowser()
                            },
                            containerColor = MaterialTheme.colorScheme.secondaryContainer,
                            modifier = Modifier.testTag("fab_browse_remote"),
                        ) {
                            Icon(Icons.Rounded.Explore, contentDescription = "Browse remote repositories")
                        }
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerHighest,
                            tonalElevation = 4.dp,
                        ) {
                            Text(
                                text = "Clone HTTPS URL",
                                style = MaterialTheme.typography.labelLarge,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                            )
                        }
                        SmallFloatingActionButton(
                            onClick = {
                                fabExpanded = false
                                onOpenCloneSheet()
                            },
                            containerColor = MaterialTheme.colorScheme.primaryContainer,
                            modifier = Modifier.testTag("fab_clone_url"),
                        ) {
                            Icon(Icons.Rounded.CloudDownload, contentDescription = "Clone HTTPS repository")
                        }
                    }
                }
            }

            if (repos.isEmpty()) {
                FloatingActionButton(
                    onClick = { fabExpanded = !fabExpanded },
                    modifier = Modifier.testTag("repos_fab_menu"),
                ) {
                    Icon(
                        imageVector = if (fabExpanded) Icons.Rounded.Close else Icons.Rounded.Add,
                        contentDescription = "Add repository",
                    )
                }
            } else {
                ExtendedFloatingActionButton(
                    onClick = { fabExpanded = !fabExpanded },
                    icon = {
                        Icon(
                            imageVector = if (fabExpanded) Icons.Rounded.Close else Icons.Rounded.Add,
                            contentDescription = null,
                        )
                    },
                    text = { Text(if (fabExpanded) "Close" else "Clone") },
                    modifier = Modifier.testTag("repos_fab_menu"),
                )
            }
        }
    }

    pendingDelete?.let { target ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text("Remove ${target.displayName}?") },
            text = {
                Text(
                    "This deletes the internal Git copy from PocketGit. Any files already mirrored to your picked external folder remain untouched.",
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        onDeleteRepo(target)
                        pendingDelete = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                    modifier = Modifier.testTag("confirm_delete_repo_button"),
                ) {
                    Text("Remove")
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDelete = null }) {
                    Text("Cancel")
                }
            },
        )
    }
}

@Composable
private fun ReposSectionHeader(
    title: String,
    count: Int,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = count.toString(),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier
                .clip(RoundedCornerShape(8.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                .padding(horizontal = 6.dp, vertical = 1.dp),
        )
    }
}

@Composable
private fun RepoCard(
    repo: RepositoryEntity,
    jobState: RepoJobState,
    incomingInfo: IncomingUpdatesInfo?,
    latestCommit: CommitItem?,
    currentBranchLink: BranchMirrorLink?,
    branchCount: Int,
    branchOverviews: List<BranchOverviewItem>,
    onClick: () -> Unit,
    onOpenBranch: (String) -> Unit,
    onOpenBranchesTab: () -> Unit,
    onPull: () -> Unit,
    onFetch: () -> Unit,
    onRelinkFolder: () -> Unit,
    onViewLogs: () -> Unit,
    onDelete: () -> Unit,
    onFixAuth: () -> Unit,
) {
    val extra = PocketGitThemeTokens.extraColors
    val isRunning = jobState is RepoJobState.Running || jobState is RepoJobState.Cancelling
    var menuExpanded by remember { mutableStateOf(false) }
    var incomingExpanded by remember { mutableStateOf(false) }
    var branchesExpanded by remember { mutableStateOf(false) }

    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        tonalElevation = 1.dp,
        modifier = Modifier
            .fillMaxWidth()
            .border(
                width = 1.dp,
                color = if (isRunning) MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
                else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
                shape = RoundedCornerShape(20.dp),
            )
            .clip(RoundedCornerShape(20.dp))
            .clickable(onClick = onClick)
            .testTag("repo_card_${repo.repoId}"),
    ) {
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 10.dp, top = 14.dp, bottom = 12.dp),
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = repo.displayName,
                            style = MaterialTheme.typography.titleLarge,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        if (repo.isShallow) {
                            Text(
                                text = "shallow",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                                    .padding(horizontal = 5.dp, vertical = 1.dp),
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(6.dp))

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        BranchPill(label = repo.currentBranch, isHead = true)
                        if (branchCount > 1) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                                    .clickable { branchesExpanded = !branchesExpanded }
                                    .padding(horizontal = 6.dp, vertical = 2.dp)
                                    .testTag("repo_branches_toggle_${repo.repoId}"),
                            ) {
                                Text(
                                    text = "$branchCount branches",
                                    fontSize = 10.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Icon(
                                    imageVector = if (branchesExpanded) Icons.Rounded.KeyboardArrowUp else Icons.Rounded.KeyboardArrowDown,
                                    contentDescription = if (branchesExpanded) "Hide branches" else "Show branches",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(13.dp),
                                )
                            }
                        }
                        if (repo.headCommitSha.isNotBlank()) {
                            ShaBadge(sha = repo.headCommitSha)
                        }
                        if (repo.behindCount > 0) {
                            Row(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(extra.diffHunkBg)
                                    .padding(horizontal = 5.dp, vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(Icons.Rounded.ArrowDownward, null, tint = extra.diffHunkAccent, modifier = Modifier.size(11.dp))
                                Text("${repo.behindCount}", fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold, color = extra.diffHunkAccent)
                            }
                        }
                        if (repo.aheadCount > 0) {
                            Row(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(extra.successBg)
                                    .padding(horizontal = 5.dp, vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(Icons.Rounded.ArrowUpward, null, tint = extra.successAccent, modifier = Modifier.size(11.dp))
                                Text("${repo.aheadCount}", fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold, color = extra.successAccent)
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(8.dp))

                    val subtitle = buildString {
                        append("Updated ${TimeFormatter.timestampWithGap(repo.lastFetchedEpochMs)}")
                        if (currentBranchLink != null) {
                            append(" · ${currentBranchLink.filesCount} files")
                        }
                        if (repo.changedFilesCount > 0) {
                            append(" · ${repo.changedFilesCount} modified")
                        }
                    }
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )

                    if (currentBranchLink != null || repo.safAccessLost) {
                        Spacer(modifier = Modifier.height(6.dp))
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (repo.safAccessLost) extra.conflictBg else MaterialTheme.colorScheme.surfaceContainer)
                                .padding(horizontal = 8.dp, vertical = 3.dp),
                        ) {
                            Icon(
                                imageVector = if (repo.safAccessLost) Icons.Rounded.FolderOff else Icons.Rounded.Folder,
                                contentDescription = null,
                                tint = if (repo.safAccessLost) extra.conflictAccent else extra.successAccent,
                                modifier = Modifier.size(13.dp),
                            )
                            Text(
                                text = if (repo.safAccessLost) "Folder access lost — tap Change above"
                                else currentBranchLink?.displayPath.orEmpty(),
                                fontFamily = if (!repo.safAccessLost) JetBrainsMonoFontFamily else null,
                                fontSize = 11.sp,
                                color = if (repo.safAccessLost) extra.conflictAccent else MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }

                    if (jobState is RepoJobState.Failed) {
                        Spacer(modifier = Modifier.height(6.dp))
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(
                                text = jobState.error.message,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            if (jobState.error.isAuthError) {
                                TextButton(onClick = onFixAuth) {
                                    Text("Fix Token")
                                }
                            } else if (jobState.error.isSafError) {
                                TextButton(onClick = onRelinkFolder) {
                                    Text("Re-link")
                                }
                            }
                        }
                    }
                }

                // Connected Split-Button style: Primary Pull + Overflow dropdown
                Box {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Surface(
                            shape = RoundedCornerShape(topStart = 20.dp, bottomStart = 20.dp, topEnd = 6.dp, bottomEnd = 6.dp),
                            color = MaterialTheme.colorScheme.primaryContainer,
                            modifier = Modifier
                                .height(48.dp)
                                .clip(RoundedCornerShape(topStart = 20.dp, bottomStart = 20.dp, topEnd = 6.dp, bottomEnd = 6.dp))
                                .clickable(enabled = !isRunning, onClick = onPull)
                                .testTag("repo_pull_button_${repo.repoId}"),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                modifier = Modifier.padding(horizontal = 12.dp),
                            ) {
                                if (isRunning) {
                                    CircularWavyBadge(size = 16.dp, color = MaterialTheme.colorScheme.onPrimaryContainer)
                                } else {
                                    Icon(
                                        imageVector = Icons.Rounded.Sync,
                                        contentDescription = "Pull",
                                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                                Text(
                                    text = if (isRunning) "Sync" else "Pull",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                )
                            }
                        }
                        Surface(
                            shape = RoundedCornerShape(topStart = 6.dp, bottomStart = 6.dp, topEnd = 20.dp, bottomEnd = 20.dp),
                            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.85f),
                            modifier = Modifier
                                .height(48.dp)
                                .width(36.dp)
                                .clip(RoundedCornerShape(topStart = 6.dp, bottomStart = 6.dp, topEnd = 20.dp, bottomEnd = 20.dp))
                                .clickable(onClick = { menuExpanded = true })
                                .testTag("repo_menu_button_${repo.repoId}"),
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Rounded.KeyboardArrowDown,
                                    contentDescription = "Repository actions",
                                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                    }

                    DropdownMenu(
                        expanded = menuExpanded,
                        onDismissRequest = { menuExpanded = false },
                    ) {
                        DropdownMenuItem(
                            text = { Text("Fetch only") },
                            leadingIcon = { Icon(Icons.Rounded.CloudDownload, null) },
                            onClick = {
                                menuExpanded = false
                                onFetch()
                            },
                        )
                        DropdownMenuItem(
                            text = { Text("Manage branches") },
                            leadingIcon = { Icon(Icons.AutoMirrored.Rounded.CallSplit, null) },
                            onClick = {
                                menuExpanded = false
                                onOpenBranchesTab()
                            },
                        )
                        DropdownMenuItem(
                            text = { Text("Activity logs") },
                            leadingIcon = { Icon(Icons.Rounded.History, null) },
                            onClick = {
                                menuExpanded = false
                                onViewLogs()
                            },
                        )
                        DropdownMenuItem(
                            text = { Text("Remove repo", color = MaterialTheme.colorScheme.error) },
                            leadingIcon = { Icon(Icons.Rounded.Delete, null, tint = MaterialTheme.colorScheme.error) },
                            onClick = {
                                menuExpanded = false
                                onDelete()
                            },
                        )
                    }
                }
            }

            if (jobState is RepoJobState.Running) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 16.dp, bottom = 10.dp),
                ) {
                    Text(
                        text = buildString {
                            append(jobState.phaseTitle)
                            if (!jobState.detail.isNullOrBlank()) append(" · ${jobState.detail}")
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    WavySyncProgressBar(fraction = jobState.fraction)
                }
            }

            AnimatedVisibility(
                visible = branchesExpanded && branchOverviews.isNotEmpty(),
                enter = expandVertically() + fadeIn(),
                exit = shrinkVertically() + fadeOut(),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 12.dp, end = 12.dp, bottom = 10.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.85f))
                        .padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = "Branches (${branchOverviews.size})",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    branchOverviews.take(6).forEach { bItem ->
                        val b = bItem.branch
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(MaterialTheme.colorScheme.surfaceContainerLowest.copy(alpha = 0.7f))
                                .clickable { onOpenBranch(b.fullName) }
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                                ) {
                                    if (b.isRemote) {
                                        Icon(
                                            imageVector = Icons.Rounded.Cloud,
                                            contentDescription = "Remote branch",
                                            tint = MaterialTheme.colorScheme.tertiary,
                                            modifier = Modifier.size(12.dp),
                                        )
                                    }
                                    Text(
                                        text = b.shortName,
                                        fontFamily = JetBrainsMonoFontFamily,
                                        fontSize = 11.5.sp,
                                        fontWeight = if (b.isCurrent) FontWeight.Bold else FontWeight.Medium,
                                        color = if (b.isCurrent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    if (b.isCurrent) {
                                        Text(
                                            text = "HEAD",
                                            fontSize = 9.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(4.dp))
                                                .background(MaterialTheme.colorScheme.primaryContainer)
                                                .padding(horizontal = 4.dp, vertical = 1.dp),
                                        )
                                    }
                                    if (bItem.uniqueCommitsVsBase > 0) {
                                        Text(
                                            text = "+${bItem.uniqueCommitsVsBase}",
                                            fontSize = 9.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(4.dp))
                                                .background(MaterialTheme.colorScheme.secondaryContainer)
                                                .padding(horizontal = 4.dp, vertical = 1.dp),
                                        )
                                    }
                                }
                                bItem.latestCommit?.let { lc ->
                                    Text(
                                        text = lc.shortMessage,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = "${lc.authorName} · ${TimeFormatter.timestampWithGap(lc.commitTimeEpochMs)}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                            if (bItem.behindCount > 0 || bItem.aheadCount > 0) {
                                Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    if (bItem.behindCount > 0) {
                                        Text("↓${bItem.behindCount}", fontSize = 10.sp, fontWeight = FontWeight.SemiBold, color = extra.diffHunkAccent)
                                    }
                                    if (bItem.aheadCount > 0) {
                                        Text("↑${bItem.aheadCount}", fontSize = 10.sp, fontWeight = FontWeight.SemiBold, color = extra.successAccent)
                                    }
                                }
                            }
                        }
                    }
                    if (branchOverviews.size > 6) {
                        Text(
                            text = "+${branchOverviews.size - 6} more — open menu → Manage branches",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            if (latestCommit != null && !branchesExpanded && (repo.behindCount == 0 || incomingInfo == null || incomingInfo.commits.isEmpty())) {
                Text(
                    text = "${latestCommit.shortMessage} · ${latestCommit.authorName}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 16.dp, bottom = 12.dp),
                )
            }

            if (repo.behindCount > 0 && incomingInfo != null && incomingInfo.commits.isNotEmpty()) {
                val fileCount = incomingInfo.changedFiles.size
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 12.dp, end = 12.dp, bottom = 12.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(extra.diffHunkBg.copy(alpha = 0.72f))
                        .border(0.8.dp, extra.diffHunkAccent.copy(alpha = 0.28f), RoundedCornerShape(14.dp))
                        .clickable { incomingExpanded = !incomingExpanded }
                        .padding(horizontal = 12.dp, vertical = 10.dp)
                        .testTag("repo_incoming_preview_${repo.repoId}"),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.weight(1f),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.ArrowDownward,
                                contentDescription = null,
                                tint = extra.diffHunkAccent,
                                modifier = Modifier.size(14.dp),
                            )
                            Text(
                                text = buildString {
                                    append("${repo.behindCount} incoming ${if (repo.behindCount == 1) "commit" else "commits"}")
                                    if (fileCount > 0) append(" · $fileCount ${if (fileCount == 1) "file" else "files"}")
                                },
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = extra.diffHunkAccent,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Icon(
                            imageVector = if (incomingExpanded) Icons.Rounded.KeyboardArrowUp else Icons.Rounded.KeyboardArrowDown,
                            contentDescription = if (incomingExpanded) "Collapse incoming changes" else "Expand incoming changes",
                            tint = extra.diffHunkAccent,
                            modifier = Modifier.size(18.dp),
                        )
                    }

                    val previewList = if (incomingExpanded) incomingInfo.commits.take(5) else incomingInfo.commits.take(1)
                    previewList.forEach { commit ->
                        val bodySnippet = commit.fullMessage
                            .removePrefix(commit.shortMessage)
                            .trim()
                            .lineSequence()
                            .firstOrNull { it.isNotBlank() }
                            .orEmpty()
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Text(
                                    text = commit.shortSha,
                                    fontFamily = JetBrainsMonoFontFamily,
                                    fontSize = 10.sp,
                                    color = extra.diffHunkAccent,
                                )
                                Text(
                                    text = commit.shortMessage,
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = FontWeight.Medium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = if (incomingExpanded) 2 else 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                            }
                            if (bodySnippet.isNotBlank()) {
                                Text(
                                    text = bodySnippet,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = if (incomingExpanded) 2 else 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            if (incomingExpanded) {
                                Text(
                                    text = "${commit.authorName} · ${TimeFormatter.relative(commit.commitTimeEpochMs)}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f),
                                )
                            }
                        }
                    }

                    AnimatedVisibility(
                        visible = incomingExpanded,
                        enter = expandVertically() + fadeIn(),
                        exit = shrinkVertically() + fadeOut(),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = if (incomingInfo.commits.size > 5) "+${incomingInfo.commits.size - 5} more commits inside" else "Tap to inspect diffs before pulling",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                text = "Details →",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = extra.diffHunkAccent,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .clickable(onClick = onClick)
                                    .padding(horizontal = 6.dp, vertical = 2.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ReposEmptyState(
    onBrowseClick: () -> Unit,
    onCloneClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val previewPainter = if (LocalInspectionMode.current) {
        painterResource(R.drawable.img_empty_repos_hero)
    } else null

    Column(
        modifier = modifier
            .fillMaxWidth()
            .widthIn(max = 520.dp)
            .padding(horizontal = 24.dp, vertical = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        AsyncImage(
            model = R.drawable.img_empty_repos_hero,
            contentDescription = "PocketGit commit graph illustration",
            placeholder = previewPainter,
            error = previewPainter,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .clip(RoundedCornerShape(24.dp))
                .border(
                    1.dp,
                    MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                    RoundedCornerShape(24.dp),
                ),
        )
        Spacer(modifier = Modifier.height(24.dp))
        Text(
            text = stringResource(R.string.empty_repos_title),
            style = MaterialTheme.typography.headlineMedium,
            textAlign = TextAlign.Center,
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = stringResource(R.string.empty_repos_subtitle),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Spacer(modifier = Modifier.height(24.dp))
        Button(
            onClick = onBrowseClick,
            modifier = Modifier
                .fillMaxWidth()
                .height(50.dp)
                .testTag("empty_browse_remote_button"),
            shape = RoundedCornerShape(16.dp),
        ) {
            Icon(Icons.Rounded.Explore, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(modifier = Modifier.width(8.dp))
            Text(stringResource(R.string.empty_repos_browse_cta))
        }
        Spacer(modifier = Modifier.height(10.dp))
        FilledTonalButton(
            onClick = onCloneClick,
            modifier = Modifier
                .fillMaxWidth()
                .height(50.dp)
                .testTag("empty_clone_url_button"),
            shape = RoundedCornerShape(16.dp),
        ) {
            Icon(Icons.Rounded.CloudDownload, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(modifier = Modifier.width(8.dp))
            Text(stringResource(R.string.empty_repos_clone_cta))
        }
    }
}
