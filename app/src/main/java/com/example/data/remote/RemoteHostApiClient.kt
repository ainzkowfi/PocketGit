package com.example.data.remote

import com.example.core.common.SecurityUtils
import com.example.core.security.RemoteProviderType
import com.example.domain.model.GitError
import com.example.domain.model.GitResult
import com.example.domain.model.MergeMethod
import com.example.domain.model.PullRequestFileChange
import com.example.domain.model.PullRequestItem
import com.example.domain.model.PullRequestState
import com.example.domain.model.RemoteRepoItem
import com.squareup.moshi.Json
import com.squareup.moshi.Moshi
import com.squareup.moshi.Types
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

data class GitHubOwnerDto(
    @Json(name = "avatar_url") val avatarUrl: String? = null,
)

data class GitHubRepoDto(
    val id: Long,
    val name: String,
    @Json(name = "full_name") val fullName: String,
    @Json(name = "clone_url") val cloneUrl: String,
    val description: String? = null,
    @Json(name = "default_branch") val defaultBranch: String? = "main",
    val language: String? = null,
    @Json(name = "stargazers_count") val stars: Int = 0,
    @Json(name = "private") val isPrivate: Boolean = false,
    @Json(name = "updated_at") val updatedAt: String? = "",
    val owner: GitHubOwnerDto? = null,
)

data class GitHubUserDto(
    val login: String,
    val name: String? = null,
)

data class GitLabProjectDto(
    val id: Long,
    val name: String,
    @Json(name = "path_with_namespace") val pathWithNamespace: String,
    @Json(name = "http_url_to_repo") val httpUrlToRepo: String,
    val description: String? = null,
    @Json(name = "default_branch") val defaultBranch: String? = "main",
    @Json(name = "star_count") val stars: Int = 0,
    val visibility: String? = "private",
    @Json(name = "last_activity_at") val lastActivityAt: String? = "",
    @Json(name = "avatar_url") val avatarUrl: String? = null,
)

data class GitLabUserDto(
    val username: String,
    val name: String? = null,
)

data class GitHubPrRefDto(
    val ref: String = "",
    val sha: String = "",
)

data class GitHubPrUserDto(
    val login: String = "",
)

data class GitHubPullDto(
    val number: Int,
    val title: String = "",
    val body: String? = null,
    val state: String = "open",
    val draft: Boolean = false,
    @Json(name = "created_at") val createdAt: String = "",
    @Json(name = "merged_at") val mergedAt: String? = null,
    @Json(name = "closed_at") val closedAt: String? = null,
    @Json(name = "html_url") val htmlUrl: String = "",
    val head: GitHubPrRefDto = GitHubPrRefDto(),
    val base: GitHubPrRefDto = GitHubPrRefDto(),
    val user: GitHubPrUserDto? = null,
)

data class GitHubPrFileDto(
    val filename: String = "",
    val status: String = "modified",
    val additions: Int = 0,
    val deletions: Int = 0,
)

data class GitLabMrAuthorDto(
    val username: String = "",
)

data class GitLabMrDto(
    val iid: Int,
    val title: String = "",
    val description: String? = null,
    val state: String = "opened",
    val draft: Boolean = false,
    @Json(name = "work_in_progress") val workInProgress: Boolean = false,
    @Json(name = "source_branch") val sourceBranch: String = "",
    @Json(name = "target_branch") val targetBranch: String = "",
    val sha: String? = null,
    @Json(name = "created_at") val createdAt: String = "",
    @Json(name = "merged_at") val mergedAt: String? = null,
    @Json(name = "closed_at") val closedAt: String? = null,
    @Json(name = "web_url") val webUrl: String = "",
    val author: GitLabMrAuthorDto? = null,
)

data class GitLabMrChangeItemDto(
    @Json(name = "old_path") val oldPath: String = "",
    @Json(name = "new_path") val newPath: String = "",
    @Json(name = "new_file") val newFile: Boolean = false,
    @Json(name = "deleted_file") val deletedFile: Boolean = false,
    @Json(name = "renamed_file") val renamedFile: Boolean = false,
)

data class GitLabMrChangesResponseDto(
    val changes: List<GitLabMrChangeItemDto> = emptyList(),
)

data class RepoCoordinate(
    val host: String,
    val pathSlug: String, // e.g. owner/repo or group/subgroup/project
    val providerHint: RemoteProviderType,
)

class RemoteHostApiClient {
    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .build()

    private val moshi = Moshi.Builder()
        .add(KotlinJsonAdapterFactory())
        .build()

    suspend fun verifyToken(
        provider: RemoteProviderType,
        host: String,
        token: String,
    ): GitResult<String> = withContext(Dispatchers.IO) {
        try {
            val cleanHost = host.trim().lowercase().ifEmpty { provider.defaultHost }
            val cleanToken = token.trim()
            if (cleanToken.isEmpty()) {
                return@withContext GitResult.Failure(GitError.AuthFailed("Please paste a valid token."))
            }
            when (provider) {
                RemoteProviderType.GITHUB -> {
                    val base = if (cleanHost == "github.com") "https://api.github.com" else "https://$cleanHost/api/v3"
                    val req = Request.Builder()
                        .url("$base/user")
                        .header("Authorization", "Bearer $cleanToken")
                        .header("Accept", "application/vnd.github+json")
                        .header("User-Agent", "PocketGit-Android")
                        .build()
                    client.newCall(req).execute().use { resp ->
                        if (resp.code == 401 || resp.code == 403) {
                            return@withContext GitResult.Failure(GitError.AuthFailed("Invalid or expired GitHub token (HTTP ${resp.code})."))
                        }
                        if (!resp.isSuccessful) {
                            return@withContext GitResult.Failure(GitError.Network("GitHub returned HTTP ${resp.code}."))
                        }
                        val body = resp.body?.string().orEmpty()
                        val user = moshi.adapter(GitHubUserDto::class.java).fromJson(body)
                        GitResult.Success(user?.login ?: "Connected")
                    }
                }
                RemoteProviderType.GITLAB -> {
                    val base = "https://$cleanHost/api/v4"
                    val req = Request.Builder()
                        .url("$base/user")
                        .header("PRIVATE-TOKEN", cleanToken)
                        .header("User-Agent", "PocketGit-Android")
                        .build()
                    client.newCall(req).execute().use { resp ->
                        if (resp.code == 401 || resp.code == 403) {
                            return@withContext GitResult.Failure(GitError.AuthFailed("Invalid or expired GitLab token (HTTP ${resp.code})."))
                        }
                        if (!resp.isSuccessful) {
                            return@withContext GitResult.Failure(GitError.Network("GitLab returned HTTP ${resp.code}."))
                        }
                        val body = resp.body?.string().orEmpty()
                        val user = moshi.adapter(GitLabUserDto::class.java).fromJson(body)
                        GitResult.Success(user?.username ?: "Connected")
                    }
                }
                RemoteProviderType.GENERIC -> GitResult.Success("Saved for HTTPS Git")
            }
        } catch (t: Throwable) {
            GitResult.Failure(GitError.Network(SecurityUtils.scrubTokens(t.message ?: "Connection failed.")))
        }
    }

    suspend fun fetchRepositories(
        provider: RemoteProviderType,
        host: String,
        token: String,
        searchQuery: String = "",
        visibilityFilter: String = "all", // all | private | public | starred
        page: Int = 1,
    ): GitResult<List<RemoteRepoItem>> = withContext(Dispatchers.IO) {
        try {
            val cleanHost = host.trim().lowercase().ifEmpty { provider.defaultHost }
            val cleanToken = token.trim()
            if (cleanHost.isEmpty()) {
                return@withContext GitResult.Failure(GitError.Validation("Enter a valid host name (e.g. github.com or gitlab.com)."))
            }
            when (provider) {
                RemoteProviderType.GITHUB -> fetchGitHubRepos(cleanHost, cleanToken, searchQuery, visibilityFilter, page)
                RemoteProviderType.GITLAB -> fetchGitLabRepos(cleanHost, cleanToken, searchQuery, visibilityFilter, page)
                RemoteProviderType.GENERIC -> GitResult.Failure(
                    GitError.Validation("Repo browsing is supported for GitHub and GitLab accounts."),
                )
            }
        } catch (t: Throwable) {
            GitResult.Failure(GitError.Network(SecurityUtils.scrubTokens(t.message ?: "Failed to load repositories.")))
        }
    }

    private fun fetchGitHubRepos(
        host: String,
        token: String,
        searchQuery: String,
        visibilityFilter: String,
        page: Int,
    ): GitResult<List<RemoteRepoItem>> {
        val base = if (host == "github.com") "https://api.github.com" else "https://$host/api/v3"
        val path = if (visibilityFilter == "starred") "/user/starred" else "/user/repos"
        val urlBuilder = ("$base$path").toHttpUrlOrNull()?.newBuilder()
            ?: return GitResult.Failure(GitError.Validation("Invalid GitHub host."))
        urlBuilder.addQueryParameter("per_page", "50")
        urlBuilder.addQueryParameter("page", page.toString())
        if (visibilityFilter != "starred") {
            urlBuilder.addQueryParameter("sort", "updated")
            if (visibilityFilter == "private" || visibilityFilter == "public") {
                urlBuilder.addQueryParameter("visibility", visibilityFilter)
            }
        }
        val req = Request.Builder()
            .url(urlBuilder.build())
            .header("Authorization", "Bearer $token")
            .header("Accept", "application/vnd.github+json")
            .header("User-Agent", "PocketGit-Android")
            .build()

        client.newCall(req).execute().use { resp ->
            if (resp.code == 401 || resp.code == 403) {
                return GitResult.Failure(GitError.AuthFailed("GitHub authentication failed (HTTP ${resp.code})."))
            }
            if (!resp.isSuccessful) {
                return GitResult.Failure(GitError.Network("GitHub returned HTTP ${resp.code}."))
            }
            val body = resp.body?.string().orEmpty()
            val type = Types.newParameterizedType(List::class.java, GitHubRepoDto::class.java)
            val dtos = moshi.adapter<List<GitHubRepoDto>>(type).fromJson(body).orEmpty()
            val q = searchQuery.trim().lowercase()
            val mapped = dtos
                .filter { dto ->
                    q.isEmpty() || dto.fullName.lowercase().contains(q) || (dto.description?.lowercase()?.contains(q) == true)
                }
                .map { dto ->
                    RemoteRepoItem(
                        id = dto.id.toString(),
                        name = dto.name,
                        fullName = dto.fullName,
                        cloneUrl = dto.cloneUrl,
                        description = dto.description.orEmpty(),
                        defaultBranch = dto.defaultBranch.orEmpty().ifBlank { "main" },
                        language = dto.language,
                        stars = dto.stars,
                        isPrivate = dto.isPrivate,
                        updatedAtIso = dto.updatedAt.orEmpty(),
                        ownerAvatarUrl = dto.owner?.avatarUrl,
                    )
                }
            return GitResult.Success(mapped)
        }
    }

    private fun fetchGitLabRepos(
        host: String,
        token: String,
        searchQuery: String,
        visibilityFilter: String,
        page: Int,
    ): GitResult<List<RemoteRepoItem>> {
        val urlBuilder = "https://$host/api/v4/projects".toHttpUrlOrNull()?.newBuilder()
            ?: return GitResult.Failure(GitError.Validation("Invalid GitLab host."))
        urlBuilder.addQueryParameter("membership", "true")
        urlBuilder.addQueryParameter("per_page", "50")
        urlBuilder.addQueryParameter("page", page.toString())
        urlBuilder.addQueryParameter("order_by", "last_activity_at")
        if (searchQuery.isNotBlank()) {
            urlBuilder.addQueryParameter("search", searchQuery.trim())
        }
        when (visibilityFilter) {
            "private" -> urlBuilder.addQueryParameter("visibility", "private")
            "public" -> urlBuilder.addQueryParameter("visibility", "public")
            "starred" -> urlBuilder.addQueryParameter("starred", "true")
        }
        val req = Request.Builder()
            .url(urlBuilder.build())
            .header("PRIVATE-TOKEN", token)
            .header("User-Agent", "PocketGit-Android")
            .build()

        client.newCall(req).execute().use { resp ->
            if (resp.code == 401 || resp.code == 403) {
                return GitResult.Failure(GitError.AuthFailed("GitLab authentication failed (HTTP ${resp.code})."))
            }
            if (!resp.isSuccessful) {
                return GitResult.Failure(GitError.Network("GitLab returned HTTP ${resp.code}."))
            }
            val body = resp.body?.string().orEmpty()
            val type = Types.newParameterizedType(List::class.java, GitLabProjectDto::class.java)
            val dtos = moshi.adapter<List<GitLabProjectDto>>(type).fromJson(body).orEmpty()
            val mapped = dtos.map { dto ->
                RemoteRepoItem(
                    id = dto.id.toString(),
                    name = dto.name,
                    fullName = dto.pathWithNamespace,
                    cloneUrl = dto.httpUrlToRepo,
                    description = dto.description.orEmpty(),
                    defaultBranch = dto.defaultBranch.orEmpty().ifBlank { "main" },
                    language = null,
                    stars = dto.stars,
                    isPrivate = dto.visibility != "public",
                    updatedAtIso = dto.lastActivityAt.orEmpty(),
                    ownerAvatarUrl = dto.avatarUrl,
                )
            }
            return GitResult.Success(mapped)
        }
    }

    fun parseRepoCoordinate(remoteUrl: String, fallbackProvider: RemoteProviderType? = null): RepoCoordinate? {
        val clean = remoteUrl.trim().removeSuffix("/").removeSuffix(".git")
        val url = clean.toHttpUrlOrNull() ?: return null
        val host = url.host.lowercase()
        val slug = url.encodedPath.trim('/').ifBlank { return null }
        val inferred = when {
            fallbackProvider == RemoteProviderType.GITHUB || fallbackProvider == RemoteProviderType.GITLAB -> fallbackProvider
            host == "github.com" || host.contains("github") -> RemoteProviderType.GITHUB
            host == "gitlab.com" || host.contains("gitlab") -> RemoteProviderType.GITLAB
            else -> RemoteProviderType.GENERIC
        }
        return RepoCoordinate(host = host, pathSlug = slug, providerHint = inferred)
    }

    suspend fun fetchPullRequests(
        remoteUrl: String,
        provider: RemoteProviderType?,
        token: String?,
        perPage: Int = 40,
    ): GitResult<List<PullRequestItem>> = withContext(Dispatchers.IO) {
        val coord = parseRepoCoordinate(remoteUrl, provider)
            ?: return@withContext GitResult.Failure(GitError.Validation("Unsupported repository URL."))
        val cleanToken = token?.trim().orEmpty()
        try {
            when (coord.providerHint) {
                RemoteProviderType.GITHUB -> {
                    val base = if (coord.host == "github.com") "https://api.github.com" else "https://${coord.host}/api/v3"
                    val url = "$base/repos/${coord.pathSlug}/pulls?state=all&per_page=$perPage&sort=updated&direction=desc"
                    val reqBuilder = Request.Builder()
                        .url(url)
                        .header("Accept", "application/vnd.github+json")
                        .header("User-Agent", "PocketGit-Android")
                    if (cleanToken.isNotEmpty()) reqBuilder.header("Authorization", "Bearer $cleanToken")
                    client.newCall(reqBuilder.build()).execute().use { resp ->
                        if (resp.code == 401 || resp.code == 403 || resp.code == 404) {
                            return@withContext GitResult.Failure(
                                GitError.AuthFailed("Can't load GitHub PRs (HTTP ${resp.code}). Add or check your token."),
                            )
                        }
                        if (!resp.isSuccessful) {
                            return@withContext GitResult.Failure(GitError.Network("GitHub PRs returned HTTP ${resp.code}."))
                        }
                        val body = resp.body?.string().orEmpty()
                        val type = Types.newParameterizedType(List::class.java, GitHubPullDto::class.java)
                        val dtos = moshi.adapter<List<GitHubPullDto>>(type).fromJson(body).orEmpty()
                        val items = dtos.map { dto ->
                            val st = when {
                                !dto.mergedAt.isNullOrBlank() -> PullRequestState.MERGED
                                dto.state.equals("closed", ignoreCase = true) -> PullRequestState.CLOSED
                                else -> PullRequestState.OPEN
                            }
                            PullRequestItem(
                                number = dto.number,
                                title = dto.title,
                                body = dto.body.orEmpty(),
                                state = st,
                                isDraft = dto.draft,
                                sourceBranch = dto.head.ref,
                                targetBranch = dto.base.ref,
                                headSha = dto.head.sha,
                                author = dto.user?.login.orEmpty().ifBlank { "unknown" },
                                createdAtIso = dto.createdAt,
                                mergedAtIso = dto.mergedAt,
                                closedAtIso = dto.closedAt,
                                webUrl = dto.htmlUrl,
                                isGitLab = false,
                            )
                        }
                        GitResult.Success(items)
                    }
                }
                RemoteProviderType.GITLAB -> {
                    val encoded = URLEncoder.encode(coord.pathSlug, "UTF-8")
                    val url = "https://${coord.host}/api/v4/projects/$encoded/merge_requests?state=all&per_page=$perPage&order_by=updated_at&sort=desc"
                    val reqBuilder = Request.Builder()
                        .url(url)
                        .header("User-Agent", "PocketGit-Android")
                    if (cleanToken.isNotEmpty()) reqBuilder.header("PRIVATE-TOKEN", cleanToken)
                    client.newCall(reqBuilder.build()).execute().use { resp ->
                        if (resp.code == 401 || resp.code == 403 || resp.code == 404) {
                            return@withContext GitResult.Failure(
                                GitError.AuthFailed("Can't load GitLab MRs (HTTP ${resp.code}). Add or check your token."),
                            )
                        }
                        if (!resp.isSuccessful) {
                            return@withContext GitResult.Failure(GitError.Network("GitLab MRs returned HTTP ${resp.code}."))
                        }
                        val body = resp.body?.string().orEmpty()
                        val type = Types.newParameterizedType(List::class.java, GitLabMrDto::class.java)
                        val dtos = moshi.adapter<List<GitLabMrDto>>(type).fromJson(body).orEmpty()
                        val items = dtos.map { dto ->
                            val st = when {
                                dto.state.equals("merged", ignoreCase = true) || !dto.mergedAt.isNullOrBlank() -> PullRequestState.MERGED
                                dto.state.equals("closed", ignoreCase = true) -> PullRequestState.CLOSED
                                else -> PullRequestState.OPEN
                            }
                            PullRequestItem(
                                number = dto.iid,
                                title = dto.title,
                                body = dto.description.orEmpty(),
                                state = st,
                                isDraft = dto.draft || dto.workInProgress,
                                sourceBranch = dto.sourceBranch,
                                targetBranch = dto.targetBranch,
                                headSha = dto.sha.orEmpty(),
                                author = dto.author?.username.orEmpty().ifBlank { "unknown" },
                                createdAtIso = dto.createdAt,
                                mergedAtIso = dto.mergedAt,
                                closedAtIso = dto.closedAt,
                                webUrl = dto.webUrl,
                                isGitLab = true,
                            )
                        }
                        GitResult.Success(items)
                    }
                }
                RemoteProviderType.GENERIC -> GitResult.Failure(
                    GitError.Validation("PR/MR history is available for GitHub and GitLab repositories."),
                )
            }
        } catch (t: Throwable) {
            GitResult.Failure(GitError.Network(SecurityUtils.scrubTokens(t.message ?: "Failed to load pull requests.")))
        }
    }

    suspend fun fetchPullRequestFiles(
        remoteUrl: String,
        provider: RemoteProviderType?,
        token: String?,
        number: Int,
    ): GitResult<List<PullRequestFileChange>> = withContext(Dispatchers.IO) {
        val coord = parseRepoCoordinate(remoteUrl, provider)
            ?: return@withContext GitResult.Failure(GitError.Validation("Unsupported repository URL."))
        val cleanToken = token?.trim().orEmpty()
        try {
            when (coord.providerHint) {
                RemoteProviderType.GITHUB -> {
                    val base = if (coord.host == "github.com") "https://api.github.com" else "https://${coord.host}/api/v3"
                    val reqBuilder = Request.Builder()
                        .url("$base/repos/${coord.pathSlug}/pulls/$number/files?per_page=50")
                        .header("Accept", "application/vnd.github+json")
                        .header("User-Agent", "PocketGit-Android")
                    if (cleanToken.isNotEmpty()) reqBuilder.header("Authorization", "Bearer $cleanToken")
                    client.newCall(reqBuilder.build()).execute().use { resp ->
                        if (!resp.isSuccessful) {
                            return@withContext GitResult.Failure(GitError.Network("HTTP ${resp.code} loading PR files."))
                        }
                        val body = resp.body?.string().orEmpty()
                        val type = Types.newParameterizedType(List::class.java, GitHubPrFileDto::class.java)
                        val dtos = moshi.adapter<List<GitHubPrFileDto>>(type).fromJson(body).orEmpty()
                        GitResult.Success(
                            dtos.map { PullRequestFileChange(it.filename, it.status, it.additions, it.deletions) },
                        )
                    }
                }
                RemoteProviderType.GITLAB -> {
                    val encoded = URLEncoder.encode(coord.pathSlug, "UTF-8")
                    val reqBuilder = Request.Builder()
                        .url("https://${coord.host}/api/v4/projects/$encoded/merge_requests/$number/changes")
                        .header("User-Agent", "PocketGit-Android")
                    if (cleanToken.isNotEmpty()) reqBuilder.header("PRIVATE-TOKEN", cleanToken)
                    client.newCall(reqBuilder.build()).execute().use { resp ->
                        if (!resp.isSuccessful) {
                            return@withContext GitResult.Failure(GitError.Network("HTTP ${resp.code} loading MR changes."))
                        }
                        val body = resp.body?.string().orEmpty()
                        val dto = moshi.adapter(GitLabMrChangesResponseDto::class.java).fromJson(body)
                        val items = dto?.changes.orEmpty().map { c ->
                            val st = when {
                                c.newFile -> "added"
                                c.deletedFile -> "removed"
                                c.renamedFile -> "renamed"
                                else -> "modified"
                            }
                            PullRequestFileChange(c.newPath.ifBlank { c.oldPath }, st, 0, 0)
                        }
                        GitResult.Success(items)
                    }
                }
                RemoteProviderType.GENERIC -> GitResult.Success(emptyList())
            }
        } catch (t: Throwable) {
            GitResult.Failure(GitError.Network(SecurityUtils.scrubTokens(t.message ?: "Failed to load changed files.")))
        }
    }

    suspend fun mergePullRequest(
        remoteUrl: String,
        provider: RemoteProviderType?,
        token: String?,
        number: Int,
        method: MergeMethod,
        commitTitle: String? = null,
    ): GitResult<String> = withContext(Dispatchers.IO) {
        val coord = parseRepoCoordinate(remoteUrl, provider)
            ?: return@withContext GitResult.Failure(GitError.Validation("Unsupported repository URL."))
        val cleanToken = token?.trim().orEmpty()
        if (cleanToken.isEmpty()) {
            return@withContext GitResult.Failure(GitError.AuthFailed("A saved token is required to merge PRs/MRs."))
        }
        val jsonMedia = "application/json; charset=utf-8".toMediaType()
        try {
            when (coord.providerHint) {
                RemoteProviderType.GITHUB -> {
                    val base = if (coord.host == "github.com") "https://api.github.com" else "https://${coord.host}/api/v3"
                    val payload = JSONObject().apply {
                        put("merge_method", method.apiValue)
                        if (!commitTitle.isNullOrBlank()) put("commit_title", commitTitle.trim())
                    }.toString()
                    val req = Request.Builder()
                        .url("$base/repos/${coord.pathSlug}/pulls/$number/merge")
                        .put(payload.toRequestBody(jsonMedia))
                        .header("Authorization", "Bearer $cleanToken")
                        .header("Accept", "application/vnd.github+json")
                        .header("User-Agent", "PocketGit-Android")
                        .build()
                    client.newCall(req).execute().use { resp ->
                        val raw = resp.body?.string().orEmpty()
                        val apiMsg = try {
                            JSONObject(raw).optString("message").takeIf { it.isNotBlank() }
                        } catch (_: Exception) {
                            null
                        }
                        when {
                            resp.isSuccessful -> GitResult.Success(apiMsg ?: "PR #$number merged successfully!")
                            resp.code == 405 -> GitResult.Failure(GitError.NonFastForward(apiMsg ?: "PR #$number cannot be merged right now (checks or branch rules)."))
                            resp.code == 409 -> GitResult.Failure(GitError.NonFastForward(apiMsg ?: "Merge conflict or head commit changed."))
                            resp.code == 401 || resp.code == 403 -> GitResult.Failure(GitError.AuthFailed(apiMsg ?: "Token lacks permission to merge PRs."))
                            else -> GitResult.Failure(GitError.Network(apiMsg ?: "Merge failed (HTTP ${resp.code})."))
                        }
                    }
                }
                RemoteProviderType.GITLAB -> {
                    val encoded = URLEncoder.encode(coord.pathSlug, "UTF-8")
                    val payload = JSONObject().apply {
                        put("squash", method == MergeMethod.SQUASH)
                        if (!commitTitle.isNullOrBlank()) put("merge_commit_message", commitTitle.trim())
                    }.toString()
                    val req = Request.Builder()
                        .url("https://${coord.host}/api/v4/projects/$encoded/merge_requests/$number/merge")
                        .put(payload.toRequestBody(jsonMedia))
                        .header("PRIVATE-TOKEN", cleanToken)
                        .header("User-Agent", "PocketGit-Android")
                        .build()
                    client.newCall(req).execute().use { resp ->
                        val raw = resp.body?.string().orEmpty()
                        val apiMsg = try {
                            JSONObject(raw).optString("message").takeIf { it.isNotBlank() }
                        } catch (_: Exception) {
                            null
                        }
                        when {
                            resp.isSuccessful -> GitResult.Success("MR !$number merged successfully!")
                            resp.code == 405 || resp.code == 406 || resp.code == 409 -> GitResult.Failure(
                                GitError.NonFastForward(apiMsg ?: "MR !$number cannot be merged right now (conflicts or pipeline)."),
                            )
                            resp.code == 401 || resp.code == 403 -> GitResult.Failure(GitError.AuthFailed(apiMsg ?: "Token lacks permission to merge MRs."))
                            else -> GitResult.Failure(GitError.Network(apiMsg ?: "Merge failed (HTTP ${resp.code})."))
                        }
                    }
                }
                RemoteProviderType.GENERIC -> GitResult.Failure(
                    GitError.Validation("PR/MR merging is supported for GitHub and GitLab repositories."),
                )
            }
        } catch (t: Throwable) {
            GitResult.Failure(GitError.Network(SecurityUtils.scrubTokens(t.message ?: "Merge request failed.")))
        }
    }
}
