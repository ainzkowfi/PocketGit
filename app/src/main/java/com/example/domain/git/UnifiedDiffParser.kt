package com.example.domain.git

import com.example.domain.model.DiffLine
import com.example.domain.model.DiffLineType
import com.example.domain.model.FileDiff

object UnifiedDiffParser {
    const val DEFAULT_MAX_LINES_PER_FILE = 1000
    const val MAX_LINE_CHARS = 2000

    private val hunkRegex = Regex("^@@ -(\\d+)(?:,\\d+)? \\+(\\d+)(?:,\\d+)? @@.*")

    fun parse(
        rawUnifiedDiff: String,
        maxLinesPerFile: Int = DEFAULT_MAX_LINES_PER_FILE,
    ): List<FileDiff> {
        if (rawUnifiedDiff.isBlank()) return emptyList()
        val rawLines = rawUnifiedDiff.split('\n')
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

        return sections.mapNotNull { sec -> parseSection(sec, maxLinesPerFile) }
    }

    private fun parseSection(section: List<String>, maxLinesPerFile: Int): FileDiff? {
        if (section.isEmpty()) return null
        val header = section.first()
        var oldPath = header.substringAfter(" a/", "").substringBefore(" b/").trim()
        var newPath = header.substringAfter(" b/", "").trim()
        var changeType = "MODIFY"
        var isBinary = false

        val bodyLines = mutableListOf<DiffLine>()
        var added = 0
        var removed = 0
        var oldLine = 0
        var newLine = 0
        var rawDiffLineCount = 0
        var truncated = false
        var seenHunk = false

        for (i in 1 until section.size) {
            val line = section[i].trimEnd('\r')
            when {
                line.startsWith("new file mode") -> changeType = "ADD"
                line.startsWith("deleted file mode") -> changeType = "DELETE"
                line.startsWith("rename from ") -> {
                    changeType = "RENAME"
                    oldPath = line.removePrefix("rename from ").trim()
                }
                line.startsWith("rename to ") -> {
                    changeType = "RENAME"
                    newPath = line.removePrefix("rename to ").trim()
                }
                line.startsWith("Binary files ") || line.startsWith("GIT binary patch") -> {
                    isBinary = true
                }
                line.startsWith("--- ") && !seenHunk -> {
                    val p = line.removePrefix("--- ").trim()
                    if (p != "/dev/null") oldPath = p.removePrefix("a/")
                }
                line.startsWith("+++ ") && !seenHunk -> {
                    val p = line.removePrefix("+++ ").trim()
                    if (p != "/dev/null") newPath = p.removePrefix("b/")
                }
                line.startsWith("@@ ") -> {
                    seenHunk = true
                    rawDiffLineCount++
                    val match = hunkRegex.find(line)
                    if (match != null) {
                        oldLine = match.groupValues[1].toIntOrNull() ?: 1
                        newLine = match.groupValues[2].toIntOrNull() ?: 1
                    }
                    if (bodyLines.size < maxLinesPerFile) {
                        bodyLines.add(clampLine(DiffLineType.HUNK_HEADER, null, null, line))
                    } else {
                        truncated = true
                    }
                }
                seenHunk -> {
                    if (line.startsWith("+")) {
                        added++
                        rawDiffLineCount++
                        if (bodyLines.size < maxLinesPerFile) {
                            bodyLines.add(clampLine(DiffLineType.ADDED, null, newLine, line.drop(1)))
                        } else {
                            truncated = true
                        }
                        newLine++
                    } else if (line.startsWith("-")) {
                        removed++
                        rawDiffLineCount++
                        if (bodyLines.size < maxLinesPerFile) {
                            bodyLines.add(clampLine(DiffLineType.REMOVED, oldLine, null, line.drop(1)))
                        } else {
                            truncated = true
                        }
                        oldLine++
                    } else if (line.startsWith(" ")) {
                        rawDiffLineCount++
                        if (bodyLines.size < maxLinesPerFile) {
                            bodyLines.add(clampLine(DiffLineType.CONTEXT, oldLine, newLine, line.drop(1)))
                        } else {
                            truncated = true
                        }
                        oldLine++
                        newLine++
                    } else if (line.startsWith("\\ No newline")) {
                        if (bodyLines.size < maxLinesPerFile) {
                            bodyLines.add(clampLine(DiffLineType.META, null, null, line))
                        }
                    }
                }
            }
        }

        return FileDiff(
            oldPath = oldPath.ifEmpty { newPath },
            newPath = newPath.ifEmpty { oldPath },
            changeType = changeType,
            isBinary = isBinary,
            addedCount = added,
            removedCount = removed,
            isTruncated = truncated,
            totalRawLines = rawDiffLineCount,
            lines = bodyLines,
        )
    }

    /**
     * Generates a lightweight unified diff comparing two in-memory texts (used for SAF conflict preview).
     */
    fun diffTexts(
        relativePath: String,
        leftLabel: String,
        rightLabel: String,
        leftText: String,
        rightText: String,
        maxLines: Int = DEFAULT_MAX_LINES_PER_FILE,
    ): FileDiff {
        val a = leftText.split('\n')
        val b = rightText.split('\n')
        val out = mutableListOf<DiffLine>()
        out.add(DiffLine(DiffLineType.HUNK_HEADER, null, null, "@@ $leftLabel  vs  $rightLabel @@"))

        val max = maxOf(a.size, b.size)
        var added = 0
        var removed = 0
        var truncated = false
        for (i in 0 until max) {
            val l = a.getOrNull(i)
            val r = b.getOrNull(i)
            if (l == r && l != null) {
                if (out.size < maxLines) out.add(clampLine(DiffLineType.CONTEXT, i + 1, i + 1, l))
                else truncated = true
            } else {
                if (l != null) {
                    removed++
                    if (out.size < maxLines) out.add(clampLine(DiffLineType.REMOVED, i + 1, null, l))
                    else truncated = true
                }
                if (r != null) {
                    added++
                    if (out.size < maxLines) out.add(clampLine(DiffLineType.ADDED, null, i + 1, r))
                    else truncated = true
                }
            }
        }
        return FileDiff(
            oldPath = relativePath,
            newPath = relativePath,
            changeType = "MODIFY",
            isBinary = false,
            addedCount = added,
            removedCount = removed,
            isTruncated = truncated,
            totalRawLines = out.size,
            lines = out,
        )
    }

    private fun clampLine(type: DiffLineType, oldLn: Int?, newLn: Int?, text: String): DiffLine {
        return if (text.length > MAX_LINE_CHARS) {
            DiffLine(type, oldLn, newLn, text.take(MAX_LINE_CHARS) + " … (line truncated)", isLineTruncated = true)
        } else {
            DiffLine(type, oldLn, newLn, text)
        }
    }
}
