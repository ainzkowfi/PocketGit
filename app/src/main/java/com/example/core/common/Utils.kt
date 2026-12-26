package com.example.core.common

import java.io.File
import java.net.URI
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object TimeFormatter {
    fun relative(epochMs: Long): String {
        if (epochMs <= 0L) return "Never"
        val now = System.currentTimeMillis()
        val diff = (now - epochMs).coerceAtLeast(0L)
        val sec = diff / 1000L
        val min = sec / 60L
        val hour = min / 60L
        val day = hour / 24L
        return when {
            sec < 10L -> "just now"
            sec < 60L -> "${sec}s ago"
            min < 60L -> "${min}m ago"
            hour < 24L -> "${hour}h ago"
            day == 1L -> "Yesterday"
            day < 30L -> "${day}d ago"
            else -> SimpleDateFormat("MMM d, yyyy", Locale.getDefault()).format(Date(epochMs))
        }
    }

    fun shortDate(epochMs: Long): String =
        SimpleDateFormat("MMM d, HH:mm", Locale.getDefault()).format(Date(epochMs))

    fun formatBytes(bytes: Long): String = when {
        bytes < 1024L -> "$bytes B"
        bytes < 1024L * 1024L -> String.format(Locale.getDefault(), "%.1f KB", bytes / 1024f)
        bytes < 1024L * 1024L * 1024L -> String.format(Locale.getDefault(), "%.1f MB", bytes / (1024f * 1024f))
        else -> String.format(Locale.getDefault(), "%.2f GB", bytes / (1024f * 1024f * 1024f))
    }
}

object SecurityUtils {
    private val tokenPatterns = listOf(
        Regex("gh[pousr]_[A-Za-z0-9_]{12,}"),
        Regex("github_pat_[A-Za-z0-9_]{16,}"),
        Regex("glpat-[A-Za-z0-9_\\-]{12,}"),
        Regex("https://[^/\\s:@]+:[^/\\s@]+@"),
        Regex("https://[^/\\s@]+@"),
    )

    fun scrubTokens(input: String?): String {
        if (input.isNullOrBlank()) return ""
        var out: String = input
        for (regex in tokenPatterns) {
            val replacement = if (regex.pattern.startsWith("https://")) "https://[redacted]@" else "[redacted-token]"
            out = out.replace(regex, replacement)
        }
        return out
    }

    fun maskToken(token: String): String {
        val trimmed = token.trim()
        if (trimmed.length <= 8) return "••••"
        val prefix = trimmed.take(4)
        val suffix = trimmed.takeLast(4)
        return "${prefix}••••••$suffix"
    }

    /**
     * Validates that a remote repository URL uses HTTPS and contains no embedded credentials.
     * Returns null if invalid.
     */
    fun validateHttpsRepoUrl(raw: String): String? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return null
        return try {
            val uri = URI(trimmed)
            if (!uri.scheme.equals("https", ignoreCase = true)) return null
            if (uri.host.isNullOrBlank()) return null
            if (!uri.userInfo.isNullOrBlank()) return null // Reject embedded tokens/passwords
            trimmed
        } catch (_: Exception) {
            null
        }
    }

    fun extractHost(url: String): String? = try {
        URI(url.trim()).host?.lowercase(Locale.ROOT)
    } catch (_: Exception) {
        null
    }

    fun extractRepoName(url: String): String {
        val clean = url.trim().trimEnd('/').removeSuffix(".git")
        val tail = clean.substringAfterLast('/', "").trim()
        return tail.ifEmpty { "repository" }
    }

    /**
     * Strictly confines relative paths inside [baseDir] and unconditionally blocks .git/ access.
     */
    fun resolveSafeRepoFile(baseDir: File, relativePath: String): File? {
        val normalizedRel = relativePath.replace('\\', '/').trimStart('/')
        if (normalizedRel.isEmpty()) return null
        val segments = normalizedRel.split('/')
        if (segments.any { it.isEmpty() || it == "." || it == ".." || it.equals(".git", ignoreCase = true) }) {
            return null
        }
        val baseCanonical = baseDir.canonicalFile
        val target = File(baseCanonical, normalizedRel).canonicalFile
        val prefix = baseCanonical.path.let { if (it.endsWith(File.separator)) it else it + File.separator }
        return if (target.path.startsWith(prefix)) target else null
    }

    fun isInsideGitDir(relativePath: String): Boolean {
        val norm = relativePath.replace('\\', '/').trimStart('/')
        return norm == ".git" || norm.startsWith(".git/") || norm.contains("/.git/")
    }

    fun sha256Hex(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buf = ByteArray(8192)
            while (true) {
                val read = input.read(buf)
                if (read <= 0) break
                digest.update(buf, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    fun sha256Hex(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256")
        return digest.digest(bytes).joinToString("") { "%02x".format(it) }
    }
}
