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
    val database: AppDatabase by lazy { AppDatabase.build(appContext) }
    val credentialVault: CredentialVault by lazy { CredentialVault(appContext) }
    val authProvider: PatAuthProvider by lazy { PatAuthProvider(credentialVault) }
    val gitRepository: JGitRepositoryImpl by lazy { JGitRepositoryImpl(authProvider) }
    val branchMirrorStore: BranchMirrorStore by lazy { BranchMirrorStore(appContext) }
    val safSyncEngine: SafSyncEngineImpl by lazy { SafSyncEngineImpl(appContext, database.fileBaselineDao(), branchMirrorStore) }
    val remoteApiClient: RemoteHostApiClient by lazy { RemoteHostApiClient() }
    val remoteRepoCache: RemoteRepoCache by lazy { RemoteRepoCache(appContext) }
    val updateManager: AppUpdateManager by lazy { AppUpdateManager(appContext, credentialVault) }
    val jobCoordinator: GitJobCoordinator by lazy {
        GitJobCoordinator(
            context = appContext,
            repositoryDao = database.repositoryDao(),
            syncLogDao = database.syncLogDao(),
            gitRepo = gitRepository,
            safSyncEngine = safSyncEngine,
            branchMirrorStore = branchMirrorStore,
        )
    }
}
