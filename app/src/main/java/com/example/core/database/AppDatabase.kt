package com.example.core.database

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        RepositoryEntity::class,
        SyncLogEntity::class,
        CommitBookmarkEntity::class,
        FileBaselineEntity::class,
    ],
    version = 1,
    exportSchema = false,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun repositoryDao(): RepositoryDao
    abstract fun syncLogDao(): SyncLogDao
    abstract fun commitBookmarkDao(): CommitBookmarkDao
    abstract fun fileBaselineDao(): FileBaselineDao

    companion object {
        fun build(context: Context): AppDatabase =
            Room.databaseBuilder(
                context.applicationContext,
                AppDatabase::class.java,
                "pocketgit.db",
            )
                .fallbackToDestructiveMigration(dropAllTables = true)
                .build()
    }
}
