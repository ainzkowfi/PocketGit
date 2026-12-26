package com.example.core.database

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "repositories")
data class RepositoryEntity(
    @PrimaryKey val repoId: String,
    val displayName: String,
    val remoteUrl: String,
    val localPath: String,
    val defaultBranch: String,
    val currentBranch: String,
    val headCommitSha: String,
    val aheadCount: Int = 0,
    val behindCount: Int = 0,
    val changedFilesCount: Int = 0,
    val safTreeUri: String? = null,
    val safDisplayName: String? = null,
    val safAccessLost: Boolean = false,
    val lastSyncedCommitSha: String? = null,
    val syncMode: String = SYNC_MODE_INTERNAL_ONLY,
    val authKeyId: String? = null,
    val gitAuthorName: String? = null,
    val gitAuthorEmail: String? = null,
    val lastFetchedEpochMs: Long = 0L,
    val createdAtEpochMs: Long = System.currentTimeMillis(),
    val autoFetchEnabled: Boolean = false,
    val isShallow: Boolean = false,
) {
    companion object {
        const val SYNC_MODE_INTERNAL_ONLY = "INTERNAL_ONLY"
        const val SYNC_MODE_MIRROR_TO_SAF = "MIRROR_TO_SAF"
    }
}

@Entity(
    tableName = "sync_logs",
    foreignKeys = [
        ForeignKey(
            entity = RepositoryEntity::class,
            parentColumns = ["repoId"],
            childColumns = ["repoId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("repoId"), Index("timestampEpochMs")],
)
data class SyncLogEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val repoId: String,
    val operation: String,
    val status: String,
    val message: String,
    val fromSha: String? = null,
    val toSha: String? = null,
    val filesChanged: Int = 0,
    val durationMs: Long = 0L,
    val timestampEpochMs: Long = System.currentTimeMillis(),
)

@Entity(
    tableName = "commit_bookmarks",
    foreignKeys = [
        ForeignKey(
            entity = RepositoryEntity::class,
            parentColumns = ["repoId"],
            childColumns = ["repoId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index(value = ["repoId", "commitSha"], unique = true)],
)
data class CommitBookmarkEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val repoId: String,
    val commitSha: String,
    val shortMessage: String,
    val note: String = "",
    val createdAtEpochMs: Long = System.currentTimeMillis(),
)

@Entity(
    tableName = "file_baselines",
    primaryKeys = ["repoId", "relativePath"],
    foreignKeys = [
        ForeignKey(
            entity = RepositoryEntity::class,
            parentColumns = ["repoId"],
            childColumns = ["repoId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("repoId")],
)
data class FileBaselineEntity(
    val repoId: String,
    val relativePath: String,
    val baselineSha256: String,
    val lastSyncedAtEpochMs: Long = System.currentTimeMillis(),
    val lastDirection: String = "CLONE",
)
