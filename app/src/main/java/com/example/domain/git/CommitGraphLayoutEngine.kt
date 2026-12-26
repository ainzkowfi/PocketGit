package com.example.domain.git

import com.example.domain.model.CommitItem

data class GraphEdge(
    val fromLane: Int,
    val toLane: Int,
    val colorIndex: Int,
    val isTopHalf: Boolean,
)

data class GraphNodeRow(
    val commit: CommitItem,
    val lane: Int,
    val colorIndex: Int,
    val maxLanes: Int,
    val passingTopLanes: List<Pair<Int, Int>>, // (lane, colorIndex) continuing from above
    val incomingEdges: List<GraphEdge>,       // edges curving into this node from above
    val outgoingEdges: List<GraphEdge>,       // edges leaving this node downwards toward parents
    val isMerge: Boolean,
    val isRoot: Boolean,
)

/**
 * Pure-Kotlin topological swimlane allocator for Git commit graphs.
 * Produces clean, deterministic lane indices and curve edges for Canvas rendering.
 */
object CommitGraphLayoutEngine {

    fun compute(commits: List<CommitItem>, colorPaletteSize: Int = 6): List<GraphNodeRow> {
        if (commits.isEmpty()) return emptyList()
        val paletteCount = colorPaletteSize.coerceAtLeast(1)

        // Each active slot holds the SHA of the commit expected next on that lane, paired with its color index
        val activeLanes = mutableListOf<Pair<String, Int>?>()
        var nextColor = 0
        val rows = mutableListOf<GraphNodeRow>()

        for (commit in commits) {
            // 1. Identify which lanes are currently expecting this commit
            val matchingSlots = mutableListOf<Int>()
            for (i in activeLanes.indices) {
                if (activeLanes[i]?.first == commit.sha) {
                    matchingSlots.add(i)
                }
            }

            // 2. Choose the commit's primary lane
            val nodeLane: Int
            val nodeColor: Int
            val incomingEdges = mutableListOf<GraphEdge>()

            if (matchingSlots.isNotEmpty()) {
                nodeLane = matchingSlots.first()
                nodeColor = activeLanes[nodeLane]!!.second
                // All matching lanes converge into nodeLane
                for (slot in matchingSlots) {
                    incomingEdges.add(
                        GraphEdge(
                            fromLane = slot,
                            toLane = nodeLane,
                            colorIndex = activeLanes[slot]!!.second,
                            isTopHalf = true,
                        ),
                    )
                }
            } else {
                // New branch tip starting at this row
                val freeIdx = activeLanes.indexOfFirst { it == null }
                nodeLane = if (freeIdx >= 0) freeIdx else {
                    activeLanes.add(null)
                    activeLanes.lastIndex
                }
                nodeColor = nextColor % paletteCount
                nextColor++
                activeLanes[nodeLane] = commit.sha to nodeColor
            }

            // Record passing top lanes (lanes other than matching slots that continue straight)
            val passingTopLanes = mutableListOf<Pair<Int, Int>>()
            for (i in activeLanes.indices) {
                val slot = activeLanes[i] ?: continue
                if (i !in matchingSlots && i != nodeLane) {
                    passingTopLanes.add(i to slot.second)
                }
            }

            // Clear converged duplicate lanes
            for (dup in matchingSlots.drop(1)) {
                activeLanes[dup] = null
            }

            // 3. Route outgoing edges toward parent commits
            val outgoingEdges = mutableListOf<GraphEdge>()
            val parents = commit.parentShas
            if (parents.isEmpty()) {
                activeLanes[nodeLane] = null
            } else {
                // Primary parent stays on nodeLane
                val firstParent = parents[0]
                val existingFirstIdx = activeLanes.indexOfFirst { it?.first == firstParent }
                if (existingFirstIdx >= 0 && existingFirstIdx != nodeLane) {
                    // Merge visually into existing parent lane
                    outgoingEdges.add(GraphEdge(nodeLane, existingFirstIdx, nodeColor, isTopHalf = false))
                    activeLanes[nodeLane] = null
                } else {
                    activeLanes[nodeLane] = firstParent to nodeColor
                    outgoingEdges.add(GraphEdge(nodeLane, nodeLane, nodeColor, isTopHalf = false))
                }

                // Secondary parents (merge sources)
                for (pSha in parents.drop(1)) {
                    val existingIdx = activeLanes.indexOfFirst { it?.first == pSha }
                    if (existingIdx >= 0) {
                        val c = activeLanes[existingIdx]!!.second
                        outgoingEdges.add(GraphEdge(nodeLane, existingIdx, c, isTopHalf = false))
                    } else {
                        val freeIdx = activeLanes.indexOfFirst { it == null }
                        val targetLane = if (freeIdx >= 0) freeIdx else {
                            activeLanes.add(null)
                            activeLanes.lastIndex
                        }
                        val branchColor = nextColor % paletteCount
                        nextColor++
                        activeLanes[targetLane] = pSha to branchColor
                        outgoingEdges.add(GraphEdge(nodeLane, targetLane, branchColor, isTopHalf = false))
                    }
                }
            }

            // Trim trailing nulls to keep canvas compact
            while (activeLanes.isNotEmpty() && activeLanes.last() == null) {
                activeLanes.removeAt(activeLanes.lastIndex)
            }

            val maxLanes = maxOf(
                activeLanes.size,
                nodeLane + 1,
                incomingEdges.maxOfOrNull { maxOf(it.fromLane, it.toLane) + 1 } ?: 0,
                outgoingEdges.maxOfOrNull { maxOf(it.fromLane, it.toLane) + 1 } ?: 0,
            ).coerceIn(1, 8)

            rows.add(
                GraphNodeRow(
                    commit = commit,
                    lane = nodeLane,
                    colorIndex = nodeColor,
                    maxLanes = maxLanes,
                    passingTopLanes = passingTopLanes,
                    incomingEdges = incomingEdges,
                    outgoingEdges = outgoingEdges,
                    isMerge = parents.size > 1,
                    isRoot = parents.isEmpty(),
                ),
            )
        }
        return rows
    }
}
