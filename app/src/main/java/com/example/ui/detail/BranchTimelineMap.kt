package com.example.ui.detail

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccountTree
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Commit
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Merge
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.domain.git.BranchTimelineModel
import com.example.domain.model.CommitItem
import com.example.domain.model.PullRequestState
import com.example.domain.model.TimelineBranchStatus
import com.example.domain.model.TimelineBranchTrack
import com.example.ui.components.CircularWavyBadge
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.PocketGitThemeTokens
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private enum class BranchHistoryFilter(val label: String) {
    ALL("All"),
    ACTIVE("Active"),
    MERGED("Merged"),
    DELETED_CLOSED("Deleted / Closed"),
}

@Composable
fun BranchTimelineMap(
    model: BranchTimelineModel,
    prCount: Int,
    loadingPrs: Boolean,
    prStatusMessage: String?,
    onRefreshPrs: () -> Unit,
    onTrackClick: (TimelineBranchTrack) -> Unit,
    modifier: Modifier = Modifier,
) {
    val extra = PocketGitThemeTokens.extraColors
    val laneColors = extra.branchLanes
    val onSurfaceVariant = MaterialTheme.colorScheme.onSurfaceVariant

    var selectedFilter by remember { mutableStateOf(BranchHistoryFilter.ALL) }
    var expandedTrackIds by remember { mutableStateOf(setOf<String>()) }

    val fullDateFormatter = remember {
        SimpleDateFormat("MMM d, yyyy · HH:mm", Locale.getDefault())
    }
    val commitDateFormatter = remember {
        SimpleDateFormat("MMM d · HH:mm", Locale.getDefault())
    }

    val filteredSortedTracks = remember(model.tracks, selectedFilter) {
        model.tracks
            .filter { track ->
                when (selectedFilter) {
                    BranchHistoryFilter.ALL -> true
                    BranchHistoryFilter.ACTIVE ->
                        track.status == TimelineBranchStatus.BASE ||
                            track.status == TimelineBranchStatus.ACTIVE
                    BranchHistoryFilter.MERGED ->
                        track.status == TimelineBranchStatus.MERGED ||
                            track.status == TimelineBranchStatus.MERGED_DELETED
                    BranchHistoryFilter.DELETED_CLOSED ->
                        track.status == TimelineBranchStatus.MERGED_DELETED ||
                            track.status == TimelineBranchStatus.CLOSED_DELETED
                }
            }
            .sortedWith(
                compareByDescending<TimelineBranchTrack> { it.status == TimelineBranchStatus.BASE }
                    .thenByDescending { it.endEpochMs }
                    .thenByDescending { it.commits.maxOfOrNull { c -> c.commitTimeEpochMs } ?: 0L }
                    .thenByDescending { it.startEpochMs },
            )
    }

    Column(modifier = modifier.fillMaxSize()) {
        // Top bar: PR/MR sync status pill + loading spinner + refresh button
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.weight(1f),
            ) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = if (prCount > 0) {
                        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f)
                    } else {
                        MaterialTheme.colorScheme.surfaceContainerHigh
                    },
                ) {
                    Text(
                        text = when {
                            loadingPrs -> "Syncing PRs…"
                            prCount > 0 -> "$prCount PRs/MRs"
                            !prStatusMessage.isNullOrBlank() -> "Git only"
                            else -> "${model.tracks.size} branches"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = if (prCount > 0) {
                            MaterialTheme.colorScheme.onPrimaryContainer
                        } else {
                            onSurfaceVariant
                        },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                    )
                }

                if (prCount > 0 && !loadingPrs) {
                    Text(
                        text = "${filteredSortedTracks.size} shown",
                        style = MaterialTheme.typography.labelSmall,
                        color = onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            if (loadingPrs) {
                Box(
                    modifier = Modifier.size(48.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    CircularWavyBadge(size = 18.dp)
                }
            } else {
                IconButton(
                    onClick = onRefreshPrs,
                    modifier = Modifier.testTag("timeline_refresh_prs_button"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = "Refresh pull requests",
                        tint = onSurfaceVariant,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        }

        if (!prStatusMessage.isNullOrBlank() && prCount == 0 && !loadingPrs) {
            Text(
                text = prStatusMessage,
                style = MaterialTheme.typography.labelSmall,
                color = onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp),
            )
        }

        // Horizontally scrollable filter chips
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BranchHistoryFilter.entries.forEach { filter ->
                val isSelected = selectedFilter == filter
                FilterChip(
                    selected = isSelected,
                    onClick = { selectedFilter = filter },
                    label = {
                        Text(
                            text = filter.label,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            fontSize = 12.sp,
                        )
                    },
                    modifier = Modifier.testTag("branch_history_filter_${filter.name.lowercase(Locale.ROOT)}"),
                )
            }
        }

        Spacer(modifier = Modifier.height(4.dp))

        if (filteredSortedTracks.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .padding(horizontal = 24.dp, vertical = 32.dp),
                contentAlignment = Alignment.Center,
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.AccountTree,
                        contentDescription = null,
                        tint = onSurfaceVariant.copy(alpha = 0.6f),
                        modifier = Modifier.size(32.dp),
                    )
                    Text(
                        text = if (selectedFilter == BranchHistoryFilter.ALL) {
                            "No branches recorded yet."
                        } else {
                            "No ${selectedFilter.label.lowercase(Locale.getDefault())} branches found."
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = onSurfaceVariant,
                    )
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
            ) {
                items(
                    items = filteredSortedTracks,
                    key = { it.id },
                ) { track ->
                    val accentColor = remember(track.status, track.colorIndex, laneColors, extra.successAccent, onSurfaceVariant) {
                        resolveTrackAccentColor(
                            track = track,
                            laneColors = laneColors,
                            successAccent = extra.successAccent,
                            mutedColor = onSurfaceVariant,
                        )
                    }
                    val isExpanded = track.id in expandedTrackIds
                    BranchHistoryCard(
                        track = track,
                        accentColor = accentColor,
                        isExpanded = isExpanded,
                        fullDateFormatter = fullDateFormatter,
                        commitDateFormatter = commitDateFormatter,
                        onHeaderClick = { onTrackClick(track) },
                        onToggleExpand = {
                            expandedTrackIds = if (isExpanded) {
                                expandedTrackIds - track.id
                            } else {
                                expandedTrackIds + track.id
                            }
                        },
                    )
                }
            }
        }
    }
}

private fun resolveTrackAccentColor(
    track: TimelineBranchTrack,
    laneColors: List<Color>,
    successAccent: Color,
    mutedColor: Color,
): Color = when (track.status) {
    TimelineBranchStatus.BASE -> laneColors.getOrElse(0) { successAccent }
    TimelineBranchStatus.ACTIVE -> laneColors.getOrElse(track.colorIndex % laneColors.size.coerceAtLeast(1)) { successAccent }
    TimelineBranchStatus.MERGED -> successAccent
    TimelineBranchStatus.MERGED_DELETED -> successAccent.copy(alpha = 0.72f)
    TimelineBranchStatus.CLOSED_DELETED -> mutedColor.copy(alpha = 0.75f)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BranchHistoryCard(
    track: TimelineBranchTrack,
    accentColor: Color,
    isExpanded: Boolean,
    fullDateFormatter: SimpleDateFormat,
    commitDateFormatter: SimpleDateFormat,
    onHeaderClick: () -> Unit,
    onToggleExpand: () -> Unit,
) {
    val extra = PocketGitThemeTokens.extraColors
    val onSurfaceVariant = MaterialTheme.colorScheme.onSurfaceVariant
    val sortedCommits = remember(track.commits) {
        track.commits.sortedByDescending { it.commitTimeEpochMs }
    }

    val statusIcon: ImageVector? = when (track.status) {
        TimelineBranchStatus.MERGED, TimelineBranchStatus.MERGED_DELETED -> Icons.Rounded.Merge
        TimelineBranchStatus.CLOSED_DELETED -> Icons.Rounded.Close
        else -> null
    }

    val endLabel = when (track.status) {
        TimelineBranchStatus.MERGED, TimelineBranchStatus.MERGED_DELETED -> "Merged"
        TimelineBranchStatus.CLOSED_DELETED -> "Closed"
        else -> "Last commit"
    }

    val startedFormatted = remember(track.startEpochMs, fullDateFormatter) {
        formatEpoch(track.startEpochMs, fullDateFormatter)
    }
    val endedFormatted = remember(track.endEpochMs, fullDateFormatter) {
        formatEpoch(track.endEpochMs, fullDateFormatter)
    }

    val pr = track.pullRequest
    val prColor = when (pr?.state) {
        PullRequestState.OPEN -> MaterialTheme.colorScheme.primary
        PullRequestState.MERGED -> extra.successAccent
        PullRequestState.CLOSED -> onSurfaceVariant
        null -> Color.Transparent
    }

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(
            width = 1.dp,
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.75f),
        ),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Min),
        ) {
            // Left status accent bar
            Box(
                modifier = Modifier
                    .width(4.dp)
                    .fillMaxHeight()
                    .background(accentColor),
            )

            Column(modifier = Modifier.weight(1f)) {
                // Clickable header (Row 1 + Row 2) wired to onTrackClick
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("timeline_track_${track.title}")
                        .clickable(onClick = onHeaderClick)
                        .padding(start = 12.dp, end = 12.dp, top = 12.dp, bottom = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    // Row 1: status dot/icon + monospace branch title + status badge + PR/MR badge
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.Top,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .padding(top = 2.dp)
                                .size(18.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (statusIcon != null) {
                                Icon(
                                    imageVector = statusIcon,
                                    contentDescription = track.status.label,
                                    tint = accentColor,
                                    modifier = Modifier.size(16.dp),
                                )
                            } else {
                                Box(
                                    modifier = Modifier
                                        .size(10.dp)
                                        .clip(CircleShape)
                                        .background(accentColor),
                                )
                            }
                        }

                        Text(
                            text = track.title,
                            fontFamily = JetBrainsMonoFontFamily,
                            style = MaterialTheme.typography.titleSmall.copy(
                                fontWeight = FontWeight.SemiBold,
                            ),
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                    }

                    // Badges row aligned below title so long branch names never clip badges
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = accentColor.copy(alpha = 0.14f),
                        ) {
                            Text(
                                text = track.status.label,
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontWeight = FontWeight.Medium,
                                ),
                                color = if (track.status == TimelineBranchStatus.CLOSED_DELETED) {
                                    onSurfaceVariant
                                } else {
                                    accentColor
                                },
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
                            )
                        }

                        if (track.isCurrentHead) {
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = MaterialTheme.colorScheme.primaryContainer,
                            ) {
                                Text(
                                    text = "HEAD",
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontWeight = FontWeight.SemiBold,
                                    ),
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
                                )
                            }
                        }

                        if (pr != null) {
                            val prPrefix = if (pr.isGitLab) "!" else "#"
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = prColor.copy(alpha = 0.14f),
                                border = BorderStroke(1.dp, prColor.copy(alpha = 0.35f)),
                            ) {
                                Text(
                                    text = "$prPrefix${pr.number}",
                                    fontFamily = JetBrainsMonoFontFamily,
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontWeight = FontWeight.SemiBold,
                                    ),
                                    color = prColor,
                                    maxLines = 1,
                                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
                                )
                            }
                        }
                    }

                    // Row 2: Full timestamps + target base branch
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            TimestampItem(
                                label = "Started",
                                value = startedFormatted,
                            )
                            TimestampItem(
                                label = endLabel,
                                value = endedFormatted,
                            )
                        }

                        if (track.status != TimelineBranchStatus.BASE && track.baseBranchName.isNotBlank()) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Text(
                                    text = "into",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = onSurfaceVariant,
                                )
                                Text(
                                    text = track.baseBranchName,
                                    fontFamily = JetBrainsMonoFontFamily,
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontWeight = FontWeight.Medium,
                                    ),
                                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.85f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }

                // Row 3: Commit count & expandable commit history
                HorizontalDivider(
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                )

                val commitCountText = when (sortedCommits.size) {
                    0 -> "No commits"
                    1 -> "1 commit"
                    else -> "${sortedCommits.size} commits"
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .clickable(
                            enabled = sortedCommits.isNotEmpty(),
                            onClick = onToggleExpand,
                        )
                        .padding(start = 12.dp, end = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Commit,
                            contentDescription = null,
                            tint = onSurfaceVariant,
                            modifier = Modifier.size(16.dp),
                        )
                        Text(
                            text = commitCountText,
                            style = MaterialTheme.typography.labelMedium,
                            color = onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }

                    if (sortedCommits.isNotEmpty()) {
                        IconButton(
                            onClick = onToggleExpand,
                            modifier = Modifier.testTag("timeline_expand_${track.title}"),
                        ) {
                            Icon(
                                imageVector = if (isExpanded) {
                                    Icons.Rounded.ExpandLess
                                } else {
                                    Icons.Rounded.ExpandMore
                                },
                                contentDescription = if (isExpanded) {
                                    "Collapse commits for ${track.title}"
                                } else {
                                    "Expand commits for ${track.title}"
                                },
                                tint = onSurfaceVariant,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }
                }

                AnimatedVisibility(
                    visible = isExpanded && sortedCommits.isNotEmpty(),
                    enter = expandVertically() + fadeIn(),
                    exit = shrinkVertically() + fadeOut(),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 12.dp, end = 12.dp, bottom = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        sortedCommits.forEach { commit ->
                            BranchCommitRow(
                                commit = commit,
                                accentColor = accentColor,
                                commitDateFormatter = commitDateFormatter,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TimestampItem(
    label: String,
    value: String,
) {
    val onSurfaceVariant = MaterialTheme.colorScheme.onSurfaceVariant
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Icon(
            imageVector = Icons.Rounded.Schedule,
            contentDescription = null,
            tint = onSurfaceVariant.copy(alpha = 0.7f),
            modifier = Modifier.size(13.dp),
        )
        Text(
            text = "$label:",
            style = MaterialTheme.typography.labelSmall,
            color = onSurfaceVariant,
        )
        Text(
            text = value,
            style = MaterialTheme.typography.labelSmall.copy(
                fontWeight = FontWeight.Medium,
            ),
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.88f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun BranchCommitRow(
    commit: CommitItem,
    accentColor: Color,
    commitDateFormatter: SimpleDateFormat,
) {
    val onSurfaceVariant = MaterialTheme.colorScheme.onSurfaceVariant
    val formattedTime = remember(commit.commitTimeEpochMs, commitDateFormatter) {
        formatEpoch(commit.commitTimeEpochMs, commitDateFormatter)
    }

    Surface(
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Surface(
                    shape = RoundedCornerShape(4.dp),
                    color = accentColor.copy(alpha = 0.14f),
                ) {
                    Text(
                        text = commit.sha.take(7),
                        fontFamily = JetBrainsMonoFontFamily,
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontWeight = FontWeight.SemiBold,
                        ),
                        color = accentColor,
                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp),
                    )
                }

                Text(
                    text = commit.shortMessage.ifBlank { "(no message)" },
                    style = MaterialTheme.typography.bodySmall.copy(
                        fontWeight = FontWeight.Medium,
                    ),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = commit.authorName.ifBlank { "Unknown author" },
                    style = MaterialTheme.typography.labelSmall,
                    color = onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = formattedTime,
                    style = MaterialTheme.typography.labelSmall,
                    color = onSurfaceVariant,
                    maxLines = 1,
                )
            }
        }
    }
}

private fun formatEpoch(epochMs: Long, formatter: SimpleDateFormat): String {
    if (epochMs <= 0L) return "—"
    return formatter.format(Date(epochMs))
}
