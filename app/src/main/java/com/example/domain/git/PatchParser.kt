package com.example.domain.git

enum class PatchFileChangeType(val badge: String) {
    ADD("A"),
    MODIFY("M"),
    DELETE("D"),
    RENAME("R"),
}

data class PatchFileSummary(
    val path: String,
    val oldPath: String,
    val changeType: PatchFileChangeType,
    val addedCount: Int,
    val removedCount: Int,
    val isBinary: Boolean,
)

data class ParsedPatchChunk(
    val subject: String?,
    val unifiedDiffBody: String,
    val files: List<PatchFileSummary>,
)

data class PatchParseResult(
    val patches: List<ParsedPatchChunk>,
    val files: List<PatchFileSummary>,
    val suggestedCommitMessage: String,
    val totalAdded: Int,
    val totalRemoved: Int,
    val hasBinaryPatch: Boolean,
    val errorMessage: String? = null,
) {
    val isValid: Boolean get() = errorMessage == null && patches.isNotEmpty() && files.isNotEmpty()
    val commitCount: Int get() = patches.size
}

/**
 * Pure-Kotlin parser and path-safety validator for unified diffs, `git diff`,
 * `git format-patch`, and multi-commit mbox `.patch` files (e.g. GitHub PR `.patch`).
 */
object PatchParser {
    private const val MAX_PATCH_CHARS = 5 * 1024 * 1024 // 5 MB text limit
    private val mboxFromRegex = Regex("""^From [0-9a-fA-F]{7,40}\s+.*""")
    private val subjectPrefixRegex = Regex("""^\[[^\]]*PATCH[^\]]*]\s*""", RegexOption.IGNORE_CASE)

    fun parse(rawText: String, sourceFileName: String? = null): PatchParseResult {
        if (rawText.isBlank()) {
            return invalid("Paste patch text or choose a .patch / .diff file.")
        }
        if (rawText.length > MAX_PATCH_CHARS) {
            return invalid("Patch file is too large (max 5 MB).")
        }

        val normalized = rawText.replace("\r\n", "\n").replace("\r", "\n")
        val rawChunks = splitMboxChunks(normalized)
        val parsedChunks = mutableListOf<ParsedPatchChunk>()

        for (chunk in rawChunks) {
            val parsed = parseSingleChunk(chunk)
            if (parsed.error != null) {
                return invalid(parsed.error)
            }
            if (parsed.chunk != null) {
                parsedChunks.add(parsed.chunk)
            }
        }

        if (parsedChunks.isEmpty()) {
            return invalid("No unified diff hunks found. Expected a `diff --git` or `--- a/... +++ b/...` patch.")
        }

        val mergedFiles = mergeFileSummaries(parsedChunks.flatMap { it.files })
        if (mergedFiles.isEmpty()) {
            return invalid("Patch does not reference any valid files.")
        }

        val totalAdded = mergedFiles.sumOf { it.addedCount }
        val totalRemoved = mergedFiles.sumOf { it.removedCount }
        val hasBinary = mergedFiles.any { it.isBinary }

        val suggestedMessage = buildSuggestedCommitMessage(parsedChunks, sourceFileName)

        return PatchParseResult(
            patches = parsedChunks,
            files = mergedFiles,
            suggestedCommitMessage = suggestedMessage,
            totalAdded = totalAdded,
            totalRemoved = totalRemoved,
            hasBinaryPatch = hasBinary,
            errorMessage = null,
        )
    }

    /**
     * Validates a repo-relative path extracted from a patch header against traversal and `.git/` writes.
     */
    fun validateRelativePath(rawPath: String): String? {
        val cleaned = rawPath.trim().removeSurrounding("\"")
        if (cleaned.isEmpty() || cleaned == "/dev/null") return null
        if (cleaned.contains('\u0000')) return null
        if (cleaned.startsWith('/') || cleaned.startsWith('\\')) return null
        // Reject Windows drive letters like C:\foo or C:/foo
        if (cleaned.length >= 2 && cleaned[0].isLetter() && cleaned[1] == ':') return null

        val unix = cleaned.replace('\\', '/')
        val segments = unix.split('/')
        if (segments.any { it == ".." || it == "." || it.isEmpty() }) return null
        if (segments.first().equals(".git", ignoreCase = true)) return null
        return segments.joinToString("/")
    }

    private fun splitMboxChunks(normalizedText: String): List<String> {
        val lines = normalizedText.split('\n')
        val chunks = mutableListOf<MutableList<String>>()
        var current: MutableList<String>? = null
        var sawMboxHeader = false

        for (line in lines) {
            if (mboxFromRegex.matches(line)) {
                sawMboxHeader = true
                current = mutableListOf(line)
                chunks.add(current)
            } else {
                if (current == null) {
                    current = mutableListOf(line)
                    chunks.add(current)
                } else {
                    current.add(line)
                }
            }
        }

        return if (sawMboxHeader) {
            chunks.map { it.joinToString("\n") }.filter { it.isNotBlank() }
        } else {
            listOf(normalizedText)
        }
    }

    private data class SingleChunkResult(
        val chunk: ParsedPatchChunk? = null,
        val error: String? = null,
    )

    private fun parseSingleChunk(chunkText: String): SingleChunkResult {
        val lines = chunkText.split('\n')
        val subject = extractSubject(lines)
        val diffStartIndex = findDiffStartIndex(lines)
        if (diffStartIndex < 0) {
            // Skip stray empty/metadata-only mbox preamble if no diff inside
            return SingleChunkResult(chunk = null, error = null)
        }

        val bodyLines = lines.subList(diffStartIndex, lines.size)
        val preparedSections = mutableListOf<String>()
        val fileSummaries = mutableListOf<PatchFileSummary>()

        // Split into per-file sections
        val rawSections = mutableListOf<MutableList<String>>()
        var active: MutableList<String>? = null
        var i = 0
        while (i < bodyLines.size) {
            val line = bodyLines[i]
            if (line.startsWith("diff --git ")) {
                active = mutableListOf(line)
                rawSections.add(active)
            } else if (line.startsWith("--- ") && active == null) {
                val nextLine = bodyLines.getOrNull(i + 1)
                if (nextLine != null && nextLine.startsWith("+++ ")) {
                    active = mutableListOf(line)
                    rawSections.add(active)
                }
            } else if (line.startsWith("--- ") && active != null && !active.first().startsWith("diff --git ") && active.any { it.startsWith("@@ ") }) {
                // Start of next plain unified diff file section
                val nextLine = bodyLines.getOrNull(i + 1)
                if (nextLine != null && nextLine.startsWith("+++ ")) {
                    active = mutableListOf(line)
                    rawSections.add(active)
                } else {
                    active.add(line)
                }
            } else if (line == "-- " || line == "--") {
                // End of `git format-patch` email body / git version signature footer
                if (active != null && active.any { it.startsWith("@@ ") || it.startsWith("new file mode") || it.startsWith("deleted file mode") || it.startsWith("rename ") || it.startsWith("GIT binary patch") || it.startsWith("Binary files ") }) {
                    break
                } else {
                    active?.add(line)
                }
            } else {
                active?.add(line)
            }
            i++
        }

        for (sec in rawSections) {
            val trimmedSec = trimTrailingBlankLines(sec)
            if (trimmedSec.isEmpty()) continue
            val sectionParse = parseAndNormalizeSection(trimmedSec)
            if (sectionParse.error != null) {
                return SingleChunkResult(error = sectionParse.error)
            }
            if (sectionParse.summary != null && sectionParse.normalizedSection != null) {
                fileSummaries.add(sectionParse.summary)
                preparedSections.add(sectionParse.normalizedSection)
            }
        }

        if (fileSummaries.isEmpty() || preparedSections.isEmpty()) {
            return SingleChunkResult(chunk = null, error = null)
        }

        val combinedBody = preparedSections.joinToString("\n", postfix = "\n")
        return SingleChunkResult(
            chunk = ParsedPatchChunk(
                subject = subject,
                unifiedDiffBody = combinedBody,
                files = fileSummaries,
            ),
        )
    }

    private data class SectionParseResult(
        val summary: PatchFileSummary? = null,
        val normalizedSection: String? = null,
        val error: String? = null,
    )

    private fun parseAndNormalizeSection(section: List<String>): SectionParseResult {
        val first = section.first()
        val hasDiffGitHeader = first.startsWith("diff --git ")

        var oldPathRaw: String? = null
        var newPathRaw: String? = null
        var changeType = PatchFileChangeType.MODIFY
        var isBinary = false
        var added = 0
        var removed = 0
        var seenHunk = false
        var isNewDevNull = false
        var isOldDevNull = false

        if (hasDiffGitHeader) {
            val pair = parseDiffGitPaths(first)
            oldPathRaw = pair?.first
            newPathRaw = pair?.second
        }

        for (line in section) {
            when {
                !seenHunk && line.startsWith("new file mode") -> changeType = PatchFileChangeType.ADD
                !seenHunk && line.startsWith("deleted file mode") -> changeType = PatchFileChangeType.DELETE
                !seenHunk && line.startsWith("rename from ") -> {
                    changeType = PatchFileChangeType.RENAME
                    oldPathRaw = line.removePrefix("rename from ").trim()
                }
                !seenHunk && line.startsWith("rename to ") -> {
                    changeType = PatchFileChangeType.RENAME
                    newPathRaw = line.removePrefix("rename to ").trim()
                }
                !seenHunk && (line.startsWith("Binary files ") || line.startsWith("GIT binary patch")) -> {
                    isBinary = true
                }
                !seenHunk && line.startsWith("--- ") -> {
                    val p = stripDiffPathPrefix(line.removePrefix("--- ").trim().substringBefore('\t'))
                    if (p == "/dev/null") {
                        isOldDevNull = true
                        changeType = PatchFileChangeType.ADD
                    } else {
                        oldPathRaw = p
                    }
                }
                !seenHunk && line.startsWith("+++ ") -> {
                    val p = stripDiffPathPrefix(line.removePrefix("+++ ").trim().substringBefore('\t'))
                    if (p == "/dev/null") {
                        isNewDevNull = true
                        changeType = PatchFileChangeType.DELETE
                    } else {
                        newPathRaw = p
                    }
                }
                line.startsWith("@@ ") -> seenHunk = true
                seenHunk && line.startsWith("+") -> added++
                seenHunk && line.startsWith("-") -> removed++
            }
        }

        val validatedOld = oldPathRaw?.takeIf { it != "/dev/null" }?.let { raw ->
            validateRelativePath(raw) ?: return SectionParseResult(error = "Unsafe path in patch: $raw")
        }
        val validatedNew = newPathRaw?.takeIf { it != "/dev/null" }?.let { raw ->
            validateRelativePath(raw) ?: return SectionParseResult(error = "Unsafe path in patch: $raw")
        }

        val targetPath = when {
            changeType == PatchFileChangeType.DELETE || isNewDevNull -> validatedOld ?: validatedNew
            else -> validatedNew ?: validatedOld
        } ?: return SectionParseResult(error = "Patch section is missing a valid target file path.")

        val effectiveOldPath = when {
            changeType == PatchFileChangeType.ADD || isOldDevNull -> targetPath
            else -> validatedOld ?: targetPath
        }

        // Synthesize `diff --git` header for plain unified diffs so JGit ApplyCommand parses them cleanly
        val normalizedSection = if (hasDiffGitHeader) {
            section.joinToString("\n")
        } else {
            val header = "diff --git a/$effectiveOldPath b/$targetPath"
            val body = section.map { l ->
                when {
                    l.startsWith("--- ") && !l.startsWith("--- /dev/null") -> {
                        val raw = stripDiffPathPrefix(l.removePrefix("--- ").trim().substringBefore('\t'))
                        "--- a/$raw"
                    }
                    l.startsWith("+++ ") && !l.startsWith("+++ /dev/null") -> {
                        val raw = stripDiffPathPrefix(l.removePrefix("+++ ").trim().substringBefore('\t'))
                        "+++ b/$raw"
                    }
                    else -> l
                }
            }
            (listOf(header) + body).joinToString("\n")
        }

        return SectionParseResult(
            summary = PatchFileSummary(
                path = targetPath,
                oldPath = effectiveOldPath,
                changeType = changeType,
                addedCount = added,
                removedCount = removed,
                isBinary = isBinary,
            ),
            normalizedSection = normalizedSection,
        )
    }

    private fun parseDiffGitPaths(headerLine: String): Pair<String, String>? {
        val rest = headerLine.removePrefix("diff --git ").trim()
        // Handle quoted paths: "a/foo bar" "b/foo bar"
        if (rest.startsWith("\"a/")) {
            val firstClose = rest.indexOf("\" ", startIndex = 3)
            if (firstClose > 0) {
                val oldP = rest.substring(3, firstClose)
                val secondPart = rest.substring(firstClose + 2).trim()
                val newP = secondPart.removeSurrounding("\"").removePrefix("b/")
                return oldP to newP
            }
        }
        val marker = " b/"
        val idx = rest.lastIndexOf(marker)
        if (rest.startsWith("a/") && idx > 2) {
            val oldP = rest.substring(2, idx).trim()
            val newP = rest.substring(idx + marker.length).trim()
            return oldP to newP
        }
        return null
    }

    private fun stripDiffPathPrefix(path: String): String {
        val unquoted = path.removeSurrounding("\"")
        return when {
            unquoted == "/dev/null" -> unquoted
            unquoted.startsWith("a/") -> unquoted.removePrefix("a/")
            unquoted.startsWith("b/") -> unquoted.removePrefix("b/")
            else -> unquoted
        }
    }

    private fun extractSubject(lines: List<String>): String? {
        val sb = StringBuilder()
        var capturing = false
        for (line in lines) {
            if (line.startsWith("diff --git ") || line.startsWith("--- ")) break
            if (!capturing) {
                if (line.startsWith("Subject:", ignoreCase = true)) {
                    sb.append(line.substringAfter(':').trim())
                    capturing = true
                }
            } else {
                if (line.startsWith(' ') || line.startsWith('\t')) {
                    sb.append(' ').append(line.trim())
                } else {
                    break
                }
            }
        }
        val raw = sb.toString().trim()
        if (raw.isEmpty()) return null
        return raw.replace(subjectPrefixRegex, "").trim().ifEmpty { null }
    }

    private fun findDiffStartIndex(lines: List<String>): Int {
        for (i in lines.indices) {
            val line = lines[i]
            if (line.startsWith("diff --git ")) return i
            if (line.startsWith("--- ") && lines.getOrNull(i + 1)?.startsWith("+++ ") == true) return i
        }
        return -1
    }

    private fun trimTrailingBlankLines(lines: List<String>): List<String> {
        var end = lines.size
        while (end > 0 && lines[end - 1].isEmpty()) {
            end--
        }
        return lines.subList(0, end)
    }

    private fun mergeFileSummaries(files: List<PatchFileSummary>): List<PatchFileSummary> {
        val map = LinkedHashMap<String, PatchFileSummary>()
        for (f in files) {
            val existing = map[f.path]
            if (existing == null) {
                map[f.path] = f
            } else {
                map[f.path] = existing.copy(
                    addedCount = existing.addedCount + f.addedCount,
                    removedCount = existing.removedCount + f.removedCount,
                    isBinary = existing.isBinary || f.isBinary,
                )
            }
        }
        return map.values.toList()
    }

    private fun buildSuggestedCommitMessage(
        chunks: List<ParsedPatchChunk>,
        sourceFileName: String?,
    ): String {
        val subjects = chunks.mapNotNull { it.subject?.takeIf(String::isNotBlank) }
        if (subjects.size == 1 && chunks.size == 1) {
            return subjects.first()
        }
        val cleanName = sourceFileName?.trim()?.takeIf { it.isNotEmpty() }
        if (chunks.size > 1) {
            return if (cleanName != null) {
                "Apply ${chunks.size} patches from $cleanName"
            } else {
                "Apply ${chunks.size} patches"
            }
        }
        if (cleanName != null) {
            return "Apply patch $cleanName"
        }
        return "Apply patch"
    }

    private fun invalid(message: String): PatchParseResult = PatchParseResult(
        patches = emptyList(),
        files = emptyList(),
        suggestedCommitMessage = "",
        totalAdded = 0,
        totalRemoved = 0,
        hasBinaryPatch = false,
        errorMessage = message,
    )
}
