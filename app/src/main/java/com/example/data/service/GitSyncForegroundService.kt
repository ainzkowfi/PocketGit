package com.example.data.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.example.MainActivity
import com.example.PocketGitApp
import com.example.R

class GitSyncForegroundService : Service() {

    companion object {
        const val CHANNEL_SYNC = "pocketgit_sync_channel"
        const val CHANNEL_UPDATES = "pocketgit_updates_channel"
        private const val NOTIF_ID = 4201
        private const val ACTION_START_OR_UPDATE = "com.example.action.SYNC_UPDATE"
        private const val ACTION_STOP = "com.example.action.SYNC_STOP"
        private const val ACTION_CANCEL_REPO = "com.example.action.SYNC_CANCEL_REPO"

        private const val EXTRA_REPO_ID = "extra_repo_id"
        private const val EXTRA_TITLE = "extra_title"
        private const val EXTRA_TEXT = "extra_text"
        private const val EXTRA_PROGRESS = "extra_progress" // -1 = indeterminate

        fun ensureChannels(context: Context) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val nm = context.getSystemService(NotificationManager::class.java) ?: return
                val syncChannel = NotificationChannel(
                    CHANNEL_SYNC,
                    context.getString(R.string.notif_channel_sync_name),
                    NotificationManager.IMPORTANCE_LOW,
                ).apply {
                    description = context.getString(R.string.notif_channel_sync_desc)
                }
                val updatesChannel = NotificationChannel(
                    CHANNEL_UPDATES,
                    context.getString(R.string.notif_channel_updates_name),
                    NotificationManager.IMPORTANCE_DEFAULT,
                ).apply {
                    description = context.getString(R.string.notif_channel_updates_desc)
                }
                nm.createNotificationChannel(syncChannel)
                nm.createNotificationChannel(updatesChannel)
            }
        }

        fun showProgress(
            context: Context,
            repoId: String,
            title: String,
            text: String,
            fraction: Float?,
        ) {
            val intent = Intent(context, GitSyncForegroundService::class.java).apply {
                action = ACTION_START_OR_UPDATE
                putExtra(EXTRA_REPO_ID, repoId)
                putExtra(EXTRA_TITLE, title)
                putExtra(EXTRA_TEXT, text)
                putExtra(EXTRA_PROGRESS, if (fraction != null) (fraction * 100).toInt().coerceIn(0, 100) else -1)
            }
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(intent)
                } else {
                    context.startService(intent)
                }
            } catch (_: Exception) {
                // Swallow background start restrictions gracefully; in-app banner still runs
            }
        }

        fun stop(context: Context) {
            try {
                context.stopService(Intent(context, GitSyncForegroundService::class.java))
            } catch (_: Exception) {
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        ensureChannels(this)
        when (intent?.action) {
            ACTION_STOP -> {
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_CANCEL_REPO -> {
                val repoId = intent.getStringExtra(EXTRA_REPO_ID)
                if (!repoId.isNullOrBlank()) {
                    (application as? PocketGitApp)?.container?.jobCoordinator?.cancel(repoId)
                }
                return START_NOT_STICKY
            }
            else -> {
                val repoId = intent?.getStringExtra(EXTRA_REPO_ID).orEmpty()
                val title = intent?.getStringExtra(EXTRA_TITLE) ?: "Syncing repository…"
                val text = intent?.getStringExtra(EXTRA_TEXT) ?: "Working…"
                val progress = intent?.getIntExtra(EXTRA_PROGRESS, -1) ?: -1
                val notification = buildNotification(repoId, title, text, progress)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    startForeground(NOTIF_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
                } else {
                    startForeground(NOTIF_ID, notification)
                }
            }
        }
        return START_NOT_STICKY
    }

    private fun buildNotification(repoId: String, title: String, text: String, progress: Int): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val cancelIntent = PendingIntent.getService(
            this,
            repoId.hashCode(),
            Intent(this, GitSyncForegroundService::class.java).apply {
                action = ACTION_CANCEL_REPO
                putExtra(EXTRA_REPO_ID, repoId)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val builder = NotificationCompat.Builder(this, CHANNEL_SYNC)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(title)
            .setContentText(text)
            .setContentIntent(openIntent)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .addAction(0, getString(R.string.action_cancel), cancelIntent)

        if (progress >= 0) {
            builder.setProgress(100, progress, false)
        } else {
            builder.setProgress(100, 0, true)
        }
        return builder.build()
    }
}
