package com.example.core.database

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface RepositoryDao {
    @Query("SELECT * FROM repositories ORDER BY lastFetchedEpochMs DESC, createdAtEpochMs DESC")
    fun observeAll(): Flow<List<RepositoryEntity>>

    @Query("SELECT * FROM repositories WHERE repoId = :repoId LIMIT 1")
    fun observeById(repoId: String): Flow<RepositoryEntity?>

    @Query("SELECT * FROM repositories WHERE repoId = :repoId LIMIT 1")
    suspend fun getById(repoId: String): RepositoryEntity?

    @Query("SELECT * FROM repositories")
    suspend fun getAll(): List<RepositoryEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: RepositoryEntity)

    @Update
    suspend fun update(entity: RepositoryEntity)

    @Query("DELETE FROM repositories WHERE repoId = :repoId")
    suspend fun deleteById(repoId: String)
}

@Dao
interface SyncLogDao {
    @Query("SELECT * FROM sync_logs WHERE repoId = :repoId ORDER BY timestampEpochMs DESC LIMIT 50")
    fun observeForRepo(repoId: String): Flow<List<SyncLogEntity>>

    @Query("SELECT * FROM sync_logs ORDER BY timestampEpochMs DESC LIMIT 100")
    fun observeRecent(): Flow<List<SyncLogEntity>>

    @Insert
    suspend fun insert(log: SyncLogEntity)

    @Query("DELETE FROM sync_logs WHERE repoId = :repoId")
    suspend fun deleteForRepo(repoId: String)
}

@Dao
interface CommitBookmarkDao {
    @Query("SELECT * FROM commit_bookmarks WHERE repoId = :repoId ORDER BY createdAtEpochMs DESC")
    fun observeForRepo(repoId: String): Flow<List<CommitBookmarkEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(bookmark: CommitBookmarkEntity)

    @Query("DELETE FROM commit_bookmarks WHERE repoId = :repoId AND commitSha = :commitSha")
    suspend fun delete(repoId: String, commitSha: String)
}

@Dao
interface FileBaselineDao {
    @Query("SELECT * FROM file_baselines WHERE repoId = :repoId")
    suspend fun getForRepo(repoId: String): List<FileBaselineEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(items: List<FileBaselineEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(item: FileBaselineEntity)

    @Query("DELETE FROM file_baselines WHERE repoId = :repoId AND relativePath IN (:paths)")
    suspend fun deletePaths(repoId: String, paths: List<String>)

    @Query("DELETE FROM file_baselines WHERE repoId = :repoId")
    suspend fun deleteForRepo(repoId: String)
}
