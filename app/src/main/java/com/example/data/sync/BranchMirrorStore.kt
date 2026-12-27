package com.example.data.sync

import android.content.Context
import com.squareup.moshi.Moshi
import com.squareup.moshi.Types
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

data class WorkspaceRoot(
    val treeUri: String,
    val displayName: String,
    val rootFolderName: String = "",
) {
    val effectiveDisplayPath: String
        get() = if (rootFolderName.isBlank()) displayName else "$displayName / $rootFolderName"
}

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
    val repoFolderName: String = "",
)

/**
 * Persists the shared PocketGit Working Directory root (`workspace_root.json`) and per-branch
 * folder mappings (`branch_mirrors.json`) without altering the Room schema.
 *
 * Hierarchy: `<Workspace Root> / <repoFolder> / <branchFolder> / <full project files>`.
 * Initial load runs on Dispatchers.IO so Application.onCreate never blocks the main thread.
 */
class BranchMirrorStore(context: Context) {
    private val appFilesDir = context.applicationContext.filesDir
    private val file = File(appFilesDir, "branch_mirrors.json")
    private val workspaceFile = File(appFilesDir, "workspace_root.json")
    private val mutex = Mutex()
    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val moshi by lazy { Moshi.Builder().add(KotlinJsonAdapterFactory()).build() }
    private val adapter by lazy {
        val listType = Types.newParameterizedType(List::class.java, BranchMirrorLink::class.java)
        moshi.adapter<List<BranchMirrorLink>>(listType)
    }
    private val workspaceAdapter by lazy { moshi.adapter(WorkspaceRoot::class.java) }

    @Volatile
    private var loaded = false

    private val _allLinks = MutableStateFlow<List<BranchMirrorLink>>(emptyList())
    val allLinks: StateFlow<List<BranchMirrorLink>> = _allLinks.asStateFlow()

    private val _workspaceRoot = MutableStateFlow<WorkspaceRoot?>(null)
    val workspaceRoot: StateFlow<WorkspaceRoot?> = _workspaceRoot.asStateFlow()

    init {
        ioScope.launch {
            mutex.withLock {
                if (!loaded) {
                    _allLinks.value = loadSync()
                    _workspaceRoot.value = loadWorkspaceSync()
                    loaded = true
                }
            }
        }
    }

    private fun ensureLoadedOnWorker() {
        if (loaded) return
        synchronized(this) {
            if (!loaded) {
                _allLinks.value = loadSync()
                _workspaceRoot.value = loadWorkspaceSync()
                loaded = true
            }
        }
    }

    private fun loadSync(): List<BranchMirrorLink> {
        return try {
            if (!file.exists()) return emptyList()
            val raw = file.readText(Charsets.UTF_8)
            if (raw.isBlank()) emptyList() else adapter.fromJson(raw).orEmpty()
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun loadWorkspaceSync(): WorkspaceRoot? {
        return try {
            if (!workspaceFile.exists()) return null
            val raw = workspaceFile.readText(Charsets.UTF_8)
            if (raw.isBlank()) null else workspaceAdapter.fromJson(raw)
        } catch (_: Exception) {
            null
        }
    }

    private fun saveSync(items: List<BranchMirrorLink>) {
        try {
            val tmp = File(file.parentFile, "${file.name}.tmp")
            val json = adapter.toJson(items)
            tmp.writeText(json, Charsets.UTF_8)
            if (!tmp.renameTo(file)) {
                file.writeText(json, Charsets.UTF_8)
                tmp.delete()
            }
        } catch (_: Exception) {
        }
    }

    private fun saveWorkspaceSync(root: WorkspaceRoot?) {
        try {
            if (root == null) {
                workspaceFile.delete()
                return
            }
            val tmp = File(workspaceFile.parentFile, "${workspaceFile.name}.tmp")
            val json = workspaceAdapter.toJson(root)
            tmp.writeText(json, Charsets.UTF_8)
            if (!tmp.renameTo(workspaceFile)) {
                workspaceFile.writeText(json, Charsets.UTF_8)
                tmp.delete()
            }
        } catch (_: Exception) {
        }
    }

    suspend fun setWorkspaceRoot(
        treeUri: String,
        displayName: String,
        rootFolderName: String = "",
    ) = withContext(Dispatchers.IO) {
        mutex.withLock {
            if (!loaded) {
                _allLinks.value = loadSync()
                loaded = true
            }
            val root = WorkspaceRoot(
                treeUri = treeUri,
                displayName = displayName,
                rootFolderName = rootFolderName.trim(),
            )
            saveWorkspaceSync(root)
            _workspaceRoot.value = root
        }
    }

    suspend fun getWorkspaceRoot(): WorkspaceRoot? = withContext(Dispatchers.IO) {
        mutex.withLock {
            if (!loaded) {
                _allLinks.value = loadSync()
                _workspaceRoot.value = loadWorkspaceSync()
                loaded = true
            }
            _workspaceRoot.value
        }
    }

    fun linksForRepo(repoId: String): Map<String, BranchMirrorLink> {
        ensureLoadedOnWorker()
        return _allLinks.value
            .filter { it.repoId == repoId }
            .associateBy { it.branchFullName }
    }

    fun subfolderNamesForRepo(repoId: String): Set<String> {
        ensureLoadedOnWorker()
        val links = _allLinks.value.filter { it.repoId == repoId }
        val names = mutableSetOf<String>()
        links.forEach {
            if (it.subfolderName.isNotBlank()) names.add(it.subfolderName.lowercase())
            if (it.repoFolderName.isNotBlank()) names.add(it.repoFolderName.lowercase())
        }
        return names
    }

    suspend fun upsert(link: BranchMirrorLink) = withContext(Dispatchers.IO) {
        mutex.withLock {
            if (!loaded) {
                _allLinks.value = loadSync()
                _workspaceRoot.value = loadWorkspaceSync()
                loaded = true
            }
            val updated = _allLinks.value
                .filterNot { it.repoId == link.repoId && it.branchFullName == link.branchFullName } + link
            saveSync(updated)
            _allLinks.value = updated
        }
    }

    suspend fun remove(repoId: String, branchFullName: String) = withContext(Dispatchers.IO) {
        mutex.withLock {
            if (!loaded) {
                _allLinks.value = loadSync()
                _workspaceRoot.value = loadWorkspaceSync()
                loaded = true
            }
            val updated = _allLinks.value
                .filterNot { it.repoId == repoId && it.branchFullName == branchFullName }
            saveSync(updated)
            _allLinks.value = updated
        }
    }

    suspend fun removeForRepo(repoId: String) = withContext(Dispatchers.IO) {
        mutex.withLock {
            if (!loaded) {
                _allLinks.value = loadSync()
                _workspaceRoot.value = loadWorkspaceSync()
                loaded = true
            }
            val updated = _allLinks.value.filterNot { it.repoId == repoId }
            saveSync(updated)
            _allLinks.value = updated
        }
    }
}
