package com.example.data.remote

import android.content.Context
import com.example.core.common.SecurityUtils
import com.example.core.security.RemoteProviderType
import com.example.domain.model.RemoteRepoItem
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

data class CachedRepoList(
    val cachedAtEpochMs: Long,
    val items: List<RemoteRepoItem>,
    val canLoadMore: Boolean = false,
    val lastPage: Int = 1,
)

data class RepoMergeResult(
    val merged: List<RemoteRepoItem>,
    val newlyAddedIds: Set<String>,
    val cachedAtEpochMs: Long,
)

/**
 * Persistent JSON cache for GitHub/GitLab repository lists keyed by account and visibility filter.
 * Stores repository metadata (including HTTPS clone URLs) inside app cacheDir — never stores tokens.
 */
class RemoteRepoCache(private val context: Context) {
    private val cacheDir: File
        get() = File(context.cacheDir, "remote_repos_cache").apply { mkdirs() }

    private val moshi = Moshi.Builder()
        .add(KotlinJsonAdapterFactory())
        .build()

    private val adapter = moshi.adapter(CachedRepoList::class.java)

    private fun cacheFile(
        provider: RemoteProviderType,
        credId: String,
        visibilityFilter: String,
    ): File {
        val rawKey = "${provider.name}|$credId|${visibilityFilter.lowercase()}"
        val hash = SecurityUtils.sha256Hex(rawKey.toByteArray(Charsets.UTF_8))
        return File(cacheDir, "$hash.json")
    }

    suspend fun read(
        provider: RemoteProviderType,
        credId: String,
        visibilityFilter: String,
    ): CachedRepoList? = withContext(Dispatchers.IO) {
        val file = cacheFile(provider, credId, visibilityFilter)
        if (!file.exists()) return@withContext null
        try {
            adapter.fromJson(file.readText(Charsets.UTF_8))
        } catch (_: Exception) {
            null
        }
    }

    suspend fun mergeAndSave(
        provider: RemoteProviderType,
        credId: String,
        visibilityFilter: String,
        existingItems: List<RemoteRepoItem>,
        incomingItems: List<RemoteRepoItem>,
        isFirstPage: Boolean,
        canLoadMore: Boolean,
        lastPage: Int,
    ): RepoMergeResult = withContext(Dispatchers.IO) {
        val existingIds = existingItems.map { it.id }.toSet()
        val incomingById = incomingItems.associateBy { it.id }
        val newlyAddedIds = incomingItems.filter { it.id !in existingIds }.map { it.id }.toSet()

        val merged = if (isFirstPage) {
            // Put incoming page order first (fresh updates & newly created repos at top),
            // then keep any previously cached older items that weren't in page 1 yet.
            val tail = existingItems
                .filter { it.id !in incomingById }
            (incomingItems + tail).distinctBy { it.id }
        } else {
            val updatedExisting = existingItems.map { incomingById[it.id] ?: it }
            val appended = incomingItems.filter { it.id !in existingIds }
            (updatedExisting + appended).distinctBy { it.id }
        }

        val now = System.currentTimeMillis()
        val payload = CachedRepoList(
            cachedAtEpochMs = now,
            items = merged,
            canLoadMore = canLoadMore,
            lastPage = lastPage,
        )
        try {
            cacheFile(provider, credId, visibilityFilter).writeText(adapter.toJson(payload), Charsets.UTF_8)
        } catch (_: Exception) {
        }
        RepoMergeResult(
            merged = merged,
            newlyAddedIds = newlyAddedIds,
            cachedAtEpochMs = now,
        )
    }

    suspend fun clearAll() = withContext(Dispatchers.IO) {
        try {
            cacheDir.listFiles()?.forEach { it.delete() }
        } catch (_: Exception) {
        }
    }
}
