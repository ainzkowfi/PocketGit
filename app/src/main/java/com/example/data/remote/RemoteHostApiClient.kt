package com.example.data.remote

import com.example.core.common.SecurityUtils
import com.example.core.security.RemoteProviderType
import com.example.domain.model.GitError
import com.example.domain.model.GitResult
import com.example.domain.model.RemoteRepoItem
import com.squareup.moshi.Json
import com.squareup.moshi.Moshi
import com.squareup.moshi.Types
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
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
                        updatedAtIso = dto.updatedAt.orEmpty().take(10),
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
                    updatedAtIso = dto.lastActivityAt.orEmpty().take(10),
                    ownerAvatarUrl = dto.avatarUrl,
                )
            }
            return GitResult.Success(mapped)
        }
    }
}
