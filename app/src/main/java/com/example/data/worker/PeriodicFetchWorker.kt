package com.example.data.worker

import android.app.NotificationManager
import android.content.Context
import androidx.core.app.NotificationCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.example.PocketGitApp
import com.example.data.service.GitSyncForegroundService
import com.example.domain.model.GitResult
import java.io.File
import java.util.concurrent.TimeUnit

class PeriodicFetchWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val app = applicationContext as? PocketGitApp ?: return Result.success()
        val container = app.container
        val repos = container.database.repositoryDao().getAll()
        var updatesFound = 0
        for (repo in repos) {
            if (!repo.autoFetchEnabled) continue
            val res = container.gitRepository.fetchRepo(
                repoId = repo.repoId,
                repoDir = File(repo.localPath),
                remoteUrl = repo.remoteUrl,
                authKeyId = repo.authKeyId,
                isActive = { !isStopped },
                onProgress = {},
            )
            if (res is GitResult.Success) {
                val ab = res.data
                container.database.repositoryDao().update(
                    repo.copy(
                        aheadCount = ab.ahead,
                        behindCount = ab.behind,
                        lastFetchedEpochMs = System.currentTimeMillis(),
                    ),
                )
                if (ab.behind > 0) updatesFound++
            }
        }
        if (updatesFound > 0) {
            GitSyncForegroundService.ensureChannels(applicationContext)
            val nm = applicationContext.getSystemService(NotificationManager::class.java)
            val notif = NotificationCompat.Builder(applicationContext, GitSyncForegroundService.CHANNEL_UPDATES)
                .setSmallIcon(android.R.drawable.stat_sys_download_done)
                .setContentTitle("PocketGit updates available")
                .setContentText("$updatesFound repository(ies) have new remote commits ready to pull.")
                .setAutoCancel(true)
                .build()
            nm?.notify(4299, notif)
        }
        return Result.success()
    }

    companion object {
        private const val WORK_NAME = "pocketgit_periodic_fetch"

        fun schedule(context: Context, enabled: Boolean, wifiOnly: Boolean, intervalHours: Int) {
            val wm = WorkManager.getInstance(context)
            if (!enabled) {
                wm.cancelUniqueWork(WORK_NAME)
                return
            }
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(if (wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED)
                .build()
            val req = PeriodicWorkRequestBuilder<PeriodicFetchWorker>(
                intervalHours.coerceIn(1, 24).toLong(),
                TimeUnit.HOURS,
            )
                .setConstraints(constraints)
                .build()
            wm.enqueueUniquePeriodicWork(WORK_NAME, ExistingPeriodicWorkPolicy.UPDATE, req)
        }
    }
}
