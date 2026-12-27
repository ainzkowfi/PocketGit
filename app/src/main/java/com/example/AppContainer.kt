package com.example

import android.content.Context
import com.example.core.database.AppDatabase
import com.example.core.security.CredentialVault
import com.example.data.git.JGitRepositoryImpl
import com.example.data.git.PatAuthProvider
import com.example.data.remote.RemoteHostApiClient
import com.example.data.remote.RemoteRepoCache
import com.example.data.service.GitJobCoordinator
import com.example.data.sync.BranchMirrorStore
import com.example.data.sync.SafSyncEngineImpl
import com.example.data.update.AppUpdateManager

class AppContainer(context: Context) {
    val appContext: Context = context.applicationContext
    val database: AppDatabase = AppDatabase.build(appContext)
    val credentialVault: CredentialVault = CredentialVault(appContext)
    val authProvider: PatAuthProvider = PatAuthProvider(credentialVault)
    val gitRepository: JGitRepositoryImpl = JGitRepositoryImpl(authProvider)
    val branchMirrorStore: BranchMirrorStore = BranchMirrorStore(appContext)
    val safSyncEngine: SafSyncEngineImpl = SafSyncEngineImpl(appContext, database.fileBaselineDao(), branchMirrorStore)
    val remoteApiClient: RemoteHostApiClient = RemoteHostApiClient()
    val remoteRepoCache: RemoteRepoCache = RemoteRepoCache(appContext)
    val updateManager: AppUpdateManager = AppUpdateManager(appContext, credentialVault)
    val jobCoordinator: GitJobCoordinator = GitJobCoordinator(
        context = appContext,
        repositoryDao = database.repositoryDao(),
        syncLogDao = database.syncLogDao(),
        gitRepo = gitRepository,
        safSyncEngine = safSyncEngine,
    )
}
