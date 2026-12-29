package com.example.domain.git

import java.io.File
import java.nio.charset.StandardCharsets

sealed class PatchApplyStepResult {
    data class Success(val updatedRelativePaths: List<String>) : PatchApplyStepResult()
    data class Failure(val message: String) : PatchApplyStepResult()
}

/**
 * Pure-Kotlin unified diff applier used as a resilient fallback when JGit's strict
 * [org.eclipse.jgit.api.ApplyCommand] rejects a patch due to:
 * - CRLF (`\r\n`) vs LF (`\n`) line-ending mismatches between patch and files on disk
 * - Shifted hunk line numbers (offset search)
 * - Trailing whitespace differences or blank context lines stripped of their leading space
 *
 * Preserves each target file's original line-ending style when writing back and strictly
 * validates canonical path containment inside [repoRootCanonical].
 */
object UnifiedPatchApplier {

    private val hunkHeaderRegex = Regex("""^@@ -(\d+)(?:,(\d+))? \+(\d+)(?:,(\d+))? @@.*""")

    private enum class LineKind { CONTEXT, ADD, REMOVE }

    private data class HunkLine(
        val kind: LineKind,
        val text: String,
    )

    private data class ParsedHunk(
        val oldStart: Int,
        val oldCount: Int,
        val newStart: Int,
        val newCount: Int,
        val lines: List<HunkLine>,
        val oldEndsWithNoNewline: Boolean = false,
        val newEndsWithNoNewline: Boolean = false,
    ) {
        val oldLines: List<String>
            get() = lines.filter { it.kind == LineKind.CONTEXT || it.kind == LineKind.REMOVE }.map { it.text }
        val newLines: List<String>
            get() = lines.filter { it.kind == LineKind.CONTEXT || it.kind == LineKind.ADD }.map { it.text }
    }

    private data class ParsedFilePatch(
        val oldPath: String,
        val newPath: String,
        val changeType: PatchFileChangeType,
        val isBinary: Boolean,
        val hunks: List<ParsedHunk>,
    )

    fun apply(
        repoRootCanonical: File,
        chunks: List<ParsedPatchChunk>,
    ): PatchApplyStepResult {
        val repoRootPath = repoRootCanonical.toPath()
        val updatedPaths = linkedSetOf<String>()

        for ((chunkIdx, chunk) in chunks.withIndex()) {
            val filePatches = parseFilePatches(chunk.unifiedDiffBody)
            if (filePatches.isEmpty()) {
                val label = if (chunks.size > 1) " (patch ${chunkIdx + 1}/${chunks.size})" else ""
                return PatchApplyStepResult.Failure("No valid diff hunks found$label.")
            }

            for (fp in filePatches) {
                if (fp.isBinary) {
                    return PatchApplyStepResult.Failure("Binary patch for ${fp.newPath} could not be applied automatically.")
                }

                val safeOld = PatchParser.validateRelativePath(fp.oldPath)
                    ?: return PatchApplyStepResult.Failure("Unsafe path in patch: ${fp.oldPath}")
                val safeNew = PatchParser.validateRelativePath(fp.newPath)
                    ?: return PatchApplyStepResult.Failure("Unsafe path in patch: ${fp.newPath}")

                val oldFile = File(repoRootCanonical, safeOld).canonicalFile
                val newFile = File(repoRootCanonical, safeNew).canonicalFile
                if (!oldFile.toPath().startsWith(repoRootPath) || oldFile == repoRootCanonical ||
                    !newFile.toPath().startsWith(repoRootPath) || newFile == repoRootCanonical
                ) {
                    return PatchApplyStepResult.Failure("Unsafe path outside repository: ${fp.newPath}")
                }

                when (fp.changeType) {
                    PatchFileChangeType.ADD -> {
                        val contentLines = mutableListOf<String>()
                        var noTrailingNewline = false
                        for (h in fp.hunks) {
                            contentLines.addAll(h.newLines)
                            noTrailingNewline = h.newEndsWithNoNewline
                        }
                        val outText = if (contentLines.isEmpty()) {
                            ""
                        } else {
                            val joined = contentLines.joinToString("\n")
                            if (noTrailingNewline) joined else "$joined\n"
                        }
                        try {
                            newFile.parentFile?.mkdirs()
                            newFile.writeText(outText, StandardCharsets.UTF_8)
                        } catch (t: Throwable) {
                            return PatchApplyStepResult.Failure("Could not create $safeNew: ${t.message}")
                        }
                        updatedPaths.add(safeNew)
                    }

                    PatchFileChangeType.DELETE -> {
                        if (oldFile.exists()) {
                            if (!oldFile.delete()) {
                                return PatchApplyStepResult.Failure("Could not delete $safeOld.")
                            }
                        }
                        updatedPaths.add(safeOld)
                    }

                    PatchFileChangeType.RENAME, PatchFileChangeType.MODIFY -> {
                        val sourceFile = if (oldFile.isFile) oldFile else newFile
                        if (!sourceFile.isFile && fp.hunks.isNotEmpty()) {
                            return PatchApplyStepResult.Failure("Target file not found in repository: $safeOld")
                        }

                        if (fp.hunks.isNotEmpty()) {
                            val rawText = try {
                                sourceFile.readText(StandardCharsets.UTF_8)
                            } catch (t: Throwable) {
                                return PatchApplyStepResult.Failure("Could not read $safeOld: ${t.message}")
                            }

                            val hasCrlf = rawText.contains("\r\n")
                            val lineEnding = if (hasCrlf) "\r\n" else "\n"
                            val normalized = rawText.replace("\r\n", "\n").replace("\r", "\n")
                            var endsWithNewline = normalized.endsWith("\n")
                            val lines = if (normalized.isEmpty()) {
                                mutableListOf()
                            } else {
                                val split = normalized.split('\n')
                                if (endsWithNewline) split.dropLast(1).toMutableList() else split.toMutableList()
                            }

                            val applyErr = applyHunksToLines(
                                filePath = safeOld,
                                lines = lines,
                                hunks = fp.hunks,
                                onTrailingNewlineChanged = { newValue -> endsWithNewline = newValue },
                            )
                            if (applyErr != null) {
                                return PatchApplyStepResult.Failure(applyErr)
                            }

                            val outText = if (lines.isEmpty()) {
                                ""
                            } else {
                                val joined = lines.joinToString(lineEnding)
                                if (endsWithNewline) joined + lineEnding else joined
                            }

                            try {
                                newFile.parentFile?.mkdirs()
                                newFile.writeText(outText, StandardCharsets.UTF_8)
                                if (fp.changeType == PatchFileChangeType.RENAME && safeOld != safeNew && oldFile.exists()) {
                                    oldFile.delete()
                                    updatedPaths.add(safeOld)
                                }
                            } catch (t: Throwable) {
                                return PatchApplyStepResult.Failure("Could not write $safeNew: ${t.message}")
                            }
                            updatedPaths.add(safeNew)
                        } else if (fp.changeType == PatchFileChangeType.RENAME && safeOld != safeNew) {
                            if (!oldFile.isFile) {
                                return PatchApplyStepResult.Failure("Source file for rename not found: $safeOld")
                            }
                            try {
                                newFile.parentFile?.mkdirs()
                                newFile.writeBytes(oldFile.readBytes())
                                oldFile.delete()
                                updatedPaths.add(safeOld)
                                updatedPaths.add(safeNew)
                            } catch (t: Throwable) {
                                return PatchApplyStepResult.Failure("Could not rename $safeOld to $safeNew: ${t.message}")
                            }
                        }
                    }
                }
            }
        }

        return PatchApplyStepResult.Success(updatedPaths.toList())
    }

    private fun applyHunksToLines(
        filePath: String,
        lines: MutableList<String>,
        hunks: List<ParsedHunk>,
        onTrailingNewlineChanged: (Boolean) -> Unit,
    ): String? {
        var cumulativeDelta = 0
        var minStartIndex = 0
        var alreadyAppliedCount = 0

        val originalSnapshot = lines.toList()

        for (hunk in hunks) {
            val oldLines = hunk.oldLines
            val newLines = hunk.newLines

            val expectedStart = if (hunk.oldStart <= 0) {
                0
            } else {
                (hunk.oldStart - 1 + cumulativeDelta).coerceAtLeast(minStartIndex)
            }

            val matchIndex = if (oldLines.isEmpty()) {
                expectedStart.coerceIn(minStartIndex, lines.size)
            } else {
                findHunkMatch(
                    lines = lines,
                    oldLines = oldLines,
                    preferredStart = expectedStart,
                    minStart = minStartIndex,
                )
            }

            if (matchIndex < 0) {
                if (newLines.isNotEmpty() && findMatchTrimmed(originalSnapshot, newLines, 0) >= 0) {
                    alreadyAppliedCount++
                    continue
                }
                val firstExpected = oldLines.firstOrNull()?.take(80)?.trim().orEmpty()
                val hint = if (firstExpected.isNotEmpty()) " (expected line near: \"$firstExpected\")" else ""
                return "Could not match hunk in $filePath around line ${hunk.oldStart}$hint. " +
                    "Verify the patch matches your current branch."
            }

            val touchesEnd = matchIndex + oldLines.size >= lines.size
            // Preserve original file context lines verbatim so trailing whitespace on untouched lines stays intact
            val replacementLines = mutableListOf<String>()
            var oldCursor = matchIndex
            for (hl in hunk.lines) {
                when (hl.kind) {
                    LineKind.CONTEXT -> {
                        if (oldCursor < lines.size) {
                            replacementLines.add(lines[oldCursor])
                        } else {
                            replacementLines.add(hl.text)
                        }
                        oldCursor++
                    }
                    LineKind.REMOVE -> {
                        oldCursor++
                    }
                    LineKind.ADD -> {
                        replacementLines.add(hl.text)
                    }
                }
            }
            repeat(oldLines.size) {
                lines.removeAt(matchIndex)
            }
            lines.addAll(matchIndex, replacementLines)

            if (touchesEnd) {
                if (hunk.newEndsWithNoNewline) {
                    onTrailingNewlineChanged(false)
                } else if (replacementLines.isNotEmpty() && hunk.oldEndsWithNoNewline) {
                    onTrailingNewlineChanged(true)
                }
            }

            cumulativeDelta += (replacementLines.size - oldLines.size)
            minStartIndex = matchIndex + replacementLines.size
        }

        if (alreadyAppliedCount == hunks.size && hunks.isNotEmpty()) {
            return "This patch appears to already be applied in $filePath."
        }
        if (alreadyAppliedCount > 0) {
            return "Patch partially matches already-applied changes in $filePath."
        }
        return null
    }

    private fun findHunkMatch(
        lines: List<String>,
        oldLines: List<String>,
        preferredStart: Int,
        minStart: Int,
    ): Int {
        val maxStart = lines.size - oldLines.size
        if (maxStart < minStart) return -1

        val clampedPreferred = preferredStart.coerceIn(minStart, maxStart)

        // Pass 1: exact match at expected line
        if (matchesAt(lines, oldLines, clampedPreferred, ignoreTrailingWhitespace = false)) {
            return clampedPreferred
        }

        // Pass 2: exact match searching nearest offset from expected line
        val exactOffset = searchNearest(minStart, maxStart, clampedPreferred) { idx ->
            matchesAt(lines, oldLines, idx, ignoreTrailingWhitespace = false)
        }
        if (exactOffset >= 0) return exactOffset

        // Pass 3: match ignoring trailing whitespace / stray CR differences
        if (matchesAt(lines, oldLines, clampedPreferred, ignoreTrailingWhitespace = true)) {
            return clampedPreferred
        }
        return searchNearest(minStart, maxStart, clampedPreferred) { idx ->
            matchesAt(lines, oldLines, idx, ignoreTrailingWhitespace = true)
        }
    }

    private fun findMatchTrimmed(
        lines: List<String>,
        target: List<String>,
        minStart: Int,
    ): Int {
        val maxStart = lines.size - target.size
        if (maxStart < minStart) return -1
        for (i in minStart..maxStart) {
            if (matchesAt(lines, target, i, ignoreTrailingWhitespace = true)) return i
        }
        return -1
    }

    private inline fun searchNearest(
        minStart: Int,
        maxStart: Int,
        center: Int,
        predicate: (Int) -> Boolean,
    ): Int {
        val maxDist = maxOf(center - minStart, maxStart - center)
        for (dist in 1..maxDist) {
            val down = center - dist
            if (down >= minStart && predicate(down)) return down
            val up = center + dist
            if (up <= maxStart && predicate(up)) return up
        }
        return -1
    }

    private fun matchesAt(
        lines: List<String>,
        expected: List<String>,
        startIndex: Int,
        ignoreTrailingWhitespace: Boolean,
    ): Boolean {
        for (i in expected.indices) {
            val actualLine = lines[startIndex + i]
            val expLine = expected[i]
            if (ignoreTrailingWhitespace) {
                if (actualLine.trimEnd() != expLine.trimEnd()) return false
            } else {
                if (actualLine != expLine) return false
            }
        }
        return true
    }

    private fun parseFilePatches(unifiedDiffBody: String): List<ParsedFilePatch> {
        val rawLines = unifiedDiffBody.replace("\r\n", "\n").replace("\r", "\n").split('\n')
        val sections = mutableListOf<MutableList<String>>()
        var current: MutableList<String>? = null

        for (line in rawLines) {
            if (line.startsWith("diff --git ")) {
                current = mutableListOf(line)
                sections.add(current)
            } else {
                current?.add(line)
            }
        }

        return sections.mapNotNull { parseSingleFileSection(it) }
    }

    private fun parseSingleFileSection(section: List<String>): ParsedFilePatch? {
        if (section.isEmpty()) return null
        val header = section.first()
        var oldPath = ""
        var newPath = ""
        var changeType = PatchFileChangeType.MODIFY
        var isBinary = false

        val rest = header.removePrefix("diff --git ").trim()
        val bMarker = " b/"
        val bIdx = rest.lastIndexOf(bMarker)
        if (rest.startsWith("\"a/")) {
            val firstClose = rest.indexOf("\" ", startIndex = 3)
            if (firstClose > 0) {
                oldPath = rest.substring(3, firstClose)
                newPath = rest.substring(firstClose + 2).trim().removeSurrounding("\"").removePrefix("b/")
            }
        } else if (rest.startsWith("a/") && bIdx > 2) {
            oldPath = rest.substring(2, bIdx).trim()
            newPath = rest.substring(bIdx + bMarker.length).trim()
        }

        val hunks = mutableListOf<ParsedHunk>()
        var i = 1
        while (i < section.size) {
            val line = section[i]
            when {
                line.startsWith("new file mode") -> changeType = PatchFileChangeType.ADD
                line.startsWith("deleted file mode") -> changeType = PatchFileChangeType.DELETE
                line.startsWith("rename from ") -> {
                    changeType = PatchFileChangeType.RENAME
                    oldPath = line.removePrefix("rename from ").trim().removeSurrounding("\"")
                }
                line.startsWith("rename to ") -> {
                    changeType = PatchFileChangeType.RENAME
                    newPath = line.removePrefix("rename to ").trim().removeSurrounding("\"")
                }
                line.startsWith("Binary files ") || line.startsWith("GIT binary patch") -> isBinary = true
                line.startsWith("--- ") -> {
                    val p = line.removePrefix("--- ").trim().substringBefore('\t').removeSurrounding("\"")
                    if (p == "/dev/null") changeType = PatchFileChangeType.ADD
                    else oldPath = p.removePrefix("a/")
                }
                line.startsWith("+++ ") -> {
                    val p = line.removePrefix("+++ ").trim().substringBefore('\t').removeSurrounding("\"")
                    if (p == "/dev/null") changeType = PatchFileChangeType.DELETE
                    else newPath = p.removePrefix("b/")
                }
                line.startsWith("@@ ") -> {
                    val match = hunkHeaderRegex.find(line)
                    if (match != null) {
                        val oldStart = match.groupValues[1].toIntOrNull() ?: 1
                        val oldCount = match.groupValues[2].toIntOrNull() ?: 1
                        val newStart = match.groupValues[3].toIntOrNull() ?: 1
                        val newCount = match.groupValues[4].toIntOrNull() ?: 1

                        val hunkLines = mutableListOf<HunkLine>()
                        var seenOld = 0
                        var seenNew = 0
                        var oldNoNewline = false
                        var newNoNewline = false
                        var lastKind: LineKind? = null

                        i++
                        while (i < section.size) {
                            val hl = section[i]
                            if (hl.startsWith("@@ ") || hl.startsWith("diff --git ")) {
                                i--
                                break
                            }
                            when {
                                hl.startsWith("\\ No newline") -> {
                                    if (lastKind == LineKind.REMOVE || lastKind == LineKind.CONTEXT) oldNoNewline = true
                                    if (lastKind == LineKind.ADD || lastKind == LineKind.CONTEXT) newNoNewline = true
                                }
                                hl.startsWith("+") && seenNew < newCount -> {
                                    hunkLines.add(HunkLine(LineKind.ADD, hl.substring(1)))
                                    seenNew++
                                    lastKind = LineKind.ADD
                                }
                                hl.startsWith("-") && seenOld < oldCount -> {
                                    hunkLines.add(HunkLine(LineKind.REMOVE, hl.substring(1)))
                                    seenOld++
                                    lastKind = LineKind.REMOVE
                                }
                                hl.startsWith(" ") && (seenOld < oldCount || seenNew < newCount) -> {
                                    hunkLines.add(HunkLine(LineKind.CONTEXT, hl.substring(1)))
                                    seenOld++
                                    seenNew++
                                    lastKind = LineKind.CONTEXT
                                }
                                hl.isEmpty() && seenOld < oldCount && seenNew < newCount -> {
                                    // Blank context line whose leading space was stripped by clipboard/chat
                                    hunkLines.add(HunkLine(LineKind.CONTEXT, ""))
                                    seenOld++
                                    seenNew++
                                    lastKind = LineKind.CONTEXT
                                }
                                seenOld >= oldCount && seenNew >= newCount -> {
                                    break
                                }
                                else -> {
                                    // Keep advancing only if it's harmless trailing whitespace
                                    if (hl.isEmpty()) break
                                    return null
                                }
                            }
                            i++
                        }

                        hunks.add(
                            ParsedHunk(
                                oldStart = oldStart,
                                oldCount = oldCount,
                                newStart = newStart,
                                newCount = newCount,
                                lines = hunkLines,
                                oldEndsWithNoNewline = oldNoNewline,
                                newEndsWithNoNewline = newNoNewline,
                            ),
                        )
                    }
                }
            }
            i++
        }

        val resolvedOld = oldPath.ifEmpty { newPath }
        val resolvedNew = newPath.ifEmpty { oldPath }
        if (resolvedOld.isEmpty() && resolvedNew.isEmpty()) return null

        return ParsedFilePatch(
            oldPath = resolvedOld,
            newPath = resolvedNew,
            changeType = changeType,
            isBinary = isBinary,
            hunks = hunks,
        )
    }
}
