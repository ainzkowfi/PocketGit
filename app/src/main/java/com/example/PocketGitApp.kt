package com.example

import android.app.Application
import com.example.data.service.GitSyncForegroundService

class PocketGitApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        GitSyncForegroundService.ensureChannels(this)
    }
}
