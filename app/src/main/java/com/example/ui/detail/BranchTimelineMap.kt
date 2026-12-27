package com.example.ui.detail

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.ZoomIn
import androidx.compose.material.icons.rounded.ZoomOut
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.domain.git.BranchTimelineModel
import com.example.domain.model.PullRequestState
import com.example.domain.model.TimelineBranchStatus
import com.example.domain.model.TimelineBranchTrack
import com.example.ui.components.CircularWavyBadge
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.PocketGitThemeTokens
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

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
    val surfaceColor = MaterialTheme.colorScheme.surface
    val outlineColor = MaterialTheme.colorScheme.outlineVariant
    val onSurfaceVariant = MaterialTheme.colorScheme.onSurfaceVariant

    var zoomStep by remember { mutableIntStateOf(1) } // 0=compact, 1=normal, 2=wide
    val timelineWidthDp = when (zoomStep) {
        0 -> 640.dp
        2 -> 1480.dp
        else -> 980.dp
    }
    val laneHeightDp = 64.dp
    val topAxisHeightDp = 34.dp
    val bottomPadDp = 28.dp
    val leftPadDp = 42.dp
    val rightPadDp = 120.dp
    val totalHeightDp = topAxisHeightDp + laneHeightDp * (model.maxLaneIndex + 1).coerceAtLeast(2) + bottomPadDp

    val hScroll = rememberScrollState()
    val vScroll = rememberScrollState()
    val density = LocalDensity.current

    // Scroll to the newest end on first load so users immediately see recent branches & PRs
    LaunchedEffect(model.tracks.size, zoomStep) {
        if (hScroll.maxValue > 0 && hScroll.value == 0) {
            hScroll.scrollTo(hScroll.maxValue)
        }
    }

    val spanMs = (model.maxEpochMs - model.minEpochMs).coerceAtLeast(3_600_000L).toFloat()

    Column(modifier = modifier.fillMaxSize()) {
        // Map controls bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.weight(1f),
            ) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = if (prCount > 0) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f)
                    else MaterialTheme.colorScheme.surfaceContainerHigh,
                ) {
                    Text(
                        text = when {
                            loadingPrs -> "Syncing PRs…"
                            prCount > 0 -> "$prCount PRs/MRs"
                            !prStatusMessage.isNullOrBlank() -> "Git only"
                            else -> "Drag to explore"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = if (prCount > 0) MaterialTheme.colorScheme.onPrimaryContainer
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                    )
                }
                if (loadingPrs) {
                    CircularWavyBadge(size = 16.dp)
                } else {
                    IconButton(
                        onClick = onRefreshPrs,
                        modifier = Modifier.testTag("timeline_refresh_prs_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = "Refresh pull requests",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(
                    onClick = { if (zoomStep > 0) zoomStep-- },
                    enabled = zoomStep > 0,
                    modifier = Modifier.testTag("timeline_zoom_out"),
                ) {
                    Icon(Icons.Rounded.ZoomOut, contentDescription = "Zoom out timeline", modifier = Modifier.size(20.dp))
                }
                Text(
                    text = when (zoomStep) {
                        0 -> "Fit"
                        2 -> "1.5×"
                        else -> "1×"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = onSurfaceVariant,
                )
                IconButton(
                    onClick = { if (zoomStep < 2) zoomStep++ },
                    enabled = zoomStep < 2,
                    modifier = Modifier.testTag("timeline_zoom_in"),
                ) {
                    Icon(Icons.Rounded.ZoomIn, contentDescription = "Zoom in timeline", modifier = Modifier.size(20.dp))
                }
            }
        }

        // Subtle legend row
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 2.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            LegendItem(label = "Active", color = laneColors[1 % laneColors.size], dashed = false)
            LegendItem(label = "Merged", color = extra.successAccent, dashed = false)
            LegendItem(label = "Deleted / Closed", color = onSurfaceVariant.copy(alpha = 0.7f), dashed = true)
            LegendItem(label = "Open PR", color = MaterialTheme.colorScheme.primary, dashed = false, ring = true)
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

        Spacer(modifier = Modifier.height(6.dp))

        // Draggable horizontal + vertical metro map canvas
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 4.dp)
                .border(0.8.dp, outlineColor.copy(alpha = 0.45f), RoundedCornerShape(18.dp)),
        ) {
            val totalWidthDp = leftPadDp + timelineWidthDp + rightPadDp
            val totalWidthPx = with(density) { totalWidthDp.toPx() }
            val leftPadPx = with(density) { leftPadDp.toPx() }
            val timelineWidthPx = with(density) { timelineWidthDp.toPx() }
            val laneHeightPx = with(density) { laneHeightDp.toPx() }
            val topAxisHeightPx = with(density) { topAxisHeightDp.toPx() }

            fun xForMs(ms: Long): Float {
                val frac = ((ms - model.minEpochMs).toFloat() / spanMs).coerceIn(0f, 1f)
                return leftPadPx + frac * timelineWidthPx
            }

            fun yForLane(lane: Int): Float {
                return topAxisHeightPx + lane * laneHeightPx + laneHeightPx * 0.5f
            }

            val dateTicks = remember(model.minEpochMs, model.maxEpochMs, zoomStep) {
                val tickCount = when (zoomStep) {
                    0 -> 4
                    2 -> 8
                    else -> 6
                }
                val fmt = SimpleDateFormat("MMM d", Locale.getDefault())
                (0..tickCount).map { i ->
                    val ms = model.minEpochMs + ((spanMs * i) / tickCount).toLong()
                    ms to fmt.format(Date(ms))
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .horizontalScroll(hScroll)
                    .verticalScroll(vScroll),
            ) {
                Box(
                    modifier = Modifier
                        .width(totalWidthDp)
                        .height(totalHeightDp)
                        .testTag("branch_timeline_canvas"),
                ) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val dashEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 8f), 0f)
                        val baseY = yForLane(0)

                        // Subtle vertical time guide lines
                        for ((ms, _) in dateTicks) {
                            val tx = xForMs(ms)
                            drawLine(
                                color = outlineColor.copy(alpha = 0.25f),
                                start = Offset(tx, topAxisHeightPx),
                                end = Offset(tx, size.height - 12f),
                                strokeWidth = 1.dp.toPx(),
                            )
                        }

                        // Subtle horizontal lane rails
                        for (lane in 0..model.maxLaneIndex) {
                            val ly = yForLane(lane)
                            drawLine(
                                color = outlineColor.copy(alpha = 0.14f),
                                start = Offset(leftPadPx * 0.4f, ly),
                                end = Offset(totalWidthPx - 20f, ly),
                                strokeWidth = 1.dp.toPx(),
                            )
                        }

                        // Draw branch tracks (non-base first, then base trunk on top so junctions look crisp)
                        val ordered = model.tracks.sortedByDescending { it.laneIndex }
                        for (track in ordered) {
                            val isDeleted = track.status == TimelineBranchStatus.MERGED_DELETED ||
                                track.status == TimelineBranchStatus.CLOSED_DELETED
                            val trackColor = when (track.status) {
                                TimelineBranchStatus.BASE -> laneColors[0]
                                TimelineBranchStatus.MERGED -> extra.successAccent
                                TimelineBranchStatus.MERGED_DELETED -> extra.successAccent.copy(alpha = 0.72f)
                                TimelineBranchStatus.CLOSED_DELETED -> onSurfaceVariant.copy(alpha = 0.55f)
                                TimelineBranchStatus.ACTIVE -> laneColors[track.colorIndex % laneColors.size]
                            }
                            val strokeW = if (track.laneIndex == 0) 4.dp.toPx() else 2.8.dp.toPx()
                            val stroke = Stroke(
                                width = strokeW,
                                cap = StrokeCap.Round,
                                pathEffect = if (isDeleted) dashEffect else null,
                            )

                            val startX = xForMs(track.startEpochMs)
                            val endX = xForMs(track.endEpochMs).coerceAtLeast(startX + 36.dp.toPx())
                            val laneY = yForLane(track.laneIndex)

                            if (track.laneIndex == 0) {
                                // Base trunk line
                                drawLine(
                                    color = trackColor,
                                    start = Offset(startX, baseY),
                                    end = Offset(endX, baseY),
                                    strokeWidth = strokeW,
                                    cap = StrokeCap.Round,
                                )
                                // Commit dots along base trunk
                                track.commits.take(40).forEach { c ->
                                    val cx = xForMs(c.commitTimeEpochMs)
                                    drawCircle(color = surfaceColor, radius = 4.dp.toPx(), center = Offset(cx, baseY))
                                    drawCircle(color = trackColor, radius = 3.dp.toPx(), center = Offset(cx, baseY))
                                }
                            } else {
                                // Curve out from base trunk to this branch's lane
                                val curveSpan = ((endX - startX) * 0.25f).coerceIn(18.dp.toPx(), 54.dp.toPx())
                                val forkEndX = (startX + curveSpan).coerceAtMost(endX - 12.dp.toPx())
                                val path = Path().apply {
                                    moveTo(startX, baseY)
                                    cubicTo(
                                        startX + curveSpan * 0.4f, baseY,
                                        forkEndX - curveSpan * 0.4f, laneY,
                                        forkEndX, laneY,
                                    )
                                }
                                if (track.isEnded && (track.status == TimelineBranchStatus.MERGED || track.status == TimelineBranchStatus.MERGED_DELETED)) {
                                    val mergeStartX = (endX - curveSpan).coerceAtLeast(forkEndX)
                                    path.lineTo(mergeStartX, laneY)
                                    path.cubicTo(
                                        mergeStartX + curveSpan * 0.4f, laneY,
                                        endX - curveSpan * 0.4f, baseY,
                                        endX, baseY,
                                    )
                                } else {
                                    path.lineTo(endX, laneY)
                                }
                                drawPath(path = path, color = trackColor, style = stroke)

                                // Fork junction dot on base trunk
                                drawCircle(color = trackColor, radius = 3.2.dp.toPx(), center = Offset(startX, baseY))

                                // Commit dots on this branch track
                                val innerStart = forkEndX
                                val innerEnd = if (track.isEnded && track.status != TimelineBranchStatus.CLOSED_DELETED) {
                                    (endX - curveSpan).coerceAtLeast(innerStart)
                                } else {
                                    endX
                                }
                                track.commits.take(15).forEach { c ->
                                    val cx = xForMs(c.commitTimeEpochMs).coerceIn(innerStart, innerEnd)
                                    drawCircle(color = surfaceColor, radius = 4.dp.toPx(), center = Offset(cx, laneY))
                                    drawCircle(color = trackColor, radius = 2.8.dp.toPx(), center = Offset(cx, laneY))
                                }

                                // End node marker
                                when (track.status) {
                                    TimelineBranchStatus.MERGED,
                                    TimelineBranchStatus.MERGED_DELETED -> {
                                        drawCircle(color = trackColor, radius = 5.dp.toPx(), center = Offset(endX, baseY))
                                        drawCircle(color = surfaceColor, radius = 2.2.dp.toPx(), center = Offset(endX, baseY))
                                    }
                                    TimelineBranchStatus.CLOSED_DELETED -> {
                                        val r = 4.5.dp.toPx()
                                        drawLine(trackColor, Offset(endX - r, laneY - r), Offset(endX + r, laneY + r), strokeWidth = 2.dp.toPx(), cap = StrokeCap.Round)
                                        drawLine(trackColor, Offset(endX - r, laneY + r), Offset(endX + r, laneY - r), strokeWidth = 2.dp.toPx(), cap = StrokeCap.Round)
                                    }
                                    else -> {
                                        drawCircle(color = trackColor, radius = 5.dp.toPx(), center = Offset(endX, laneY))
                                        if (track.pullRequest?.state == PullRequestState.OPEN) {
                                            drawCircle(
                                                color = trackColor,
                                                radius = 8.dp.toPx(),
                                                center = Offset(endX, laneY),
                                                style = Stroke(width = 1.6.dp.toPx()),
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // Date tick labels along top rail
                    dateTicks.forEach { (ms, label) ->
                        val tx = xForMs(ms)
                        Text(
                            text = label,
                            fontSize = 10.sp,
                            color = onSurfaceVariant.copy(alpha = 0.78f),
                            modifier = Modifier.offset {
                                IntOffset((tx - 18.dp.toPx()).roundToInt().coerceAtLeast(4), 10)
                            },
                        )
                    }

                    // Clickable title-only branch pills positioned directly over each track
                    val minTrackWidthPx = with(density) { 36.dp.toPx() }
                    val basePillShiftPx = with(density) { 56.dp.toPx() }
                    val maxPillXMarginPx = with(density) { 140.dp.toPx() }
                    val pillCenterYShiftPx = with(density) { 20.dp.toPx() }
                    model.tracks.forEach { track ->
                        val startX = xForMs(track.startEpochMs)
                        val endX = xForMs(track.endEpochMs).coerceAtLeast(startX + minTrackWidthPx)
                        val midX = if (track.laneIndex == 0) {
                            (endX - basePillShiftPx).coerceAtLeast(leftPadPx)
                        } else {
                            ((startX + endX) / 2f).coerceIn(leftPadPx, totalWidthPx - maxPillXMarginPx)
                        }
                        val pillCenterY = yForLane(track.laneIndex) - pillCenterYShiftPx

                        val isDeleted = track.status == TimelineBranchStatus.MERGED_DELETED ||
                            track.status == TimelineBranchStatus.CLOSED_DELETED
                        val accent = when (track.status) {
                            TimelineBranchStatus.BASE -> laneColors[0]
                            TimelineBranchStatus.MERGED,
                            TimelineBranchStatus.MERGED_DELETED -> extra.successAccent
                            TimelineBranchStatus.CLOSED_DELETED -> onSurfaceVariant
                            TimelineBranchStatus.ACTIVE -> laneColors[track.colorIndex % laneColors.size]
                        }

                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = MaterialTheme.colorScheme.surface.copy(alpha = if (isDeleted) 0.90f else 0.97f),
                            tonalElevation = 2.dp,
                            shadowElevation = 1.dp,
                            modifier = Modifier
                                .offset {
                                    IntOffset(
                                        (midX - 40.dp.toPx()).roundToInt().coerceAtLeast(8),
                                        (pillCenterY - 12.dp.toPx()).roundToInt().coerceAtLeast(24),
                                    )
                                }
                                .minimumInteractiveComponentSize()
                                .border(
                                    width = if (track.isCurrentHead) 1.5.dp else 1.dp,
                                    color = accent.copy(alpha = if (isDeleted) 0.55f else 0.85f),
                                    shape = RoundedCornerShape(999.dp),
                                )
                                .clip(RoundedCornerShape(999.dp))
                                .clickable { onTrackClick(track) }
                                .testTag("timeline_track_${track.title}"),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                            ) {
                                if (track.status == TimelineBranchStatus.CLOSED_DELETED) {
                                    Icon(
                                        imageVector = Icons.Rounded.Close,
                                        contentDescription = "Closed or deleted",
                                        tint = accent,
                                        modifier = Modifier.size(11.dp),
                                    )
                                } else {
                                    Box(
                                        modifier = Modifier
                                            .size(7.dp)
                                            .clip(CircleShape)
                                            .background(accent.copy(alpha = if (isDeleted) 0.65f else 1f)),
                                    )
                                }
                                Text(
                                    text = track.title,
                                    fontFamily = JetBrainsMonoFontFamily,
                                    fontSize = 11.sp,
                                    fontWeight = if (track.isCurrentHead || track.laneIndex == 0) FontWeight.Bold else FontWeight.Medium,
                                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = if (isDeleted) 0.78f else 1f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                track.pullRequest?.let { pr ->
                                    if (pr.state == PullRequestState.OPEN) {
                                        Text(
                                            text = if (pr.isGitLab) "!${pr.number}" else "#${pr.number}",
                                            fontSize = 9.5.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.primary,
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
}

@Composable
private fun LegendItem(
    label: String,
    color: Color,
    dashed: Boolean,
    ring: Boolean = false,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Canvas(modifier = Modifier.size(width = 16.dp, height = 10.dp)) {
            val y = size.height / 2f
            if (ring) {
                drawCircle(color = color, radius = 4.dp.toPx(), center = Offset(size.width / 2f, y), style = Stroke(width = 1.6.dp.toPx()))
            } else {
                drawLine(
                    color = color,
                    start = Offset(0f, y),
                    end = Offset(size.width, y),
                    strokeWidth = 2.4.dp.toPx(),
                    cap = StrokeCap.Round,
                    pathEffect = if (dashed) PathEffect.dashPathEffect(floatArrayOf(5f, 4f), 0f) else null,
                )
            }
        }
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
        )
    }
}
