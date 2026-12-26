package com.example.data.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import com.example.BuildConfig
import com.example.core.common.SecurityUtils
import com.example.core.security.CredentialVault
import com.squareup.moshi.Json
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.util.concurrent.TimeUnit

data class GitHubReleaseAssetDto(
    val name: String,
    @Json(name = "browser_download_url") val browserDownloadUrl: String,
    val url: String,
    val size: Long = 0L,
    @Json(name = "content_type") val contentType: String? = null,
)

data class GitHubReleaseDto(
    @Json(name = "tag_name") val tagName: String,
    val name: String? = null,
    val body: String? = null,
    @Json(name = "html_url") val htmlUrl: String = "",
    @Json(name = "published_at") val publishedAt: String? = null,
    val prerelease: Boolean = false,
    val draft: Boolean = false,
    val assets: List<GitHubReleaseAssetDto> = emptyList(),
)

data class UpdateReleaseInfo(
    val tagName: String,
    val versionName: String,
    val releaseTitle: String,
    val releaseNotes: String,
    val htmlUrl: String,
    val publishedAtIso: String,
    val apkFileName: String,
    val apkDownloadUrl: String,
    val apkApiAssetUrl: String,
    val apkSizeBytes: Long,
)

sealed class AppUpdateState {
    data object Idle : AppUpdateState()
    data object Checking : AppUpdateState()
    data class NotConfigured(val currentVersion: String) : AppUpdateState()
    data class UpToDate(val currentVersion: String, val checkedAtMs: Long) : AppUpdateState()
    data class UpdateAvailable(val release: UpdateReleaseInfo, val checkedAtMs: Long) : AppUpdateState()
    data class Downloading(
        val release: UpdateReleaseInfo,
        val bytesRead: Long,
        val totalBytes: Long,
        val fraction: Float?,
    ) : AppUpdateState()
    data class ReadyToInstall(
        val release: UpdateReleaseInfo,
        val apkFile: File,
        val needsPermission: Boolean = false,
    ) : AppUpdateState()
    data class Error(val message: String, val lastRelease: UpdateReleaseInfo? = null) : AppUpdateState()
}

class AppUpdateManager(
    private val context: Context,
    private val vault: CredentialVault,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var downloadJob: Job? = null

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    private val moshi = Moshi.Builder()
        .add(KotlinJsonAdapterFactory())
        .build()

    private val _state = MutableStateFlow<AppUpdateState>(AppUpdateState.Idle)
    val state: StateFlow<AppUpdateState> = _state.asStateFlow()

    val currentVersionName: String get() = BuildConfig.VERSION_NAME

    private val updatesDir: File
        get() = File(context.cacheDir, "updates").apply { mkdirs() }

    /**
     * Resolves the active GitHub repository (`owner/repo`) from Settings override or CI-embedded BuildConfig.
     */
    fun resolveUpdateRepo(overrideValue: String): String {
        val candidate = overrideValue.trim().ifBlank { BuildConfig.GITHUB_UPDATE_REPO.trim() }
        return sanitizeRepoSlug(candidate) ?: ""
    }

    fun sanitizeRepoSlug(raw: String): String? {
        val cleaned = raw.trim()
            .removePrefix("https://github.com/")
            .removePrefix("http://github.com/")
            .removeSuffix(".git")
            .trim('/')
        val match = Regex("^[A-Za-z0-9._-]+/[A-Za-z0-9._-]+$").matches(cleaned)
        return if (match) cleaned else null
    }

    suspend fun checkForUpdates(
        repoOverride: String,
        credId: String?,
        manual: Boolean = false,
    ) = withContext(Dispatchers.IO) {
        val currentState = _state.value
        if (currentState is AppUpdateState.Downloading || currentState is AppUpdateState.ReadyToInstall) {
            return@withContext // Don't clobber an active download or ready APK
        }
        val repoSlug = resolveUpdateRepo(repoOverride)
        if (repoSlug.isBlank()) {
            if (manual) {
                _state.value = AppUpdateState.NotConfigured(currentVersionName)
            }
            return@withContext
        }

        if (manual || currentState !is AppUpdateState.UpdateAvailable) {
            _state.value = AppUpdateState.Checking
        }

        try {
            val token = credId?.takeIf { it.isNotBlank() }?.let { vault.getToken(it) }
            val reqBuilder = Request.Builder()
                .url("https://api.github.com/repos/$repoSlug/releases/latest")
                .header("Accept", "application/vnd.github+json")
                .header("User-Agent", "PocketGit-Android/$currentVersionName")
            if (!token.isNullOrBlank()) {
                reqBuilder.header("Authorization", "Bearer $token")
            }

            client.newCall(reqBuilder.build()).execute().use { resp ->
                when (resp.code) {
                    404 -> {
                        if (manual) {
                            _state.value = AppUpdateState.Error("No published release found for $repoSlug (or repo is private).")
                        } else {
                            _state.value = AppUpdateState.UpToDate(currentVersionName, System.currentTimeMillis())
                        }
                        return@withContext
                    }
                    401, 403 -> {
                        _state.value = AppUpdateState.Error(
                            if (token.isNullOrBlank()) "GitHub API rate limit or private repo — attach a PAT in Settings."
                            else "Update token rejected (HTTP ${resp.code}).",
                        )
                        return@withContext
                    }
                }
                if (!resp.isSuccessful) {
                    if (manual) {
                        _state.value = AppUpdateState.Error("Failed to check updates (HTTP ${resp.code}).")
                    }
                    return@withContext
                }

                val body = resp.body?.string().orEmpty()
                val dto = moshi.adapter(GitHubReleaseDto::class.java).fromJson(body)
                if (dto == null || dto.draft) {
                    _state.value = AppUpdateState.UpToDate(currentVersionName, System.currentTimeMillis())
                    return@withContext
                }

                val apkAsset = dto.assets
                    .filter { it.name.endsWith(".apk", ignoreCase = true) }
                    .sortedByDescending {
                        when {
                            it.name.contains("release", ignoreCase = true) -> 2
                            it.name.contains("pocketgit", ignoreCase = true) -> 1
                            else -> 0
                        }
                    }
                    .firstOrNull()

                val cleanRemote = dto.tagName.trim().removePrefix("v").removePrefix("V")
                if (isNewerVersion(cleanRemote, currentVersionName) && apkAsset != null) {
                    val info = UpdateReleaseInfo(
                        tagName = dto.tagName,
                        versionName = cleanRemote,
                        releaseTitle = dto.name?.takeIf { it.isNotBlank() } ?: "PocketGit ${dto.tagName}",
                        releaseNotes = dto.body?.takeIf { it.isNotBlank() } ?: "Bug fixes and improvements.",
                        htmlUrl = dto.htmlUrl,
                        publishedAtIso = dto.publishedAt.orEmpty().take(10),
                        apkFileName = apkAsset.name,
                        apkDownloadUrl = apkAsset.browserDownloadUrl,
                        apkApiAssetUrl = apkAsset.url,
                        apkSizeBytes = apkAsset.size,
                    )
                    // Check if already downloaded cleanly on disk
                    val existingApk = safeTargetApkFile(apkAsset.name, dto.tagName)
                    if (existingApk != null && existingApk.exists() && apkAsset.size > 0L && existingApk.length() == apkAsset.size) {
                        _state.value = AppUpdateState.ReadyToInstall(
                            release = info,
                            apkFile = existingApk,
                            needsPermission = !canInstallPackages(),
                        )
                    } else {
                        _state.value = AppUpdateState.UpdateAvailable(info, System.currentTimeMillis())
                    }
                } else {
                    _state.value = AppUpdateState.UpToDate(currentVersionName, System.currentTimeMillis())
                }
            }
        } catch (t: Throwable) {
            if (manual) {
                _state.value = AppUpdateState.Error(SecurityUtils.scrubTokens(t.message ?: "Unable to reach GitHub Releases."))
            }
        }
    }

    fun startDownload(release: UpdateReleaseInfo, credId: String?) {
        downloadJob?.cancel()
        downloadJob = scope.launch {
            val targetFile = safeTargetApkFile(release.apkFileName, release.tagName)
            if (targetFile == null) {
                _state.value = AppUpdateState.Error("Invalid update file name.", release)
                return@launch
            }
            val token = credId?.takeIf { it.isNotBlank() }?.let { vault.getToken(it) }
            val useApiUrl = !token.isNullOrBlank() && release.apkApiAssetUrl.startsWith("https://")
            val rawUrl = if (useApiUrl) release.apkApiAssetUrl else release.apkDownloadUrl

            if (!isAllowedGitHubDownloadUrl(rawUrl)) {
                _state.value = AppUpdateState.Error("Blocked non-GitHub or insecure update URL.", release)
                return@launch
            }

            // Clean old cached APKs to keep storage tidy
            updatesDir.listFiles()?.forEach { old ->
                if (old.name != targetFile.name && old.name.endsWith(".apk")) old.delete()
            }
            val tempFile = File(updatesDir, "${targetFile.name}.part")
            if (tempFile.exists()) tempFile.delete()

            _state.value = AppUpdateState.Downloading(release, 0L, release.apkSizeBytes, 0f)

            try {
                val reqBuilder = Request.Builder()
                    .url(rawUrl)
                    .header("User-Agent", "PocketGit-Android/$currentVersionName")
                if (useApiUrl) {
                    reqBuilder.header("Authorization", "Bearer $token")
                    reqBuilder.header("Accept", "application/octet-stream")
                }

                client.newCall(reqBuilder.build()).execute().use { resp ->
                    if (!resp.isSuccessful) {
                        _state.value = AppUpdateState.Error("Download failed (HTTP ${resp.code}).", release)
                        return@launch
                    }
                    val body = resp.body ?: run {
                        _state.value = AppUpdateState.Error("Empty APK download response.", release)
                        return@launch
                    }
                    val total = if (body.contentLength() > 0L) body.contentLength() else release.apkSizeBytes
                    var readTotal = 0L
                    var lastEmit = 0L

                    body.byteStream().use { input ->
                        tempFile.outputStream().use { output ->
                            val buffer = ByteArray(16 * 1024)
                            while (isActive) {
                                val read = input.read(buffer)
                                if (read <= 0) break
                                output.write(buffer, 0, read)
                                readTotal += read
                                val now = System.currentTimeMillis()
                                if (now - lastEmit >= 120L || (total > 0 && readTotal >= total)) {
                                    lastEmit = now
                                    val fraction = if (total > 0L) {
                                        (readTotal.toFloat() / total.toFloat()).coerceIn(0f, 1f)
                                    } else null
                                    _state.value = AppUpdateState.Downloading(release, readTotal, total, fraction)
                                }
                            }
                        }
                    }

                    if (!isActive) {
                        tempFile.delete()
                        _state.value = AppUpdateState.UpdateAvailable(release, System.currentTimeMillis())
                        return@launch
                    }

                    if (targetFile.exists()) targetFile.delete()
                    if (!tempFile.renameTo(targetFile)) {
                        tempFile.copyTo(targetFile, overwrite = true)
                        tempFile.delete()
                    }
                    _state.value = AppUpdateState.ReadyToInstall(
                        release = release,
                        apkFile = targetFile,
                        needsPermission = !canInstallPackages(),
                    )
                }
            } catch (t: Throwable) {
                tempFile.delete()
                if (isActive) {
                    _state.value = AppUpdateState.Error(
                        SecurityUtils.scrubTokens(t.message ?: "APK download failed."),
                        release,
                    )
                } else {
                    _state.value = AppUpdateState.UpdateAvailable(release, System.currentTimeMillis())
                }
            }
        }
    }

    fun cancelDownload() {
        downloadJob?.cancel()
        val cur = _state.value
        if (cur is AppUpdateState.Downloading) {
            _state.value = AppUpdateState.UpdateAvailable(cur.release, System.currentTimeMillis())
        }
    }

    fun canInstallPackages(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.packageManager.canRequestPackageInstalls()
        } else {
            true
        }
    }

    fun refreshInstallPermissionState() {
        val cur = _state.value
        if (cur is AppUpdateState.ReadyToInstall) {
            _state.value = cur.copy(needsPermission = !canInstallPackages())
        }
    }

    fun openInstallUnknownAppsSettings(): Intent {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${context.packageName}"),
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        } else {
            Intent(Settings.ACTION_SECURITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    /**
     * Triggers Android's native package installer for a downloaded APK inside cacheDir/updates/.
     * Returns false if unknown-sources permission must be granted first.
     */
    fun launchApkInstaller(apkFile: File): Boolean {
        val baseCanonical = updatesDir.canonicalFile
        val targetCanonical = apkFile.canonicalFile
        val prefix = baseCanonical.path.let { if (it.endsWith(File.separator)) it else it + File.separator }
        if (!targetCanonical.path.startsWith(prefix) || !targetCanonical.exists()) {
            _state.value = AppUpdateState.Error("Update file missing or invalid path.")
            return false
        }
        if (!canInstallPackages()) {
            refreshInstallPermissionState()
            return false
        }
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            targetCanonical,
        )
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
        return true
    }

    fun clearError() {
        val cur = _state.value
        if (cur is AppUpdateState.Error) {
            _state.value = if (cur.lastRelease != null) {
                AppUpdateState.UpdateAvailable(cur.lastRelease, System.currentTimeMillis())
            } else {
                AppUpdateState.Idle
            }
        }
    }

    private fun safeTargetApkFile(assetName: String, tagName: String): File? {
        val safeBase = "${tagName}_${assetName}".replace(Regex("[^A-Za-z0-9._-]"), "_")
        if (!safeBase.endsWith(".apk", ignoreCase = true) || safeBase.contains("..")) return null
        val target = File(updatesDir, safeBase).canonicalFile
        val base = updatesDir.canonicalFile
        val prefix = base.path.let { if (it.endsWith(File.separator)) it else it + File.separator }
        return if (target.path.startsWith(prefix)) target else null
    }

    private fun isAllowedGitHubDownloadUrl(rawUrl: String): Boolean {
        return try {
            val uri = Uri.parse(rawUrl)
            if (!uri.scheme.equals("https", ignoreCase = true)) return false
            val host = uri.host?.lowercase() ?: return false
            host == "github.com" ||
                host == "api.github.com" ||
                host.endsWith(".githubusercontent.com") ||
                host.endsWith(".github.com")
        } catch (_: Exception) {
            false
        }
    }

    companion object {
        /**
         * Semver comparison supporting tags like "1.0", "v1.2.3", "1.2.3-beta1".
         */
        fun isNewerVersion(remote: String, local: String): Boolean {
            val rCore = remote.trim().removePrefix("v").removePrefix("V").substringBefore('-')
            val lCore = local.trim().removePrefix("v").removePrefix("V").substringBefore('-')
            val rParts = rCore.split('.').map { it.toIntOrNull() ?: 0 }
            val lParts = lCore.split('.').map { it.toIntOrNull() ?: 0 }
            val maxLen = maxOf(rParts.size, lParts.size)
            for (i in 0 until maxLen) {
                val rv = rParts.getOrElse(i) { 0 }
                val lv = lParts.getOrElse(i) { 0 }
                if (rv > lv) return true
                if (rv < lv) return false
            }
            return false
        }
    }
}
