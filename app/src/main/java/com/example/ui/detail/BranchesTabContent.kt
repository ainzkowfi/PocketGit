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
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.common.TimeFormatter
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
    loading: Boolean,
    fetchingBranches: Boolean,
    mirrorFolderName: String?,
    hasLinkedMirror: Boolean,
    exportingBranchFullName: String?,
    exportProgress: GitProgress?,
    onFetchAllBranches: () -> Unit,
    onCreateBranch: () -> Unit,
    onViewBranchHistory: (BranchOverviewItem) -> Unit,
    onCheckoutBranch: (BranchOverviewItem) -> Unit,
    onExportBranchFolder: (BranchOverviewItem) -> Unit,
    onPickMirrorParent: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (loading && items.isEmpty()) {
        ShimmerSkeletonList(count = 4, modifier = modifier)
        return
    }

    val localCount = items.count { !it.branch.isRemote }
    val remoteCount = items.count { it.branch.isRemote }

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
                            Text(if (fetchingBranches) "Fetching…" else "Fetch")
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

                // Parent export folder hint banner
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
                        Text(
                            text = if (hasLinkedMirror) {
                                "Branch exports create subfolders inside ${mirrorFolderName ?: "your mirror folder"} without switching HEAD."
                            } else {
                                "Pick a parent folder once to export any branch into its own subfolder for side-by-side testing."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(
                            onClick = onPickMirrorParent,
                            modifier = Modifier.height(48.dp),
                        ) {
                            Text(if (hasLinkedMirror) "Change" else "Pick")
                        }
                    }
                }
            }
        }

        items(items, key = { it.branch.fullName }) { item ->
            BranchOverviewCard(
                item = item,
                isExporting = exportingBranchFullName == item.branch.fullName,
                anyExportRunning = exportingBranchFullName != null,
                exportProgress = if (exportingBranchFullName == item.branch.fullName) exportProgress else null,
                onViewHistory = { onViewBranchHistory(item) },
                onCheckout = { onCheckoutBranch(item) },
                onExportFolder = { onExportBranchFolder(item) },
            )
        }

        if (items.isEmpty()) {
            item(key = "branches_empty") {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = "No branches found yet. Tap Fetch to discover remote branches.",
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
    isExporting: Boolean,
    anyExportRunning: Boolean,
    exportProgress: GitProgress?,
    onViewHistory: () -> Unit,
    onCheckout: () -> Unit,
    onExportFolder: () -> Unit,
) {
    val extra = PocketGitThemeTokens.extraColors
    val b = item.branch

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

            // Ahead / Behind / Unique vs base counts
            if (item.behindCount > 0 || item.aheadCount > 0 || item.uniqueCommitsVsBase > 0) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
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

            if (isExporting && exportProgress != null) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = "${exportProgress.taskTitle}${exportProgress.detail?.let { " · $it" }.orEmpty()}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    WavySyncProgressBar(fraction = exportProgress.fraction)
                }
            }

            // Actions row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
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
                FilledTonalButton(
                    onClick = onExportFolder,
                    enabled = !anyExportRunning,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                    modifier = Modifier
                        .height(48.dp)
                        .testTag("branch_export_${b.shortName}"),
                ) {
                    if (isExporting) {
                        CircularWavyBadge(size = 14.dp)
                    } else {
                        Icon(Icons.Rounded.CreateNewFolder, contentDescription = null, modifier = Modifier.size(16.dp))
                    }
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(if (isExporting) "Exporting…" else "Export folder", fontSize = 12.sp, maxLines = 1)
                }
                if (!b.isCurrent) {
                    Spacer(modifier = Modifier.weight(1f))
                    TextButton(
                        onClick = onCheckout,
                        enabled = !anyExportRunning,
                        colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.primary),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("branch_checkout_${b.shortName}"),
                    ) {
                        Text(if (b.isRemote) "Track" else "Switch", fontSize = 12.sp, maxLines = 1)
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
