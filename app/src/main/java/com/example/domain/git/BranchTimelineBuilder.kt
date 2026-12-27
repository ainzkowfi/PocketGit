package com.example.domain.git

import com.example.core.common.TimeFormatter
import com.example.domain.model.BranchOverviewItem
import com.example.domain.model.CommitItem
import com.example.domain.model.PullRequestItem
import com.example.domain.model.PullRequestState
import com.example.domain.model.TimelineBranchStatus
import com.example.domain.model.TimelineBranchTrack

data class BranchTimelineModel(
    val tracks: List<TimelineBranchTrack>,
    val minEpochMs: Long,
    val maxEpochMs: Long,
    val maxLaneIndex: Int,
)

/**
 * Pure-Kotlin builder that merges local/remote Git branch history, merge-commit archaeology,
 * and GitHub/GitLab Pull Request / Merge Request records into a lane-packed horizontal timeline.
 */
object BranchTimelineBuilder {

    private val ghPrMergeRegex = Regex("""Merge pull request #(\d+)\s+from\s+(?:[^/\s]+/)?([^\s]+)""", RegexOption.IGNORE_CASE)
    private val gitMergeBranchRegex = Regex("""Merge(?: remote-tracking)? branch '([^']+)'""", RegexOption.IGNORE_CASE)

    fun build(
        branchOverviews: List<BranchOverviewItem>,
        baseCommits: List<CommitItem>,
        branchCommitsByFullName: Map<String, List<CommitItem>>,
        pullRequests: List<PullRequestItem>,
        baseBranchNameFallback: String,
        paletteSize: Int = 6,
    ): BranchTimelineModel {
        val nowMs = System.currentTimeMillis()
        val colors = paletteSize.coerceAtLeast(1)

        val baseOverview = branchOverviews.firstOrNull { it.isBaseBranch }
            ?: branchOverviews.firstOrNull { it.branch.isCurrent }
            ?: branchOverviews.firstOrNull()
        val baseName = baseOverview?.branch?.shortName?.removePrefix("origin/") ?: baseBranchNameFallback

        val baseTimeMin = baseCommits.minOfOrNull { it.commitTimeEpochMs }
            ?: baseOverview?.latestCommit?.commitTimeEpochMs
            ?: (nowMs - 86_400_000L * 7)
        val baseTimeMax = maxOf(
            baseCommits.maxOfOrNull { it.commitTimeEpochMs } ?: baseTimeMin,
            baseOverview?.latestCommit?.commitTimeEpochMs ?: baseTimeMin,
            pullRequests.mapNotNull { TimeFormatter.parseIsoEpochMs(it.mergedAtIso ?: it.closedAtIso ?: it.createdAtIso) }.maxOrNull() ?: baseTimeMin,
            nowMs,
        )

        val rawTracks = mutableListOf<TimelineBranchTrack>()
        var nextColor = 1

        // Lane 0: Base/default branch track
        rawTracks.add(
            TimelineBranchTrack(
                id = "base:$baseName",
                title = baseName,
                shortBranchName = baseName,
                fullBranchRef = baseOverview?.branch?.fullName,
                status = TimelineBranchStatus.BASE,
                baseBranchName = baseName,
                isCurrentHead = baseOverview?.branch?.isCurrent == true,
                isRemoteOnly = baseOverview?.branch?.isRemote == true,
                startEpochMs = baseTimeMin,
                endEpochMs = baseTimeMax,
                isEnded = false,
                commits = baseCommits,
                pullRequest = null,
                laneIndex = 0,
                colorIndex = 0,
            ),
        )

        val matchedPrNumbers = mutableSetOf<Int>()
        val activeBranchNames = mutableSetOf<String>()
        activeBranchNames.add(baseName)

        // 1. Live local + remote branches (excluding base branch)
        val nonBaseOverviews = branchOverviews.filter { it.branch.fullName != baseOverview?.branch?.fullName }
        for (item in nonBaseOverviews) {
            val b = item.branch
            val cleanName = if (b.isRemote) b.shortName.substringAfter('/', b.shortName) else b.shortName
            activeBranchNames.add(cleanName)
            activeBranchNames.add(b.shortName)

            val matchingPr = pullRequests.firstOrNull {
                it.sourceBranch.equals(cleanName, ignoreCase = true) ||
                    it.sourceBranch.equals(b.shortName, ignoreCase = true)
            }
            if (matchingPr != null) matchedPrNumbers.add(matchingPr.number)

            val uniqueCommits = branchCommitsByFullName[b.fullName].orEmpty()
            val allBranchCommits = if (uniqueCommits.isNotEmpty()) uniqueCommits else listOfNotNull(item.latestCommit)

            val prCreatedMs = matchingPr?.createdAtIso?.let { TimeFormatter.parseIsoEpochMs(it) }
            val prMergedMs = matchingPr?.mergedAtIso?.let { TimeFormatter.parseIsoEpochMs(it) }
            val prClosedMs = matchingPr?.closedAtIso?.let { TimeFormatter.parseIsoEpochMs(it) }

            val startMs = listOfNotNull(
                allBranchCommits.minOfOrNull { it.commitTimeEpochMs },
                prCreatedMs,
            ).minOrNull() ?: (baseTimeMax - 86_400_000L)

            val isMerged = matchingPr?.state == PullRequestState.MERGED
            val endMs = when {
                isMerged && prMergedMs != null -> maxOf(prMergedMs, startMs + 60_000L)
                matchingPr?.state == PullRequestState.CLOSED && prClosedMs != null -> maxOf(prClosedMs, startMs + 60_000L)
                else -> maxOf(
                    allBranchCommits.maxOfOrNull { it.commitTimeEpochMs } ?: startMs,
                    startMs + 60_000L,
                )
            }

            val status = when {
                isMerged -> TimelineBranchStatus.MERGED
                else -> TimelineBranchStatus.ACTIVE
            }

            rawTracks.add(
                TimelineBranchTrack(
                    id = "branch:${b.fullName}",
                    title = cleanName,
                    shortBranchName = b.shortName,
                    fullBranchRef = b.fullName,
                    status = status,
                    baseBranchName = matchingPr?.targetBranch?.ifBlank { baseName } ?: baseName,
                    isCurrentHead = b.isCurrent,
                    isRemoteOnly = b.isRemote,
                    startEpochMs = startMs,
                    endEpochMs = endMs,
                    isEnded = isMerged,
                    commits = allBranchCommits,
                    pullRequest = matchingPr,
                    laneIndex = -1,
                    colorIndex = nextColor++ % colors,
                ),
            )
        }

        // 2. Pull Requests / Merge Requests whose branches were deleted from Git
        for (pr in pullRequests.sortedBy { TimeFormatter.parseIsoEpochMs(it.createdAtIso) ?: 0L }) {
            if (pr.number in matchedPrNumbers) continue
            val cleanName = pr.sourceBranch.ifBlank { "pr-${pr.number}" }
            activeBranchNames.add(cleanName)

            val createdMs = TimeFormatter.parseIsoEpochMs(pr.createdAtIso) ?: (baseTimeMax - 86_400_000L)
            val endedMsRaw = when (pr.state) {
                PullRequestState.MERGED -> TimeFormatter.parseIsoEpochMs(pr.mergedAtIso ?: pr.closedAtIso.orEmpty())
                PullRequestState.CLOSED -> TimeFormatter.parseIsoEpochMs(pr.closedAtIso.orEmpty())
                PullRequestState.OPEN -> baseTimeMax
            }
            val endMs = maxOf(endedMsRaw ?: (createdMs + 3_600_000L), createdMs + 60_000L)

            val status = when (pr.state) {
                PullRequestState.MERGED -> TimelineBranchStatus.MERGED_DELETED
                PullRequestState.CLOSED -> TimelineBranchStatus.CLOSED_DELETED
                PullRequestState.OPEN -> TimelineBranchStatus.ACTIVE
            }

            // Try to link matching merge commit or head commit from baseCommits if available locally
            val relatedCommits = baseCommits.filter { c ->
                (pr.headSha.isNotBlank() && c.sha.startsWith(pr.headSha.take(7))) ||
                    c.shortMessage.contains("#${pr.number}") ||
                    c.shortMessage.contains("!${pr.number}")
            }

            val prefix = if (pr.isGitLab) "!${pr.number}" else "#${pr.number}"
            rawTracks.add(
                TimelineBranchTrack(
                    id = "pr:${pr.number}",
                    title = cleanName,
                    shortBranchName = "$prefix $cleanName",
                    fullBranchRef = null,
                    status = status,
                    baseBranchName = pr.targetBranch.ifBlank { baseName },
                    isCurrentHead = false,
                    isRemoteOnly = true,
                    startEpochMs = createdMs,
                    endEpochMs = endMs,
                    isEnded = pr.state != PullRequestState.OPEN,
                    commits = relatedCommits,
                    pullRequest = pr,
                    laneIndex = -1,
                    colorIndex = nextColor++ % colors,
                ),
            )
        }

        // 3. Offline fallback: reconstruct merged-and-deleted branches from Git merge commits
        for (commit in baseCommits) {
            if (commit.parentShas.size < 2) continue
            val msg = commit.shortMessage
            val inferredName = ghPrMergeRegex.find(msg)?.groupValues?.getOrNull(2)
                ?: gitMergeBranchRegex.find(msg)?.groupValues?.getOrNull(1)?.removePrefix("origin/")
            if (inferredName.isNullOrBlank()) continue
            if (activeBranchNames.any { it.equals(inferredName, ignoreCase = true) }) continue
            activeBranchNames.add(inferredName)

            val endMs = commit.commitTimeEpochMs
            val startMs = maxOf(baseTimeMin, endMs - 86_400_000L * 2) // Estimated span prior to merge

            rawTracks.add(
                TimelineBranchTrack(
                    id = "merge:${commit.sha}",
                    title = inferredName,
                    shortBranchName = inferredName,
                    fullBranchRef = null,
                    status = TimelineBranchStatus.MERGED_DELETED,
                    baseBranchName = baseName,
                    isCurrentHead = false,
                    isRemoteOnly = true,
                    startEpochMs = startMs,
                    endEpochMs = maxOf(endMs, startMs + 60_000L),
                    isEnded = true,
                    commits = listOf(commit),
                    pullRequest = null,
                    laneIndex = -1,
                    colorIndex = nextColor++ % colors,
                ),
            )
        }

        // Pack non-base tracks greedily into compact horizontal lanes without overlapping lifetimes
        val baseTrack = rawTracks.first()
        val othersSorted = rawTracks.drop(1).sortedWith(compareBy<TimelineBranchTrack> { it.startEpochMs }.thenBy { it.endEpochMs })
        val laneEndTimes = mutableListOf<Long>() // index 0 maps to lane 1
        val paddingGapMs = ((baseTimeMax - baseTimeMin).coerceAtLeast(3_600_000L) * 0.04f).toLong()

        val packedOthers = othersSorted.map { track ->
            var chosen = -1
            for (i in laneEndTimes.indices) {
                if (track.startEpochMs >= laneEndTimes[i] + paddingGapMs) {
                    chosen = i
                    laneEndTimes[i] = track.endEpochMs
                    break
                }
            }
            if (chosen == -1) {
                chosen = laneEndTimes.size
                laneEndTimes.add(track.endEpochMs)
            }
            track.copy(laneIndex = chosen + 1)
        }

        val allTracks = listOf(baseTrack) + packedOthers
        val minMs = allTracks.minOfOrNull { it.startEpochMs } ?: baseTimeMin
        val maxMs = allTracks.maxOfOrNull { it.endEpochMs } ?: baseTimeMax
        val maxLane = allTracks.maxOfOrNull { it.laneIndex } ?: 0

        return BranchTimelineModel(
            tracks = allTracks,
            minEpochMs = minMs,
            maxEpochMs = maxOf(maxMs, minMs + 3_600_000L),
            maxLaneIndex = maxLane,
        )
    }
}
