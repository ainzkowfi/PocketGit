package com.example.data.sync

import android.content.Context
import com.squareup.moshi.Moshi
import com.squareup.moshi.Types
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

data class BranchMirrorLink(
    val repoId: String,
    val branchFullName: String,
    val branchShortName: String,
    val parentTreeUri: String,
    val subfolderName: String,
    val displayPath: String,
    val lastSyncedCommitSha: String,
    val lastSyncedEpochMs: Long,
    val filesCount: Int,
)

/**
 * Persists per-(repoId, branchFullName) mirror folder mappings without altering the Room schema.
 * Each branch owns its own isolated subfolder under a parent SAF URI so branches never collide.
 */
class BranchMirrorStore(context: Context) {
    private val file = File(context.filesDir, "branch_mirrors.json")
    private val mutex = Mutex()
    private val moshi = Moshi.Builder().add(KotlinJsonAdapterFactory()).build()
    private val listType = Types.newParameterizedType(List::class.java, BranchMirrorLink::class.java)
    private val adapter = moshi.adapter<List<BranchMirrorLink>>(listType)

    private val _allLinks = MutableStateFlow<List<BranchMirrorLink>>(loadSync())
    val allLinks: StateFlow<List<BranchMirrorLink>> = _allLinks.asStateFlow()

    private fun loadSync(): List<BranchMirrorLink> {
        return try {
            if (!file.exists()) return emptyList()
            val raw = file.readText(Charsets.UTF_8)
            if (raw.isBlank()) emptyList() else adapter.fromJson(raw).orEmpty()
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun saveSync(items: List<BranchMirrorLink>) {
        try {
            val tmp = File(file.parentFile, "${file.name}.tmp")
            tmp.writeText(adapter.toJson(items), Charsets.UTF_8)
            if (!tmp.renameTo(file)) {
                file.writeText(adapter.toJson(items), Charsets.UTF_8)
                tmp.delete()
            }
        } catch (_: Exception) {
        }
    }

    fun linksForRepo(repoId: String): Map<String, BranchMirrorLink> =
        _allLinks.value
            .filter { it.repoId == repoId }
            .associateBy { it.branchFullName }

    fun subfolderNamesForRepo(repoId: String): Set<String> =
        _allLinks.value
            .filter { it.repoId == repoId }
            .map { it.subfolderName.lowercase() }
            .toSet()

    suspend fun upsert(link: BranchMirrorLink) = withContext(Dispatchers.IO) {
        mutex.withLock {
            val updated = _allLinks.value
                .filterNot { it.repoId == link.repoId && it.branchFullName == link.branchFullName } + link
            saveSync(updated)
            _allLinks.value = updated
        }
    }

    suspend fun remove(repoId: String, branchFullName: String) = withContext(Dispatchers.IO) {
        mutex.withLock {
            val updated = _allLinks.value
                .filterNot { it.repoId == repoId && it.branchFullName == branchFullName }
            saveSync(updated)
            _allLinks.value = updated
        }
    }

    suspend fun removeForRepo(repoId: String) = withContext(Dispatchers.IO) {
        mutex.withLock {
            val updated = _allLinks.value.filterNot { it.repoId == repoId }
            saveSync(updated)
            _allLinks.value = updated
        }
    }
}
