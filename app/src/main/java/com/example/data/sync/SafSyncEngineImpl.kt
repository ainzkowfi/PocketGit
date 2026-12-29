package com.example.data.sync

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.webkit.MimeTypeMap
import androidx.documentfile.provider.DocumentFile
import com.example.core.common.SecurityUtils
import com.example.core.database.FileBaselineDao
import com.example.core.database.FileBaselineEntity
import com.example.domain.model.BranchExportResult
import com.example.domain.model.ConflictChoice
import com.example.domain.model.GitError
import com.example.domain.model.GitProgress
import com.example.domain.model.GitResult
import com.example.domain.model.SyncActionType
import com.example.domain.model.SyncPlan
import com.example.domain.model.SyncPlanItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.eclipse.jgit.api.Git
import org.eclipse.jgit.revwalk.RevWalk
import org.eclipse.jgit.treewalk.TreeWalk
import java.io.File
import java.security.MessageDigest

private data class SafDocEntry(
    val documentId: String,
    val name: String,
    val isDirectory: Boolean,
    val sizeBytes: Long,
    val lastModifiedMs: Long,
    val mimeType: String,
)

class SafSyncEngineImpl(
    private val context: Context,
    private val baselineDao: FileBaselineDao,
    private val branchMirrorStore: BranchMirrorStore? = null,
) {
    private val resolver: ContentResolver get() = context.contentResolver

    private val ignoredFileNames = setOf(".DS_Store", "Thumbs.db", "desktop.ini")
    private val ignoredSuffixes = listOf(".swp", ".swo", ".tmp", "~")

    fun resolveTreeDisplayName(treeUri: Uri): String {
        return try {
            DocumentFile.fromTreeUri(context, treeUri)?.name
                ?: treeUri.lastPathSegment?.substringAfterLast(':')
                ?: "Selected folder"
        } catch (_: Exception) {
            "Selected folder"
        }
    }

    /**
     * Returns true if the SAF tree URI already points to a directory named [targetFolderName]
     * (case-insensitive), so we use it directly instead of creating a duplicate nested folder.
     */
    fun matchesFolderName(treeUri: Uri, targetFolderName: String): Boolean {
        val cleanTarget = sanitizeFolderName(targetFolderName) ?: return false
        val leafName = resolveTreeDisplayName(treeUri)
            .substringAfterLast('/')
            .substringAfterLast(':')
            .trim()
        return leafName.equals(cleanTarget, ignoreCase = true)
    }

    fun hasPersistedWriteAccess(treeUriString: String?): Boolean {
        if (treeUriString.isNullOrBlank()) return false
        return try {
            val uri = Uri.parse(treeUriString)
            resolver.persistedUriPermissions.any {
                it.uri == uri && it.isReadPermission && it.isWritePermission
            }
        } catch (_: Exception) {
            false
        }
    }

    /**
     * Sanitizes a single directory name for safe creation inside a SAF parent directory.
     */
    fun sanitizeFolderName(raw: String): String? {
        val cleaned = raw.trim()
            .replace(Regex("[\\\\/:*?\"<>|]"), "_")
            .trim('.', ' ')
        if (cleaned.isEmpty() || cleaned == "." || cleaned == ".." || cleaned.equals(".git", ignoreCase = true)) {
            return null
        }
        return cleaned.take(80)
    }

    /**
     * Creates (or reuses if already present) a child directory inside [parentTreeUri],
     * verifies read/write child queries work, and returns `(childTreeUri, displayPath)`.
     */
    suspend fun createSubfolderTreeUri(
        parentTreeUri: Uri,
        rawFolderName: String,
    ): GitResult<Pair<Uri, String>> = withContext(Dispatchers.IO) {
        val folderName = sanitizeFolderName(rawFolderName)
            ?: return@withContext GitResult.Failure(
                GitError.SafPermissionLost("Enter a valid folder name (avoid slashes, dots, or .git)."),
            )
        try {
            val parentDocId = DocumentsContract.getTreeDocumentId(parentTreeUri)
            val parentName = resolveTreeDisplayName(parentTreeUri)
            val parentDocUri = DocumentsContract.buildDocumentUriUsingTree(parentTreeUri, parentDocId)

            // Reuse existing matching directory if present; otherwise create it
            val existingChild = queryChildren(parentTreeUri, parentDocId).values
                .firstOrNull { it.isDirectory && it.name.equals(folderName, ignoreCase = true) }

            val childDocId = if (existingChild != null) {
                existingChild.documentId
            } else {
                val createdUri = DocumentsContract.createDocument(
                    resolver,
                    parentDocUri,
                    DocumentsContract.Document.MIME_TYPE_DIR,
                    folderName,
                ) ?: return@withContext GitResult.Failure(
                    GitError.SafPermissionLost("Android couldn't create \"$folderName\" inside $parentName."),
                )
                DocumentsContract.getDocumentId(createdUri)
            }

            val authority = parentTreeUri.authority
                ?: return@withContext GitResult.Failure(GitError.SafPermissionLost("Unsupported storage provider."))
            val childTreeUri = DocumentsContract.buildTreeDocumentUri(authority, childDocId)

            // Verify the provider allows listing children using this subfolder tree URI
            val verifyUri = DocumentsContract.buildChildDocumentsUriUsingTree(childTreeUri, childDocId)
            resolver.query(
                verifyUri,
                arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID),
                null,
                null,
                null,
            )?.use { /* readable */ }
                ?: return@withContext GitResult.Failure(
                    GitError.SafPermissionLost("This storage provider didn't grant subfolder access. Use the \"New folder\" button inside Android's picker instead."),
                )

            GitResult.Success(childTreeUri to "$parentName / $folderName")
        } catch (t: Throwable) {
            GitResult.Failure(
                GitError.SafPermissionLost(
                    "Couldn't create \"$folderName\": ${t.message ?: "use the picker's New folder button."}",
                ),
            )
        }
    }

    /**
     * Ensures nested directories exist under [parentTreeUri] (e.g., `["myProject", "main"]`)
     * and returns `(leafDocId, displayPath)`. Always operates strictly through [parentTreeUri]
     * so Android's persistable URI grant works reliably on all API levels.
     */
    suspend fun ensureNestedDirDocId(
        parentTreeUri: Uri,
        rawSegments: List<String>,
    ): GitResult<Pair<String, String>> = withContext(Dispatchers.IO) {
        val segments = rawSegments.mapNotNull { seg ->
            sanitizeFolderName(seg.replace('/', '-'))?.takeIf { it.isNotBlank() }
        }
        if (segments.isEmpty()) {
            return@withContext GitResult.Failure(GitError.SafPermissionLost("Invalid folder path."))
        }
        try {
            var currentDocId = DocumentsContract.getTreeDocumentId(parentTreeUri)
            val pathParts = mutableListOf(resolveTreeDisplayName(parentTreeUri))

            for (folderName in segments) {
                val existingChild = queryChildren(parentTreeUri, currentDocId).values
                    .firstOrNull { it.isDirectory && it.name.equals(folderName, ignoreCase = true) }

                currentDocId = if (existingChild != null) {
                    existingChild.documentId
                } else {
                    val parentDocUri = DocumentsContract.buildDocumentUriUsingTree(parentTreeUri, currentDocId)
                    val createdUri = DocumentsContract.createDocument(
                        resolver,
                        parentDocUri,
                        DocumentsContract.Document.MIME_TYPE_DIR,
                        folderName,
                    ) ?: return@withContext GitResult.Failure(
                        GitError.SafPermissionLost(
                            "Android couldn't create \"$folderName\" inside ${pathParts.joinToString(" / ")}. Try picking a regular folder in Downloads or Documents.",
                        ),
                    )
                    DocumentsContract.getDocumentId(createdUri)
                }
                pathParts.add(folderName)
            }
            GitResult.Success(currentDocId to pathParts.joinToString(" / "))
        } catch (se: SecurityException) {
            GitResult.Failure(GitError.SafPermissionLost("Working directory write permission expired. Tap Change to re-pick your folder."))
        } catch (t: Throwable) {
            GitResult.Failure(
                GitError.SafPermissionLost("Couldn't access folder: ${t.message ?: "check folder permissions."}"),
            )
        }
    }

    /**
     * Deletes an exported branch folder located at
     * `<parentTreeUri>/<workspaceSubfolderName?>/<repoFolderName?>/<branchFolderName>/` if it exists.
     * Returns `true` if a folder was found and deleted, `false` if no matching folder existed.
     */
    suspend fun deleteBranchFolderFromSaf(
        parentTreeUri: Uri,
        branchShortName: String,
        repoFolderName: String? = null,
        workspaceSubfolderName: String? = null,
        explicitSubfolderName: String? = null,
    ): GitResult<Boolean> = withContext(Dispatchers.IO) {
        val cleanWorkspaceFolder = workspaceSubfolderName
            ?.let { sanitizeFolderName(it.replace('/', '-')) }
            ?.takeIf { it.isNotBlank() }
        val cleanRepoFolder = repoFolderName
            ?.let { sanitizeFolderName(it.replace('/', '-')) }
            ?.takeIf { it.isNotBlank() }
        val cleanBranchLabel = branchShortName
            .removePrefix("refs/remotes/origin/")
            .removePrefix("refs/heads/")
            .removePrefix("origin/")
        val branchFolderName = explicitSubfolderName
            ?.let { sanitizeFolderName(it.replace('/', '-')) }
            ?.takeIf { it.isNotBlank() }
            ?: cleanBranchLabel.takeIf { it.isNotBlank() }?.let { sanitizeFolderName(it.replace('/', '-')) }
            ?: return@withContext GitResult.Success(false)

        val segments = listOfNotNull(cleanWorkspaceFolder, cleanRepoFolder, branchFolderName)
        if (segments.isEmpty()) return@withContext GitResult.Success(false)

        try {
            val treeRootDocId = DocumentsContract.getTreeDocumentId(parentTreeUri)
            var currentDocId = treeRootDocId

            for (folderName in segments) {
                val existingChild = queryChildren(parentTreeUri, currentDocId).values
                    .firstOrNull { it.isDirectory && it.name.equals(folderName, ignoreCase = true) }
                    ?: return@withContext GitResult.Success(false)
                currentDocId = existingChild.documentId
            }

            // Safety guard: never delete the SAF tree root itself
            if (currentDocId == treeRootDocId) {
                return@withContext GitResult.Success(false)
            }

            val deleted = deleteDirectoryRecursively(parentTreeUri, currentDocId)
            GitResult.Success(deleted)
        } catch (se: SecurityException) {
            GitResult.Failure(GitError.SafPermissionLost("Working directory permission expired. Could not delete local branch folder."))
        } catch (t: Throwable) {
            GitResult.Failure(GitError.SafPermissionLost("Couldn't delete local branch folder: ${t.message ?: "storage error."}"))
        }
    }

    private fun deleteDirectoryRecursively(treeUri: Uri, docId: String): Boolean {
        val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
        try {
            if (DocumentsContract.deleteDocument(resolver, docUri)) return true
        } catch (_: Exception) {
            // Fall through to manual recursive child deletion for providers that reject non-empty dir delete
        }
        val children = queryChildren(treeUri, docId).values
        for (child in children) {
            if (child.isDirectory) {
                deleteDirectoryRecursively(treeUri, child.documentId)
            } else {
                try {
                    DocumentsContract.deleteDocument(
                        resolver,
                        DocumentsContract.buildDocumentUriUsingTree(treeUri, child.documentId),
                    )
                } catch (_: Exception) {
                }
            }
        }
        return try {
            DocumentsContract.deleteDocument(resolver, docUri)
        } catch (_: Exception) {
            false
        }
    }

    /**
     * Exports (or updates) the tracked files of a specific Git branch straight from its commit tree
     * into `<workspaceTreeUri>/<repoFolder>/<branchFolder>/` strictly through [parentTreeUri].
     * When [skipIfCommitShaEquals] matches the target commit SHA and the branch folder is non-empty,
     * skips rewriting files and returns `skippedUnchanged = true`.
     */
    suspend fun exportBranchTreeToSaf(
        repoDir: File,
        branchFullName: String,
        branchShortName: String,
        parentTreeUri: Uri,
        repoFolderName: String? = null,
        workspaceSubfolderName: String? = null,
        skipIfCommitShaEquals: String? = null,
        existingFilesCount: Int = 0,
        isActive: () -> Boolean = { true },
        onProgress: (GitProgress) -> Unit = {},
    ): GitResult<BranchExportResult> = withContext(Dispatchers.IO) {
        val cleanWorkspaceFolder = workspaceSubfolderName
            ?.let { sanitizeFolderName(it.replace('/', '-')) }
            ?.takeIf { it.isNotBlank() }
        val cleanRepoFolder = repoFolderName
            ?.let { sanitizeFolderName(it.replace('/', '-')) }
            ?.takeIf { it.isNotBlank() }
        val cleanBranchLabel = branchShortName
            .removePrefix("refs/remotes/origin/")
            .removePrefix("refs/heads/")
            .removePrefix("origin/")
            .ifBlank { "branch" }
        val branchFolderName = sanitizeFolderName(cleanBranchLabel.replace('/', '-')) ?: "branch"
        val segments = listOfNotNull(cleanWorkspaceFolder, cleanRepoFolder, branchFolderName)

        val dirResult = ensureNestedDirDocId(parentTreeUri, segments)
        val (branchRootDocId, displayPath) = when (dirResult) {
            is GitResult.Success -> dirResult.data
            is GitResult.Failure -> return@withContext dirResult
        }

        try {
            // Crucial: keep using parentTreeUri with branchRootDocId as root of dirCache!
            val dirCache = mutableMapOf("" to branchRootDocId)
            val childrenCache = mutableMapOf<String, MutableMap<String, SafDocEntry>>()

            Git.open(repoDir).use { git ->
                val repo = git.repository
                val branchObjId = repo.resolve(branchFullName)
                    ?: return@withContext GitResult.Failure(GitError.Validation("Branch \"$branchShortName\" not found locally. Fetch it first."))

                RevWalk(repo).use { rw ->
                    val commit = rw.parseCommit(branchObjId)

                    // Skip rewriting files when commit SHA is unchanged AND the folder still has files on disk
                    if (!skipIfCommitShaEquals.isNullOrBlank() && skipIfCommitShaEquals == commit.name) {
                        val rootChildren = queryChildren(parentTreeUri, branchRootDocId)
                        if (rootChildren.isNotEmpty()) {
                            return@withContext GitResult.Success(
                                BranchExportResult(
                                    folderDisplayPath = displayPath,
                                    filesExported = existingFilesCount.coerceAtLeast(rootChildren.size),
                                    subfolderName = branchFolderName,
                                    syncedCommitSha = commit.name,
                                    repoFolderName = cleanRepoFolder.orEmpty(),
                                    skippedUnchanged = true,
                                ),
                            )
                        }
                    }

                    val entries = mutableListOf<Pair<String, org.eclipse.jgit.lib.ObjectId>>()
                    TreeWalk(repo).use { tw ->
                        tw.addTree(commit.tree)
                        tw.isRecursive = true
                        while (tw.next()) {
                            val rel = tw.pathString
                            if (!shouldIgnore(rel) && !tw.isSubtree) {
                                entries.add(rel to tw.getObjectId(0))
                            }
                        }
                    }

                    val total = entries.size.coerceAtLeast(1)
                    var exported = 0
                    entries.forEachIndexed { idx, (rel, blobId) ->
                        if (!isActive()) return@withContext GitResult.Failure(GitError.Cancelled())
                        if (idx % 10 == 0 || idx == entries.lastIndex) {
                            onProgress(
                                GitProgress(
                                    taskTitle = "Writing $branchShortName",
                                    completed = idx + 1,
                                    total = entries.size,
                                    fraction = (idx + 1).toFloat() / total.toFloat(),
                                    detail = "${idx + 1}/${entries.size} · ${rel.substringAfterLast('/')}",
                                ),
                            )
                        }

                        val parentRel = rel.substringBeforeLast('/', "")
                        val fileName = rel.substringAfterLast('/')
                        val parentDocId = ensureDirDocId(parentTreeUri, parentRel, dirCache, childrenCache)
                        val siblings = childrenCache.getOrPut(parentRel) { queryChildren(parentTreeUri, parentDocId) }
                        val existing = siblings[fileName]
                        val loader = repo.open(blobId)

                        val targetUri: Uri = if (existing != null && !existing.isDirectory) {
                            DocumentsContract.buildDocumentUriUsingTree(parentTreeUri, existing.documentId)
                        } else {
                            val ext = fileName.substringAfterLast('.', "").lowercase()
                            val mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: "application/octet-stream"
                            val parentUri = DocumentsContract.buildDocumentUriUsingTree(parentTreeUri, parentDocId)
                            val created = DocumentsContract.createDocument(resolver, parentUri, mime, fileName)
                                ?: error("Unable to create $rel")
                            val newId = DocumentsContract.getDocumentId(created)
                            siblings[fileName] = SafDocEntry(newId, fileName, false, loader.size, System.currentTimeMillis(), mime)
                            created
                        }

                        resolver.openOutputStream(targetUri, "wt")?.use { out ->
                            loader.copyTo(out)
                        } ?: error("Cannot write $rel")
                        exported++
                    }

                    GitResult.Success(
                        BranchExportResult(
                            folderDisplayPath = displayPath,
                            filesExported = exported,
                            subfolderName = branchFolderName,
                            syncedCommitSha = commit.name,
                            repoFolderName = cleanRepoFolder.orEmpty(),
                            skippedUnchanged = false,
                        ),
                    )
                }
            }
        } catch (se: SecurityException) {
            GitResult.Failure(GitError.SafPermissionLost("Working directory access was revoked. Tap Change to re-pick your folder."))
        } catch (t: Throwable) {
            GitResult.Failure(GitError.Unknown(SecurityUtils.scrubTokens(t.message ?: "Branch folder sync failed.")))
        }
    }

    private fun shouldIgnore(relativePath: String): Boolean {
        if (SecurityUtils.isInsideGitDir(relativePath)) return true
        val fileName = relativePath.substringAfterLast('/')
        if (fileName in ignoredFileNames) return true
        if (ignoredSuffixes.any { fileName.endsWith(it, ignoreCase = true) }) return true
        return false
    }

    /**
     * Scans internal repo working tree vs. SAF folder using cached DocumentsContract queries
     * and compares against persisted 3-way SHA-256 baselines to produce an exact SyncPlan.
     */
    suspend fun buildSyncPlan(
        repoId: String,
        repoDir: File,
        treeUriString: String,
        onProgress: (GitProgress) -> Unit = {},
    ): GitResult<SyncPlan> = withContext(Dispatchers.IO) {
        try {
            val treeUri = Uri.parse(treeUriString)
            val rootDocId = DocumentsContract.getTreeDocumentId(treeUri)

            onProgress(GitProgress("Scanning local repo…", fraction = null))
            val internalFiles = mutableMapOf<String, File>()
            walkInternal(repoDir, repoDir, internalFiles)

            onProgress(GitProgress("Scanning mirror folder…", fraction = null))
            val externalFiles = mutableMapOf<String, SafDocEntry>()
            val ignoredBranchDirs = branchMirrorStore?.subfolderNamesForRepo(repoId).orEmpty()
            walkSaf(treeUri, rootDocId, "", externalFiles, ignoredBranchDirs)

            val baselines = baselineDao.getForRepo(repoId).associateBy { it.relativePath }
            val allPaths = (internalFiles.keys + externalFiles.keys + baselines.keys)
                .filterNot { shouldIgnore(it) }
                .sorted()

            val toExport = mutableListOf<SyncPlanItem>()
            val toImport = mutableListOf<SyncPlanItem>()
            val toDeleteSaf = mutableListOf<SyncPlanItem>()
            val toDeleteRepo = mutableListOf<SyncPlanItem>()
            val conflicts = mutableListOf<SyncPlanItem>()

            val total = allPaths.size.coerceAtLeast(1)
            allPaths.forEachIndexed { idx, rel ->
                if (idx % 20 == 0 || idx == total - 1) {
                    onProgress(
                        GitProgress(
                            taskTitle = "Comparing files",
                            completed = idx + 1,
                            total = allPaths.size,
                            fraction = (idx + 1).toFloat() / total.toFloat(),
                            detail = rel.substringAfterLast('/'),
                        ),
                    )
                }
                val intFile = internalFiles[rel]
                val extDoc = externalFiles[rel]
                val baseHash = baselines[rel]?.baselineSha256

                val intSha = intFile?.let { SecurityUtils.sha256Hex(it) }
                val extSha = extDoc?.let { sha256Saf(treeUri, it.documentId) }

                when {
                    // Both exist
                    intSha != null && extSha != null -> {
                        if (intSha == extSha) {
                            // Identical — no action needed
                        } else if (baseHash == null) {
                            // No prior baseline and contents differ -> conflict!
                            conflicts.add(
                                SyncPlanItem(rel, SyncActionType.CONFLICT, true, true, intSha, extSha, null, intFile.length(), extDoc.sizeBytes),
                            )
                        } else if (intSha == baseHash && extSha != baseHash) {
                            toImport.add(
                                SyncPlanItem(rel, SyncActionType.IMPORT_TO_REPO, true, true, intSha, extSha, baseHash, intFile.length(), extDoc.sizeBytes),
                            )
                        } else if (extSha == baseHash && intSha != baseHash) {
                            toExport.add(
                                SyncPlanItem(rel, SyncActionType.EXPORT_TO_SAF, true, true, intSha, extSha, baseHash, intFile.length(), extDoc.sizeBytes),
                            )
                        } else {
                            // Both changed since baseline -> real conflict!
                            conflicts.add(
                                SyncPlanItem(rel, SyncActionType.CONFLICT, true, true, intSha, extSha, baseHash, intFile.length(), extDoc.sizeBytes),
                            )
                        }
                    }
                    // Exists only in internal repo
                    intSha != null && extSha == null -> {
                        if (baseHash != null && intSha == baseHash) {
                            // Was previously synced, now deleted in SAF folder
                            toDeleteRepo.add(
                                SyncPlanItem(rel, SyncActionType.DELETE_FROM_REPO, true, false, intSha, null, baseHash, intFile.length(), 0L),
                            )
                        } else if (baseHash != null && intSha != baseHash) {
                            // Modified in repo AND deleted in folder -> conflict!
                            conflicts.add(
                                SyncPlanItem(rel, SyncActionType.CONFLICT, true, false, intSha, null, baseHash, intFile.length(), 0L, ConflictChoice.KEEP_REPO),
                            )
                        } else {
                            toExport.add(
                                SyncPlanItem(rel, SyncActionType.EXPORT_TO_SAF, true, false, intSha, null, null, intFile.length(), 0L),
                            )
                        }
                    }
                    // Exists only in SAF folder
                    intSha == null && extSha != null -> {
                        if (baseHash != null && extSha == baseHash) {
                            // Previously synced, now removed from repo
                            toDeleteSaf.add(
                                SyncPlanItem(rel, SyncActionType.DELETE_FROM_SAF, false, true, null, extSha, baseHash, 0L, extDoc.sizeBytes),
                            )
                        } else if (baseHash != null && extSha != baseHash) {
                            // Deleted in repo AND modified in folder -> conflict!
                            conflicts.add(
                                SyncPlanItem(rel, SyncActionType.CONFLICT, false, true, null, extSha, baseHash, 0L, extDoc.sizeBytes, ConflictChoice.KEEP_FOLDER),
                            )
                        } else {
                            toImport.add(
                                SyncPlanItem(rel, SyncActionType.IMPORT_TO_REPO, false, true, null, extSha, null, 0L, extDoc.sizeBytes),
                            )
                        }
                    }
                    else -> Unit // Gone in both; stale baseline will be pruned on apply
                }
            }

            GitResult.Success(
                SyncPlan(
                    repoId = repoId,
                    toExport = toExport,
                    toImport = toImport,
                    toDeleteSaf = toDeleteSaf,
                    toDeleteRepo = toDeleteRepo,
                    conflicts = conflicts,
                ),
            )
        } catch (se: SecurityException) {
            GitResult.Failure(GitError.SafPermissionLost("Folder access was revoked. Please re-link your mirror folder."))
        } catch (t: Throwable) {
            GitResult.Failure(GitError.Unknown(SecurityUtils.scrubTokens(t.message ?: "Failed to scan mirror folder.")))
        }
    }

    /**
     * Applies an approved SyncPlan using a cached directory map for fast DocumentsContract I/O.
     */
    suspend fun applySyncPlan(
        repoId: String,
        repoDir: File,
        treeUriString: String,
        plan: SyncPlan,
        resolvedChoices: Map<String, ConflictChoice>,
        isActive: () -> Boolean = { true },
        onProgress: (GitProgress) -> Unit = {},
    ): GitResult<Int> = withContext(Dispatchers.IO) {
        try {
            val treeUri = Uri.parse(treeUriString)
            val rootDocId = DocumentsContract.getTreeDocumentId(treeUri)
            val dirCache = mutableMapOf("" to rootDocId)
            val childrenCache = mutableMapOf<String, MutableMap<String, SafDocEntry>>()

            val actions = mutableListOf<Pair<SyncPlanItem, SyncActionType>>()
            plan.toExport.forEach { actions.add(it to SyncActionType.EXPORT_TO_SAF) }
            plan.toImport.forEach { actions.add(it to SyncActionType.IMPORT_TO_REPO) }
            plan.toDeleteSaf.forEach { actions.add(it to SyncActionType.DELETE_FROM_SAF) }
            plan.toDeleteRepo.forEach { actions.add(it to SyncActionType.DELETE_FROM_REPO) }
            plan.conflicts.forEach { item ->
                val choice = resolvedChoices[item.relativePath] ?: item.conflictChoice
                val mapped = when (choice) {
                    ConflictChoice.KEEP_REPO -> if (item.internalExists) SyncActionType.EXPORT_TO_SAF else SyncActionType.DELETE_FROM_SAF
                    ConflictChoice.KEEP_FOLDER -> if (item.externalExists) SyncActionType.IMPORT_TO_REPO else SyncActionType.DELETE_FROM_REPO
                }
                actions.add(item to mapped)
            }

            val upserts = mutableListOf<FileBaselineEntity>()
            val deletions = mutableListOf<String>()
            val total = actions.size.coerceAtLeast(1)

            actions.forEachIndexed { idx, (item, action) ->
                if (!isActive()) {
                    if (upserts.isNotEmpty()) baselineDao.upsertAll(upserts)
                    if (deletions.isNotEmpty()) baselineDao.deletePaths(repoId, deletions)
                    return@withContext GitResult.Failure(GitError.Cancelled())
                }
                val rel = item.relativePath
                onProgress(
                    GitProgress(
                        taskTitle = "Syncing folder",
                        completed = idx + 1,
                        total = actions.size,
                        fraction = (idx + 1).toFloat() / total.toFloat(),
                        detail = "${idx + 1}/${actions.size} · ${rel.substringAfterLast('/')}",
                    ),
                )

                when (action) {
                    SyncActionType.EXPORT_TO_SAF -> {
                        val src = SecurityUtils.resolveSafeRepoFile(repoDir, rel) ?: return@forEachIndexed
                        if (src.exists() && src.isFile) {
                            writeFileToSaf(treeUri, src, rel, dirCache, childrenCache)
                            val hash = item.internalSha ?: SecurityUtils.sha256Hex(src)
                            upserts.add(FileBaselineEntity(repoId, rel, hash, lastDirection = "EXPORT"))
                        }
                    }
                    SyncActionType.IMPORT_TO_REPO -> {
                        val dst = SecurityUtils.resolveSafeRepoFile(repoDir, rel) ?: return@forEachIndexed
                        val docId = findSafDocId(treeUri, rel, dirCache, childrenCache) ?: return@forEachIndexed
                        dst.parentFile?.mkdirs()
                        val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
                        resolver.openInputStream(docUri)?.use { input ->
                            dst.outputStream().use { output -> input.copyTo(output) }
                        }
                        val hash = SecurityUtils.sha256Hex(dst)
                        upserts.add(FileBaselineEntity(repoId, rel, hash, lastDirection = "IMPORT"))
                    }
                    SyncActionType.DELETE_FROM_SAF -> {
                        val docId = findSafDocId(treeUri, rel, dirCache, childrenCache)
                        if (docId != null) {
                            val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
                            DocumentsContract.deleteDocument(resolver, docUri)
                            val parentRel = rel.substringBeforeLast('/', "")
                            childrenCache[parentRel]?.remove(rel.substringAfterLast('/'))
                        }
                        deletions.add(rel)
                    }
                    SyncActionType.DELETE_FROM_REPO -> {
                        val target = SecurityUtils.resolveSafeRepoFile(repoDir, rel)
                        if (target != null && target.exists()) {
                            target.delete()
                        }
                        deletions.add(rel)
                    }
                    SyncActionType.CONFLICT -> Unit
                }
            }

            if (upserts.isNotEmpty()) baselineDao.upsertAll(upserts)
            if (deletions.isNotEmpty()) baselineDao.deletePaths(repoId, deletions)
            GitResult.Success(actions.size)
        } catch (se: SecurityException) {
            GitResult.Failure(GitError.SafPermissionLost("Folder access was revoked during sync."))
        } catch (t: Throwable) {
            GitResult.Failure(GitError.Unknown(SecurityUtils.scrubTokens(t.message ?: "Folder sync failed.")))
        }
    }

    /**
     * Fast incremental export of specific paths (e.g. after a Pull or single-file Save in editor).
     */
    suspend fun exportSpecificPaths(
        repoId: String,
        repoDir: File,
        treeUriString: String,
        paths: List<String>,
        isActive: () -> Boolean = { true },
        onProgress: (GitProgress) -> Unit = {},
    ): GitResult<Int> = withContext(Dispatchers.IO) {
        try {
            val cleanPaths = paths.filterNot { shouldIgnore(it) }.distinct()
            if (cleanPaths.isEmpty()) return@withContext GitResult.Success(0)
            val treeUri = Uri.parse(treeUriString)
            val rootDocId = DocumentsContract.getTreeDocumentId(treeUri)
            val dirCache = mutableMapOf("" to rootDocId)
            val childrenCache = mutableMapOf<String, MutableMap<String, SafDocEntry>>()
            val upserts = mutableListOf<FileBaselineEntity>()
            val deletions = mutableListOf<String>()
            var touched = 0
            cleanPaths.forEachIndexed { idx, rel ->
                if (!isActive()) return@withContext GitResult.Failure(GitError.Cancelled())
                onProgress(
                    GitProgress(
                        taskTitle = "Updating mirror folder",
                        completed = idx + 1,
                        total = cleanPaths.size,
                        fraction = (idx + 1).toFloat() / cleanPaths.size.toFloat(),
                        detail = "${idx + 1}/${cleanPaths.size} · ${rel.substringAfterLast('/')}",
                    ),
                )
                val file = SecurityUtils.resolveSafeRepoFile(repoDir, rel) ?: return@forEachIndexed
                if (file.exists() && file.isFile) {
                    writeFileToSaf(treeUri, file, rel, dirCache, childrenCache)
                    upserts.add(FileBaselineEntity(repoId, rel, SecurityUtils.sha256Hex(file), lastDirection = "EXPORT"))
                    touched++
                } else {
                    val docId = findSafDocId(treeUri, rel, dirCache, childrenCache)
                    if (docId != null) {
                        DocumentsContract.deleteDocument(resolver, DocumentsContract.buildDocumentUriUsingTree(treeUri, docId))
                        touched++
                    }
                    deletions.add(rel)
                }
            }
            if (upserts.isNotEmpty()) baselineDao.upsertAll(upserts)
            if (deletions.isNotEmpty()) baselineDao.deletePaths(repoId, deletions)
            GitResult.Success(touched)
        } catch (se: SecurityException) {
            GitResult.Failure(GitError.SafPermissionLost("Folder access lost. Re-link mirror folder."))
        } catch (t: Throwable) {
            GitResult.Failure(GitError.Unknown(SecurityUtils.scrubTokens(t.message ?: "Export to folder failed.")))
        }
    }

    /**
     * Reads text content of a single file in the SAF folder for conflict diff previewing.
     */
    suspend fun readSafFileText(treeUriString: String, relativePath: String, maxBytes: Int = 256_000): String? =
        withContext(Dispatchers.IO) {
            try {
                val treeUri = Uri.parse(treeUriString)
                val rootDocId = DocumentsContract.getTreeDocumentId(treeUri)
                val dirCache = mutableMapOf("" to rootDocId)
                val childrenCache = mutableMapOf<String, MutableMap<String, SafDocEntry>>()
                val docId = findSafDocId(treeUri, relativePath, dirCache, childrenCache) ?: return@withContext null
                val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
                resolver.openInputStream(docUri)?.use { input ->
                    val bytes = input.readBytes()
                    if (bytes.size > maxBytes) {
                        String(bytes, 0, maxBytes, Charsets.UTF_8) + "\n… (file truncated for preview)"
                    } else {
                        String(bytes, Charsets.UTF_8)
                    }
                }
            } catch (_: Exception) {
                null
            }
        }

    /**
     * Records baseline SHA-256 hashes for all working-tree files right after a clone or export.
     */
    suspend fun recordInitialBaseline(repoId: String, repoDir: File) = withContext(Dispatchers.IO) {
        val files = mutableMapOf<String, File>()
        walkInternal(repoDir, repoDir, files)
        val entities = files.entries
            .filterNot { shouldIgnore(it.key) }
            .take(5000)
            .map { (rel, file) ->
                FileBaselineEntity(
                    repoId = repoId,
                    relativePath = rel,
                    baselineSha256 = SecurityUtils.sha256Hex(file),
                    lastDirection = "CLONE",
                )
            }
        if (entities.isNotEmpty()) baselineDao.upsertAll(entities)
    }

    private fun walkInternal(root: File, current: File, out: MutableMap<String, File>) {
        val list = current.listFiles() ?: return
        for (child in list) {
            if (child.name.equals(".git", ignoreCase = true)) continue
            if (child.isDirectory) {
                walkInternal(root, child, out)
            } else if (child.isFile) {
                val rel = child.relativeTo(root).path.replace(File.separatorChar, '/')
                if (!shouldIgnore(rel)) out[rel] = child
            }
        }
    }

    private fun walkSaf(
        treeUri: Uri,
        dirDocId: String,
        prefix: String,
        out: MutableMap<String, SafDocEntry>,
        ignoredRootDirs: Set<String> = emptySet(),
    ) {
        val children = queryChildren(treeUri, dirDocId)
        for (entry in children.values) {
            if (entry.name.equals(".git", ignoreCase = true)) continue
            if (prefix.isEmpty() && entry.isDirectory && entry.name.lowercase() in ignoredRootDirs) continue
            val rel = if (prefix.isEmpty()) entry.name else "$prefix/${entry.name}"
            if (entry.isDirectory) {
                walkSaf(treeUri, entry.documentId, rel, out, ignoredRootDirs)
            } else if (!shouldIgnore(rel)) {
                out[rel] = entry
            }
        }
    }

    private fun queryChildren(treeUri: Uri, parentDocId: String): MutableMap<String, SafDocEntry> {
        val result = mutableMapOf<String, SafDocEntry>()
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentDocId)
        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_SIZE,
            DocumentsContract.Document.COLUMN_LAST_MODIFIED,
        )
        resolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
            val idIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
            val nameIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
            val mimeIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
            val sizeIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_SIZE)
            val modIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_LAST_MODIFIED)
            while (cursor.moveToNext()) {
                val id = cursor.getString(idIdx) ?: continue
                val name = cursor.getString(nameIdx) ?: continue
                val mime = cursor.getString(mimeIdx) ?: "application/octet-stream"
                val isDir = mime == DocumentsContract.Document.MIME_TYPE_DIR
                val size = if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) cursor.getLong(sizeIdx) else 0L
                val mod = if (modIdx >= 0 && !cursor.isNull(modIdx)) cursor.getLong(modIdx) else 0L
                result[name] = SafDocEntry(id, name, isDir, size, mod, mime)
            }
        }
        return result
    }

    private fun ensureDirDocId(
        treeUri: Uri,
        relativeDir: String,
        dirCache: MutableMap<String, String>,
        childrenCache: MutableMap<String, MutableMap<String, SafDocEntry>>,
    ): String {
        val clean = relativeDir.trim('/').replace('\\', '/')
        dirCache[clean]?.let { return it }
        if (clean.isEmpty()) return dirCache.getValue("")

        val parts = clean.split('/')
        var currentPath = ""
        var currentDocId = dirCache.getValue("")
        for (segment in parts) {
            val nextPath = if (currentPath.isEmpty()) segment else "$currentPath/$segment"
            val cached = dirCache[nextPath]
            if (cached != null) {
                currentPath = nextPath
                currentDocId = cached
                continue
            }
            val siblings = childrenCache.getOrPut(currentPath) { queryChildren(treeUri, currentDocId) }
            val existing = siblings[segment]
            if (existing != null && existing.isDirectory) {
                dirCache[nextPath] = existing.documentId
                currentDocId = existing.documentId
            } else {
                val parentUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, currentDocId)
                val created = DocumentsContract.createDocument(
                    resolver,
                    parentUri,
                    DocumentsContract.Document.MIME_TYPE_DIR,
                    segment,
                ) ?: error("Unable to create folder $nextPath")
                val newId = DocumentsContract.getDocumentId(created)
                val entry = SafDocEntry(newId, segment, true, 0L, System.currentTimeMillis(), DocumentsContract.Document.MIME_TYPE_DIR)
                siblings[segment] = entry
                dirCache[nextPath] = newId
                currentDocId = newId
            }
            currentPath = nextPath
        }
        return currentDocId
    }

    private fun findSafDocId(
        treeUri: Uri,
        relativePath: String,
        dirCache: MutableMap<String, String>,
        childrenCache: MutableMap<String, MutableMap<String, SafDocEntry>>,
    ): String? {
        val parentRel = relativePath.substringBeforeLast('/', "")
        val name = relativePath.substringAfterLast('/')
        var currentPath = ""
        var currentDocId = dirCache.getValue("")
        if (parentRel.isNotEmpty()) {
            for (seg in parentRel.split('/')) {
                val nextPath = if (currentPath.isEmpty()) seg else "$currentPath/$seg"
                val siblings = childrenCache.getOrPut(currentPath) { queryChildren(treeUri, currentDocId) }
                val entry = siblings[seg] ?: return null
                if (!entry.isDirectory) return null
                dirCache[nextPath] = entry.documentId
                currentPath = nextPath
                currentDocId = entry.documentId
            }
        }
        val siblings = childrenCache.getOrPut(parentRel) { queryChildren(treeUri, currentDocId) }
        return siblings[name]?.documentId
    }

    private fun writeFileToSaf(
        treeUri: Uri,
        sourceFile: File,
        relativePath: String,
        dirCache: MutableMap<String, String>,
        childrenCache: MutableMap<String, MutableMap<String, SafDocEntry>>,
    ) {
        val parentRel = relativePath.substringBeforeLast('/', "")
        val fileName = relativePath.substringAfterLast('/')
        val parentDocId = ensureDirDocId(treeUri, parentRel, dirCache, childrenCache)
        val siblings = childrenCache.getOrPut(parentRel) { queryChildren(treeUri, parentDocId) }
        val existing = siblings[fileName]

        val targetUri: Uri = if (existing != null && !existing.isDirectory) {
            DocumentsContract.buildDocumentUriUsingTree(treeUri, existing.documentId)
        } else {
            val ext = fileName.substringAfterLast('.', "").lowercase()
            val mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: "application/octet-stream"
            val parentUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, parentDocId)
            val created = DocumentsContract.createDocument(resolver, parentUri, mime, fileName)
                ?: error("Unable to create file $relativePath in mirror folder")
            val newId = DocumentsContract.getDocumentId(created)
            siblings[fileName] = SafDocEntry(newId, fileName, false, sourceFile.length(), System.currentTimeMillis(), mime)
            created
        }

        resolver.openOutputStream(targetUri, "wt")?.use { output ->
            sourceFile.inputStream().use { input -> input.copyTo(output) }
        } ?: error("Cannot open output stream for $relativePath")
    }

    private fun sha256Saf(treeUri: Uri, docId: String): String? {
        return try {
            val uri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
            resolver.openInputStream(uri)?.use { input ->
                val digest = MessageDigest.getInstance("SHA-256")
                val buf = ByteArray(8192)
                while (true) {
                    val read = input.read(buf)
                    if (read <= 0) break
                    digest.update(buf, 0, read)
                }
                digest.digest().joinToString("") { "%02x".format(it) }
            }
        } catch (_: Exception) {
            null
        }
    }
}
