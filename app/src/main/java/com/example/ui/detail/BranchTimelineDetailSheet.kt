package com.example.ui.detail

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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.automirrored.rounded.CallMerge
import androidx.compose.material.icons.rounded.History
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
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
import com.example.domain.model.CommitItem
import com.example.domain.model.MergeMethod
import com.example.domain.model.PullRequestFileChange
import com.example.domain.model.PullRequestState
import com.example.domain.model.TimelineBranchStatus
import com.example.domain.model.TimelineBranchTrack
import com.example.ui.components.CircularWavyBadge
import com.example.ui.components.ShaBadge
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.PocketGitThemeTokens

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BranchTimelineDetailSheet(
    track: TimelineBranchTrack,
    prFiles: List<PullRequestFileChange>,
    loadingPrFiles: Boolean,
    isMergingPr: Boolean,
    mergeError: String?,
    canMergePr: Boolean,
    onMergePr: (MergeMethod, String?) -> Unit,
    onInspectCommit: (CommitItem) -> Unit,
    onOpenInListView: () -> Unit,
    onCheckoutBranch: () -> Unit,
    onDismiss: () -> Unit,
) {
    val extra = PocketGitThemeTokens.extraColors
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val pr = track.pullRequest

    var selectedMethod by remember(track.id) { mutableStateOf(MergeMethod.MERGE) }
    var customMergeTitle by remember(track.id) { mutableStateOf("") }
    var showMergeConfirm by remember(track.id) { mutableStateOf(false) }

    val statusContainer = when (track.status) {
        TimelineBranchStatus.BASE -> MaterialTheme.colorScheme.primaryContainer
        TimelineBranchStatus.ACTIVE -> MaterialTheme.colorScheme.secondaryContainer
        TimelineBranchStatus.MERGED,
        TimelineBranchStatus.MERGED_DELETED -> extra.successBg
        TimelineBranchStatus.CLOSED_DELETED -> MaterialTheme.colorScheme.surfaceContainerHighest
    }
    val statusContent = when (track.status) {
        TimelineBranchStatus.BASE -> MaterialTheme.colorScheme.onPrimaryContainer
        TimelineBranchStatus.ACTIVE -> MaterialTheme.colorScheme.onSecondaryContainer
        TimelineBranchStatus.MERGED,
        TimelineBranchStatus.MERGED_DELETED -> extra.successAccent
        TimelineBranchStatus.CLOSED_DELETED -> MaterialTheme.colorScheme.onSurfaceVariant
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
    ) {
        LazyColumn(
            modifier = Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(key = "sheet_header") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = track.title,
                            fontFamily = JetBrainsMonoFontFamily,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            text = track.status.label,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = statusContent,
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(statusContainer)
                                .padding(horizontal = 8.dp, vertical = 4.dp),
                        )
                    }

                    if (track.status != TimelineBranchStatus.BASE) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(
                                text = track.shortBranchName,
                                fontFamily = JetBrainsMonoFontFamily,
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                                contentDescription = "into",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(14.dp),
                            )
                            Text(
                                text = track.baseBranchName,
                                fontFamily = JetBrainsMonoFontFamily,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                    }

                    Text(
                        text = buildString {
                            append("Started ${TimeFormatter.timestampWithGap(track.startEpochMs)}")
                            if (track.isEnded) {
                                val verb = if (track.status == TimelineBranchStatus.CLOSED_DELETED) "Closed" else "Merged"
                                append("\n$verb ${TimeFormatter.timestampWithGap(track.endEpochMs)}")
                            }
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )

                    if (track.fullBranchRef != null) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            OutlinedButton(
                                onClick = {
                                    onOpenInListView()
                                    onDismiss()
                                },
                                modifier = Modifier
                                    .height(48.dp)
                                    .testTag("sheet_view_list_button"),
                            ) {
                                Icon(Icons.Rounded.History, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Commit list")
                            }
                            if (!track.isCurrentHead) {
                                TextButton(
                                    onClick = {
                                        onCheckoutBranch()
                                        onDismiss()
                                    },
                                    modifier = Modifier
                                        .height(48.dp)
                                        .testTag("sheet_checkout_button"),
                                ) {
                                    Text(if (track.isRemoteOnly) "Track & switch" else "Switch branch")
                                }
                            }
                        }
                    }
                }
            }

            // Pull Request / Merge Request details + Merge action
            if (pr != null) {
                item(key = "pr_card") {
                    val prBadge = if (pr.isGitLab) "MR !${pr.number}" else "PR #${pr.number}"
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f), RoundedCornerShape(16.dp)),
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(
                                    text = prBadge,
                                    fontFamily = JetBrainsMonoFontFamily,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f))
                                        .padding(horizontal = 6.dp, vertical = 2.dp),
                                )
                                Text(
                                    text = when {
                                        pr.state == PullRequestState.MERGED -> "Merged"
                                        pr.state == PullRequestState.CLOSED -> "Closed"
                                        pr.isDraft -> "Draft"
                                        else -> "Open"
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (pr.state == PullRequestState.MERGED) extra.successAccent
                                    else MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Spacer(modifier = Modifier.weight(1f))
                                Text(
                                    text = "by ${pr.author}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }

                            Text(
                                text = pr.title,
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface,
                            )

                            if (pr.body.isNotBlank()) {
                                Text(
                                    text = pr.body.trim(),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 6,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }

                            // Real PR/MR Merge panel when OPEN
                            if (pr.state == PullRequestState.OPEN) {
                                HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                                Text(
                                    text = if (pr.isGitLab) "Merge request" else "Merge pull request",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                val methods = if (pr.isGitLab) {
                                    listOf(MergeMethod.MERGE, MergeMethod.SQUASH)
                                } else {
                                    MergeMethod.entries
                                }
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    methods.forEach { method ->
                                        FilterChip(
                                            selected = selectedMethod == method,
                                            onClick = { selectedMethod = method },
                                            label = { Text(method.label.substringBefore(' '), fontSize = 11.5.sp) },
                                            modifier = Modifier.testTag("merge_method_${method.apiValue}"),
                                        )
                                    }
                                }
                                OutlinedTextField(
                                    value = customMergeTitle,
                                    onValueChange = { customMergeTitle = it },
                                    label = { Text("Commit title (optional)") },
                                    placeholder = { Text("${pr.title} ($prBadge)") },
                                    singleLine = true,
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.fillMaxWidth(),
                                )
                                if (!mergeError.isNullOrBlank()) {
                                    Text(
                                        text = mergeError,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.error,
                                    )
                                }
                                if (pr.isDraft) {
                                    Text(
                                        text = "This PR/MR is marked as a draft on the host — mark it ready before merging if the merge is rejected.",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                if (!canMergePr) {
                                    Text(
                                        text = "Add a personal access token with repo write permissions to merge.",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.error,
                                    )
                                } else if (!showMergeConfirm) {
                                    Button(
                                        onClick = { showMergeConfirm = true },
                                        enabled = !isMergingPr,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(48.dp)
                                            .testTag("pr_merge_initiate_button"),
                                    ) {
                                        Icon(Icons.AutoMirrored.Rounded.CallMerge, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("${selectedMethod.label} $prBadge")
                                    }
                                } else {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        OutlinedButton(
                                            onClick = { showMergeConfirm = false },
                                            enabled = !isMergingPr,
                                            modifier = Modifier.weight(1f).height(48.dp),
                                        ) {
                                            Text("Cancel")
                                        }
                                        Button(
                                            onClick = { onMergePr(selectedMethod, customMergeTitle.takeIf { it.isNotBlank() }) },
                                            enabled = !isMergingPr,
                                            modifier = Modifier
                                                .weight(1f)
                                                .height(48.dp)
                                                .testTag("pr_merge_confirm_button"),
                                        ) {
                                            if (isMergingPr) CircularWavyBadge(size = 16.dp, color = MaterialTheme.colorScheme.onPrimary)
                                            else Text("Confirm merge")
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // PR Changed Files (works even for deleted/closed branches!)
                if (loadingPrFiles || prFiles.isNotEmpty()) {
                    item(key = "pr_files_header") {
                        Text(
                            text = if (loadingPrFiles) "Loading changed files…" else "Files changed (${prFiles.size})",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                    items(prFiles.take(30), key = { "prf_${it.filename}" }) { f ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.65f))
                                .padding(horizontal = 10.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            val badgeColor = when (f.status) {
                                "added" -> extra.successAccent
                                "removed" -> MaterialTheme.colorScheme.error
                                else -> extra.diffHunkAccent
                            }
                            Text(
                                text = f.status.take(1).uppercase(),
                                fontFamily = JetBrainsMonoFontFamily,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                color = badgeColor,
                            )
                            Text(
                                text = f.filename,
                                fontFamily = JetBrainsMonoFontFamily,
                                fontSize = 11.5.sp,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            if (f.additions > 0 || f.deletions > 0) {
                                Text(
                                    text = "+${f.additions} -${f.deletions}",
                                    fontFamily = JetBrainsMonoFontFamily,
                                    fontSize = 10.5.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }

            // Local Git commits on this branch
            item(key = "commits_header") {
                Text(
                    text = if (track.commits.isEmpty()) "Commits" else "Commits (${track.commits.size})",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
            if (track.commits.isEmpty()) {
                item(key = "commits_empty") {
                    Text(
                        text = if (track.fullBranchRef == null) {
                            "This branch was deleted from Git; check the PR/MR details and changed files above."
                        } else {
                            "No separate commits recorded on this branch yet."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                items(track.commits, key = { "tc_${it.sha}" }) { commit ->
                    val desc = commit.fullMessage.removePrefix(commit.shortMessage).trim()
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.7f),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .clickable {
                                onDismiss()
                                onInspectCommit(commit)
                            },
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
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                            }
                            if (desc.isNotBlank()) {
                                Text(
                                    text = desc,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 3,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(
                                    text = "${commit.authorName} · ${TimeFormatter.timestampWithGap(commit.commitTimeEpochMs)}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                Box(modifier = Modifier.padding(start = 6.dp)) {
                                    Text(
                                        text = "Diff →",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
