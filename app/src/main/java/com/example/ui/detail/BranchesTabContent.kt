package com.example.ui.detail

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.LinkOff
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.common.TimeFormatter
import com.example.data.sync.BranchMirrorLink
import com.example.domain.model.BranchOverviewItem
import com.example.domain.model.GitProgress
import com.example.ui.components.CircularWavyBadge
import com.example.ui.components.ShaBadge
import com.example.ui.components.ShimmerSkeletonList
import com.example.ui.components.WavySyncProgressBar
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.PocketGitThemeTokens

@Composable
fun BranchesTabContent(
    items: List<BranchOverviewItem>,
    mirrorLinks: Map<String, BranchMirrorLink>,
    loading: Boolean,
    fetchingBranches: Boolean,
    repoDisplayName: String,
    mirrorFolderName: String?,
    hasLinkedMirror: Boolean,
    exportingBranchFullName: String?,
    syncingAllMirrors: Boolean,
    exportProgress: GitProgress?,
    onFetchAllBranches: () -> Unit,
    onCreateBranch: () -> Unit,
    onViewBranchHistory: (BranchOverviewItem) -> Unit,
    onCheckoutBranch: (BranchOverviewItem) -> Unit,
    onFetchAndMirrorBranch: (BranchOverviewItem) -> Unit,
    onSyncAllMirrors: () -> Unit,
    onUnlinkBranchMirror: (BranchOverviewItem) -> Unit,
    onDeleteBranch: (BranchOverviewItem) -> Unit,
    onPickMirrorParent: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (loading && items.isEmpty()) {
        ShimmerSkeletonList(count = 4, modifier = modifier)
        return
    }

    var searchQuery by remember { mutableStateOf("") }
    val filteredItems = remember(items, searchQuery) {
        val q = searchQuery.trim().lowercase()
        if (q.isEmpty()) items
        else items.filter { item ->
            item.branch.shortName.lowercase().contains(q) ||
                item.latestCommit?.shortMessage?.lowercase()?.contains(q) == true ||
                item.latestCommit?.authorName?.lowercase()?.contains(q) == true
        }
    }
    val localCount = items.count { !it.branch.isRemote }
    val remoteCount = items.count { it.branch.isRemote }
    val anyWorkRunning = exportingBranchFullName != null || syncingAllMirrors

    LazyColumn(
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item(key = "branches_header") {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = buildString {
                            append("$localCount local")
                            if (remoteCount > 0) append(" · $remoteCount remote")
                        },
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(
                            onClick = onFetchAllBranches,
                            enabled = !fetchingBranches,
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("branches_fetch_all_button"),
                        ) {
                            if (fetchingBranches) {
                                CircularWavyBadge(size = 16.dp)
                            } else {
                                Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                            }
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(if (fetchingBranches) "Fetching…" else "Fetch all")
                        }
                        FilledTonalButton(
                            onClick = onCreateBranch,
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("branches_new_button"),
                        ) {
                            Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("New")
                        }
                    }
                }

                // Clear, single-sentence mental model rule
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Folder,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp),
                        )
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = if (hasLinkedMirror) {
                                    "${mirrorFolderName ?: "PocketGit"} / $repoDisplayName / <branch>"
                                } else {
                                    "Pick your PocketGit working directory"
                                },
                                fontFamily = if (hasLinkedMirror) JetBrainsMonoFontFamily else MaterialTheme.typography.labelMedium.fontFamily,
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = "Each branch lives in its own folder inside $repoDisplayName with all project files — switching or syncing never overwrites another branch.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        if (!hasLinkedMirror) {
                            TextButton(
                                onClick = onPickMirrorParent,
                                modifier = Modifier.height(48.dp),
                            ) {
                                Text("Set folder")
                            }
                        }
                    }
                }

                // One-tap Sync all mirrored branch folders (only when more than 1 folder exists)
                if (mirrorLinks.size > 1) {
                    FilledTonalButton(
                        onClick = onSyncAllMirrors,
                        enabled = !anyWorkRunning,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("branches_sync_all_mirrors_button"),
                    ) {
                        if (syncingAllMirrors) {
                            CircularWavyBadge(size = 16.dp)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(exportProgress?.taskTitle ?: "Syncing mirrored branches…")
                        } else {
                            Icon(Icons.Rounded.Sync, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Sync all mirrored folders (${mirrorLinks.size})")
                        }
                    }
                }

                // Fast branch search bar
                if (items.size > 1) {
                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        placeholder = { Text("Search branches or latest commit…", fontSize = 13.sp) },
                        leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null, modifier = Modifier.size(18.dp)) },
                        trailingIcon = if (searchQuery.isNotEmpty()) {
                            {
                                IconButton(onClick = { searchQuery = "" }) {
                                    Icon(Icons.Rounded.Close, contentDescription = "Clear search", modifier = Modifier.size(18.dp))
                                }
                            }
                        } else null,
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("branches_search_input"),
                    )
                }
            }
        }

        items(filteredItems, key = { it.branch.fullName }) { item ->
            val link = mirrorLinks[item.branch.fullName]
            BranchOverviewCard(
                item = item,
                mirrorLink = link,
                isWorking = exportingBranchFullName == item.branch.fullName,
                anyWorkRunning = anyWorkRunning,
                workProgress = if (exportingBranchFullName == item.branch.fullName) exportProgress else null,
                onViewHistory = { onViewBranchHistory(item) },
                onCheckout = { onCheckoutBranch(item) },
                onFetchAndMirror = { onFetchAndMirrorBranch(item) },
                onUnlinkMirror = { onUnlinkBranchMirror(item) },
                onDeleteBranch = { onDeleteBranch(item) },
            )
        }

        if (filteredItems.isEmpty()) {
            item(key = "branches_empty") {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = if (searchQuery.isNotBlank()) {
                            "No branches matching \"$searchQuery\"."
                        } else {
                            "No branches found yet. Tap Fetch all to discover remote branches."
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(20.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun BranchOverviewCard(
    item: BranchOverviewItem,
    mirrorLink: BranchMirrorLink?,
    isWorking: Boolean,
    anyWorkRunning: Boolean,
    workProgress: GitProgress?,
    onViewHistory: () -> Unit,
    onCheckout: () -> Unit,
    onFetchAndMirror: () -> Unit,
    onUnlinkMirror: () -> Unit,
    onDeleteBranch: () -> Unit,
) {
    val extra = PocketGitThemeTokens.extraColors
    val b = item.branch
    val targetSha = when {
        b.isRemote -> b.headSha
        item.aheadCount > 0 -> b.headSha
        !item.remoteHeadSha.isNullOrBlank() -> item.remoteHeadSha
        else -> b.headSha
    }
    val isUpToDate = mirrorLink != null && (
        mirrorLink.lastSyncedCommitSha == targetSha ||
            (item.behindCount == 0 && mirrorLink.lastSyncedCommitSha == b.headSha)
        )
    val needsMirrorUpdate = mirrorLink != null && !isUpToDate

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier
            .fillMaxWidth()
            .border(
                width = if (b.isCurrent) 1.2.dp else 0.8.dp,
                color = if (b.isCurrent) MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)
                else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
                shape = RoundedCornerShape(18.dp),
            )
            .testTag("branch_card_${b.shortName}"),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            // Title row + badges
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (b.isRemote) {
                    Icon(
                        imageVector = Icons.Rounded.Cloud,
                        contentDescription = "Remote branch",
                        tint = MaterialTheme.colorScheme.tertiary,
                        modifier = Modifier.size(16.dp),
                    )
                } else if (b.isCurrent) {
                    Icon(
                        imageVector = Icons.Rounded.CheckCircle,
                        contentDescription = "Current branch",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(16.dp),
                    )
                }
                Text(
                    text = b.shortName,
                    fontFamily = JetBrainsMonoFontFamily,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (b.isCurrent) {
                    StatusBadge(
                        text = "HEAD",
                        container = MaterialTheme.colorScheme.primaryContainer,
                        content = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                }
                if (item.isBaseBranch) {
                    StatusBadge(
                        text = "base",
                        container = MaterialTheme.colorScheme.surfaceContainerHighest,
                        content = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (b.isRemote) {
                    StatusBadge(
                        text = "remote",
                        container = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.7f),
                        content = MaterialTheme.colorScheme.onTertiaryContainer,
                    )
                }
            }

            // Ahead / Behind / Unique / Mirror status pills
            if (item.behindCount > 0 || item.aheadCount > 0 || item.uniqueCommitsVsBase > 0 || mirrorLink != null) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (mirrorLink != null) {
                        StatusBadge(
                            text = if (isUpToDate) "Synced" else "Update ready",
                            container = if (isUpToDate) extra.successBg else extra.diffHunkBg,
                            content = if (isUpToDate) extra.successAccent else extra.diffHunkAccent,
                        )
                    }
                    if (item.behindCount > 0) {
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(extra.diffHunkBg)
                                .padding(horizontal = 6.dp, vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(Icons.Rounded.ArrowDownward, null, tint = extra.diffHunkAccent, modifier = Modifier.size(11.dp))
                            Text(
                                text = "${item.behindCount} behind",
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = extra.diffHunkAccent,
                            )
                        }
                    }
                    if (item.aheadCount > 0) {
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(extra.successBg)
                                .padding(horizontal = 6.dp, vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(Icons.Rounded.ArrowUpward, null, tint = extra.successAccent, modifier = Modifier.size(11.dp))
                            Text(
                                text = "${item.aheadCount} ahead",
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = extra.successAccent,
                            )
                        }
                    }
                    if (item.uniqueCommitsVsBase > 0) {
                        StatusBadge(
                            text = "+${item.uniqueCommitsVsBase} unique",
                            container = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.75f),
                            content = MaterialTheme.colorScheme.onSecondaryContainer,
                        )
                    }
                }
            }

            // Isolated branch folder status row (when mirrored)
            if (mirrorLink != null) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainer)
                        .padding(start = 10.dp, end = 2.dp, top = 2.dp, bottom = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Folder,
                        contentDescription = null,
                        tint = if (isUpToDate) extra.successAccent else MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(15.dp),
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = mirrorLink.displayPath,
                            fontFamily = JetBrainsMonoFontFamily,
                            fontSize = 10.5.sp,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = "${mirrorLink.filesCount} files · ${TimeFormatter.timestampWithGap(mirrorLink.lastSyncedEpochMs)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    IconButton(
                        onClick = onUnlinkMirror,
                        enabled = !anyWorkRunning,
                        modifier = Modifier.testTag("branch_unlink_${b.shortName}"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.LinkOff,
                            contentDescription = "Unlink branch folder",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }

            // Own latest commit changelog strip
            val latest = item.latestCommit
            if (latest != null) {
                val bodySnippet = latest.fullMessage
                    .removePrefix(latest.shortMessage)
                    .trim()
                    .lineSequence()
                    .firstOrNull { it.isNotBlank() }
                    .orEmpty()
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.75f))
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        ShaBadge(sha = latest.shortSha)
                        Text(
                            text = latest.shortMessage,
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    if (bodySnippet.isNotBlank()) {
                        Text(
                            text = bodySnippet,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Text(
                        text = "${latest.authorName} · ${TimeFormatter.timestampWithGap(latest.commitTimeEpochMs)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            if (isWorking && workProgress != null) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = "${workProgress.taskTitle}${workProgress.detail?.let { " · $it" }.orEmpty()}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    WavySyncProgressBar(fraction = workProgress.fraction)
                }
            }

            // Clear primary action + History + Switch/Track
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (needsMirrorUpdate) {
                    Button(
                        onClick = onFetchAndMirror,
                        enabled = !anyWorkRunning,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("branch_export_${b.shortName}"),
                    ) {
                        if (isWorking) CircularWavyBadge(size = 14.dp, color = MaterialTheme.colorScheme.onPrimary)
                        else Icon(Icons.Rounded.Sync, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(5.dp))
                        Text(if (isWorking) "Updating…" else "Update folder", fontSize = 12.sp, maxLines = 1)
                    }
                } else {
                    FilledTonalButton(
                        onClick = onFetchAndMirror,
                        enabled = !anyWorkRunning,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("branch_export_${b.shortName}"),
                    ) {
                        if (isWorking) {
                            CircularWavyBadge(size = 14.dp)
                        } else {
                            Icon(
                                imageVector = when {
                                    mirrorLink == null -> Icons.Rounded.CreateNewFolder
                                    isUpToDate -> Icons.Rounded.CheckCircle
                                    else -> Icons.Rounded.Sync
                                },
                                contentDescription = null,
                                tint = if (isUpToDate) extra.successAccent else MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                        Spacer(modifier = Modifier.width(5.dp))
                        Text(
                            text = when {
                                isWorking -> "Checking…"
                                mirrorLink == null -> "Add folder"
                                isUpToDate -> "Up to date"
                                else -> "Update folder"
                            },
                            fontSize = 12.sp,
                            maxLines = 1,
                        )
                    }
                }

                OutlinedButton(
                    onClick = onViewHistory,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                    modifier = Modifier
                        .height(48.dp)
                        .testTag("branch_history_${b.shortName}"),
                ) {
                    Icon(Icons.Rounded.History, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("History", fontSize = 12.sp, maxLines = 1)
                }

                if (!b.isCurrent) {
                    Spacer(modifier = Modifier.weight(1f))
                    TextButton(
                        onClick = onCheckout,
                        enabled = !anyWorkRunning,
                        colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.primary),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("branch_checkout_${b.shortName}"),
                    ) {
                        Text(if (b.isRemote) "Track" else "Switch", fontSize = 12.sp, maxLines = 1)
                    }
                    IconButton(
                        onClick = onDeleteBranch,
                        enabled = !anyWorkRunning,
                        modifier = Modifier.testTag("branch_delete_${b.shortName}"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.DeleteOutline,
                            contentDescription = "Delete ${b.shortName}",
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun StatusBadge(
    text: String,
    container: androidx.compose.ui.graphics.Color,
    content: androidx.compose.ui.graphics.Color,
) {
    Text(
        text = text,
        fontSize = 10.sp,
        fontWeight = FontWeight.SemiBold,
        color = content,
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(container)
            .padding(horizontal = 6.dp, vertical = 2.dp),
    )
}
