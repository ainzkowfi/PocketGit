package com.example.domain.model

sealed class GitError(val message: String, val isAuthError: Boolean = false, val isNonFastForward: Boolean = false, val isSafError: Boolean = false) {
    class AuthFailed(message: String) : GitError(message, isAuthError = true)
    class Network(message: String) : GitError(message)
    class NonFastForward(message: String) : GitError(message, isNonFastForward = true)
    class DirtyWorkingTree(message: String) : GitError(message)
    class SafPermissionLost(message: String) : GitError(message, isSafError = true)
    class StorageFull(message: String) : GitError(message)
    class Validation(message: String) : GitError(message)
    class Cancelled(message: String = "Operation cancelled") : GitError(message)
    class Unknown(message: String) : GitError(message)
}

sealed class GitResult<out T> {
    data class Success<T>(val data: T) : GitResult<T>()
    data class Failure(val error: GitError) : GitResult<Nothing>()
}

data class GitProgress(
    val taskTitle: String,
    val completed: Int = 0,
    val total: Int? = null,
    val fraction: Float? = null,
    val detail: String? = null,
)

enum class JobOperation(val label: String) {
    CLONE("Cloning"),
    FETCH("Fetching"),
    PULL("Pulling"),
    PUSH("Pushing"),
    SAF_SCAN("Scanning folder"),
    SAF_SYNC("Syncing folder"),
    COMMIT("Committing"),
    APPLY_PATCH("Applying patch"),
}

sealed class RepoJobState {
    data object Idle : RepoJobState()
    data class Running(
        val repoId: String,
        val repoName: String,
        val operation: JobOperation,
        val phaseTitle: String,
        val detail: String? = null,
        val fraction: Float? = null,
    ) : RepoJobState()
    data class Cancelling(
        val repoId: String,
        val repoName: String,
    ) : RepoJobState()
    data class Succeeded(
        val repoId: String,
        val summary: String,
        val timestampMs: Long = System.currentTimeMillis(),
    ) : RepoJobState()
    data class Failed(
        val repoId: String,
        val error: GitError,
        val timestampMs: Long = System.currentTimeMillis(),
    ) : RepoJobState()
    data class Cancelled(
        val repoId: String,
        val timestampMs: Long = System.currentTimeMillis(),
    ) : RepoJobState()
}

data class RefBadge(
    val name: String,
    val isHead: Boolean = false,
    val isTag: Boolean = false,
    val isRemote: Boolean = false,
)

data class CommitItem(
    val sha: String,
    val shortSha: String,
    val shortMessage: String,
    val fullMessage: String,
    val authorName: String,
    val authorEmail: String,
    val commitTimeEpochMs: Long,
    val parentShas: List<String>,
    val refs: List<RefBadge> = emptyList(),
)

data class BranchInfo(
    val fullName: String,
    val shortName: String,
    val isCurrent: Boolean,
    val isRemote: Boolean,
    val headSha: String,
)

data class BranchOverviewItem(
    val branch: BranchInfo,
    val latestCommit: CommitItem?,
    val aheadCount: Int = 0,
    val behindCount: Int = 0,
    val uniqueCommitsVsBase: Int = 0,
    val isBaseBranch: Boolean = false,
    val remoteHeadSha: String? = null,
)

data class BranchExportResult(
    val folderDisplayPath: String,
    val filesExported: Int,
    val subfolderName: String = "",
    val syncedCommitSha: String = "",
    val repoFolderName: String = "",
    val skippedUnchanged: Boolean = false,
)

enum class PullRequestState {
    OPEN,
    MERGED,
    CLOSED,
}

enum class MergeMethod(val apiValue: String, val label: String) {
    MERGE("merge", "Merge commit"),
    SQUASH("squash", "Squash & merge"),
    REBASE("rebase", "Rebase & merge"),
}

data class PullRequestItem(
    val number: Int,
    val title: String,
    val body: String,
    val state: PullRequestState,
    val isDraft: Boolean,
    val sourceBranch: String,
    val targetBranch: String,
    val headSha: String,
    val author: String,
    val createdAtIso: String,
    val mergedAtIso: String?,
    val closedAtIso: String?,
    val webUrl: String,
    val isGitLab: Boolean = false,
)

data class PullRequestFileChange(
    val filename: String,
    val status: String,
    val additions: Int,
    val deletions: Int,
)

enum class TimelineBranchStatus(val label: String) {
    BASE("Base"),
    ACTIVE("Active"),
    MERGED("Merged"),
    MERGED_DELETED("Merged · Deleted"),
    CLOSED_DELETED("Closed · Deleted"),
}

data class TimelineBranchTrack(
    val id: String,
    val title: String,
    val shortBranchName: String,
    val fullBranchRef: String?, // null if branch is deleted from Git
    val status: TimelineBranchStatus,
    val baseBranchName: String,
    val isCurrentHead: Boolean,
    val isRemoteOnly: Boolean,
    val startEpochMs: Long,
    val endEpochMs: Long,
    val isEnded: Boolean, // true when merged or closed
    val commits: List<CommitItem>,
    val pullRequest: PullRequestItem?,
    val laneIndex: Int,
    val colorIndex: Int,
)

data class AheadBehind(
    val ahead: Int,
    val behind: Int,
)

data class IncomingUpdatesInfo(
    val remoteBranchName: String,
    val commits: List<CommitItem>,
    val changedFiles: List<String>,
)

data class PullOutcome(
    val oldHeadSha: String,
    val newHeadSha: String,
    val changedPaths: List<String>,
    val commitsPulled: Int,
    val upToDate: Boolean,
    val merged: Boolean = false,
    val hasConflicts: Boolean = false,
    val conflictedPaths: List<String> = emptyList(),
)

data class PatchApplyOutcome(
    val filesChanged: List<String>,
    val commitSha: String?,
    val pushed: Boolean = false,
    val pushSummary: String? = null,
)

enum class ConflictResolution {
    OURS,
    THEIRS,
}

data class StashEntry(
    val index: Int,
    val refName: String,
    val sha: String,
    val shortMessage: String,
    val authorName: String,
    val timeEpochMs: Long,
)

data class PushOutcome(
    val status: String,
    val upToDate: Boolean,
    val rejectedNonFastForward: Boolean,
    val summary: String,
)

enum class DiffLineType {
    CONTEXT,
    ADDED,
    REMOVED,
    HUNK_HEADER,
    META,
}

data class DiffLine(
    val type: DiffLineType,
    val oldLineNumber: Int?,
    val newLineNumber: Int?,
    val content: String,
    val isLineTruncated: Boolean = false,
)

data class FileDiff(
    val oldPath: String,
    val newPath: String,
    val changeType: String, // ADD, MODIFY, DELETE, RENAME
    val isBinary: Boolean,
    val addedCount: Int,
    val removedCount: Int,
    val isTruncated: Boolean,
    val totalRawLines: Int,
    val lines: List<DiffLine>,
) {
    val displayPath: String get() = if (changeType == "DELETE") oldPath else newPath
    val shortBadge: String get() = when (changeType) {
        "ADD" -> "A"
        "DELETE" -> "D"
        "RENAME" -> "R"
        else -> "M"
    }
}

enum class ChangeBucket {
    STAGED,
    MODIFIED,
    UNTRACKED,
    DELETED,
    CONFLICTED,
}

data class ChangedFile(
    val path: String,
    val bucket: ChangeBucket,
    val isStaged: Boolean,
)

data class WorkingTreeStatus(
    val staged: List<String>,
    val modified: List<String>,
    val untracked: List<String>,
    val deleted: List<String>,
    val conflicted: List<String>,
) {
    val totalCount: Int
        get() = (staged + modified + untracked + deleted + conflicted).toSet().size
    val isClean: Boolean get() = totalCount == 0
}

enum class SyncActionType {
    EXPORT_TO_SAF,
    IMPORT_TO_REPO,
    DELETE_FROM_SAF,
    DELETE_FROM_REPO,
    CONFLICT,
}

enum class ConflictChoice {
    KEEP_REPO,
    KEEP_FOLDER,
}

data class SyncPlanItem(
    val relativePath: String,
    val action: SyncActionType,
    val internalExists: Boolean,
    val externalExists: Boolean,
    val internalSha: String?,
    val externalSha: String?,
    val baselineSha: String?,
    val internalSize: Long = 0L,
    val externalSize: Long = 0L,
    val conflictChoice: ConflictChoice = ConflictChoice.KEEP_REPO,
)

data class SyncPlan(
    val repoId: String,
    val toExport: List<SyncPlanItem>,
    val toImport: List<SyncPlanItem>,
    val toDeleteSaf: List<SyncPlanItem>,
    val toDeleteRepo: List<SyncPlanItem>,
    val conflicts: List<SyncPlanItem>,
) {
    val isEmpty: Boolean
        get() = toExport.isEmpty() && toImport.isEmpty() && toDeleteSaf.isEmpty() && toDeleteRepo.isEmpty() && conflicts.isEmpty()
    val totalChanges: Int
        get() = toExport.size + toImport.size + toDeleteSaf.size + toDeleteRepo.size + conflicts.size
}

data class RemoteRepoItem(
    val id: String,
    val name: String,
    val fullName: String,
    val cloneUrl: String,
    val description: String,
    val defaultBranch: String,
    val language: String?,
    val stars: Int,
    val isPrivate: Boolean,
    val updatedAtIso: String,
    val ownerAvatarUrl: String?,
)

data class RepoFileEntry(
    val name: String,
    val relativePath: String,
    val isDirectory: Boolean,
    val sizeBytes: Long,
    val lastModifiedMs: Long,
)
