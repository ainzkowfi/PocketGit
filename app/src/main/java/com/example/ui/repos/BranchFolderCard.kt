package com.example.ui.repos

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.CallSplit
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.LinkOff
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import com.example.core.database.RepositoryEntity
import com.example.data.sync.BranchMirrorLink
import com.example.data.sync.WorkspaceRoot
import com.example.domain.model.BranchOverviewItem
import com.example.domain.model.GitProgress
import com.example.ui.components.CircularWavyBadge
import com.example.ui.components.ShaBadge
import com.example.ui.components.WavySyncProgressBar
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.PocketGitThemeTokens

/**
 * Single calm header strip combining the shared Working Directory path with concise repo status
 * so the top of the Repositories page stays uncluttered.
 */
@Composable
fun WorkspaceDirectoryBanner(
    workspaceRoot: WorkspaceRoot?,
    statusSummary: String,
    onPickWorkspaceFolder: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val extra = PocketGitThemeTokens.extraColors
    val isSet = workspaceRoot != null

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = if (isSet) {
            MaterialTheme.colorScheme.surfaceContainer
        } else {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f)
        },
        modifier = modifier
            .fillMaxWidth()
            .border(
                width = 0.8.dp,
                color = if (isSet) {
                    MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
                } else {
                    MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)
                },
                shape = RoundedCornerShape(18.dp),
            ),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 14.dp, end = 6.dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(
                        if (isSet) extra.successBg else MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = if (isSet) Icons.Rounded.Folder else Icons.Rounded.CreateNewFolder,
                    contentDescription = null,
                    tint = if (isSet) extra.successAccent else MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp),
                )
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = workspaceRoot?.effectiveDisplayPath ?: "Set up Working Directory",
                    fontFamily = if (isSet) JetBrainsMonoFontFamily else null,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = statusSummary.ifBlank {
                        if (isSet) "Clones & pulls auto-export here"
                        else "Pick once — all repos auto-export here"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            TextButton(
                onClick = onPickWorkspaceFolder,
                modifier = Modifier
                    .height(48.dp)
                    .testTag(if (isSet) "home_workspace_change_button" else "home_workspace_setup_button"),
            ) {
                Text(if (isSet) "Change" else "Create")
            }
        }
    }
}

/**
 * Clean flat entry card shown in the "Other branch folders" section for non-current mirrored
 * branches (so users can update secondary branches in one tap without duplicating the main repo card).
 */
@Composable
fun BranchFolderCard(
    repo: RepositoryEntity,
    link: BranchMirrorLink,
    branchOverview: BranchOverviewItem?,
    isSyncing: Boolean,
    anyBranchSyncing: Boolean,
    progress: GitProgress?,
    onSyncNow: () -> Unit,
    onOpenHistory: () -> Unit,
    onUnlink: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val extra = PocketGitThemeTokens.extraColors

    val targetSha = when {
        branchOverview == null -> link.lastSyncedCommitSha
        branchOverview.branch.isRemote -> branchOverview.branch.headSha
        branchOverview.aheadCount > 0 -> branchOverview.branch.headSha
        !branchOverview.remoteHeadSha.isNullOrBlank() -> branchOverview.remoteHeadSha
        else -> branchOverview.branch.headSha
    }
    val isUpToDate = branchOverview == null || (
        link.lastSyncedCommitSha == targetSha ||
            (branchOverview.behindCount == 0 && link.lastSyncedCommitSha == branchOverview.branch.headSha)
        )

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = modifier
            .fillMaxWidth()
            .border(
                width = if (!isUpToDate) 1.dp else 0.8.dp,
                color = when {
                    isSyncing -> MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)
                    !isUpToDate -> extra.diffHunkAccent.copy(alpha = 0.45f)
                    else -> MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
                },
                shape = RoundedCornerShape(18.dp),
            )
            .clip(RoundedCornerShape(18.dp))
            .clickable(onClick = onOpenHistory)
            .testTag("branch_folder_card_${repo.repoId}_${link.branchShortName}"),
    ) {
        Column(
            modifier = Modifier.padding(start = 14.dp, end = 6.dp, top = 12.dp, bottom = 8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(end = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.CallSplit,
                    contentDescription = null,
                    tint = if (isUpToDate) MaterialTheme.colorScheme.primary else extra.diffHunkAccent,
                    modifier = Modifier.size(16.dp),
                )
                Text(
                    text = "${repo.displayName} / ${link.branchShortName}",
                    fontFamily = JetBrainsMonoFontFamily,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = if (isUpToDate) "Synced" else "Update ready",
                    fontSize = 10.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = if (isUpToDate) extra.successAccent else extra.diffHunkAccent,
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(if (isUpToDate) extra.successBg else extra.diffHunkBg)
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(end = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = "${link.filesCount} files · ${TimeFormatter.relative(link.lastSyncedEpochMs)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (link.lastSyncedCommitSha.isNotBlank()) {
                    ShaBadge(sha = link.lastSyncedCommitSha)
                }
            }

            if (isSyncing) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(end = 8.dp),
                ) {
                    Text(
                        text = progress?.detail?.takeIf { it.isNotBlank() }
                            ?: progress?.taskTitle
                            ?: "Checking ${link.branchShortName}…",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(modifier = Modifier.height(3.dp))
                    WavySyncProgressBar(fraction = progress?.fraction)
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                if (isUpToDate && !isSyncing) {
                    FilledTonalButton(
                        onClick = onSyncNow,
                        enabled = !anyBranchSyncing,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("branch_folder_sync_${repo.repoId}_${link.branchShortName}"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.CheckCircle,
                            contentDescription = null,
                            tint = extra.successAccent,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Up to date", fontSize = 12.5.sp)
                    }
                } else {
                    Button(
                        onClick = onSyncNow,
                        enabled = !anyBranchSyncing,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("branch_folder_sync_${repo.repoId}_${link.branchShortName}"),
                    ) {
                        if (isSyncing) {
                            CircularWavyBadge(size = 15.dp, color = MaterialTheme.colorScheme.onPrimary)
                        } else {
                            Icon(
                                imageVector = Icons.Rounded.Sync,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(if (isSyncing) "Updating…" else "Fetch & Update", fontSize = 12.5.sp)
                    }
                }

                IconButton(
                    onClick = onUnlink,
                    enabled = !isSyncing,
                    modifier = Modifier.testTag("branch_folder_unlink_${repo.repoId}_${link.branchShortName}"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.LinkOff,
                        contentDescription = "Unlink ${link.branchShortName} folder",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        }
    }
}
