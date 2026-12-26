# Android Git Client — Complete Engineering & Architecture Plan

**Package / Application ID:** `ainzkowfi.gitapp.com`  
**Platform:** Android (minSdk 26 / Android 8.0, targetSdk 36 / compileSdk 36)  
**Language & UI:** Kotlin 2.x · Jetpack Compose · **Material 3 Expressive** (`material3:1.5.0`)  
**Git Engine:** Eclipse JGit (pure JVM — zero NDK cross-compilation)  
**Auth Strategy (v1):** HTTPS Personal Access Token (PAT) stored with Android Keystore behind an extensible `GitAuthProvider` interface (OAuth intentionally deferred from v1)  
**Storage Strategy:** App-private internal Git repository (`filesDir/repos/<repoId>`) + optional incremental mirror to a user-picked **Storage Access Framework (`OpenDocumentTree`)** folder  
**Document Status:** Blueprint v1.0 — Prepared December 26, 2026

---

## 1. Executive Overview & Problem Statement

### 1.1 The Problem This App Solves

Managing code or text repositories from an Android phone using a browser forces a painful workflow: every time a remote repository receives new commits, you have to redownload the entire ZIP archive, extract it manually, overwrite old files, and lose all visibility into what actually changed. You also cannot inspect commit history, read clean diffs, or safely edit files and push changes back.

### 1.2 Core Product Goals

1. **Clone Once, Update Incrementally:** Replace full ZIP redownloads with a real on-device Git engine (`clone`, `fetch`, `pull`) so only missing packfile objects and deltas traverse the network.
2. **User-Picked Working Folder (Scoped Storage Safe):** Let users choose *where* extracted working files live on their phone (via `OpenDocumentTree`) for use in external editors, compilers, or file managers—without sacrificing JGit's speed or POSIX-like reliability.
3. **Commit History & Fast Diff Viewer:** Paginated commit log (`git.log()`) and a unified diff viewer (`DiffFormatter`) with crisp add/remove tinting, hunk headers, file chips, and memory-safe truncation.
4. **On-Device Editing, Staging, Commit & Push:** Inspect working-tree status (`git.status()`), edit files in an integrated lightweight monospace editor (or sync edits back from the picked SAF folder), stage/unstage, commit, and push to the remote host.
5. **Expressive Material 3 UX & Rich Background Feedback:** Every network, JGit, and SAF sync operation reports live progress, phase names, item counts, and safe cancellation using Material 3 Expressive motion and wavy progress indicators.
6. **Lean v1 Authentication (No OAuth Yet):** Ship quickly with HTTPS Personal Access Tokens (PAT) encrypted locally via Android Keystore, isolated behind `GitAuthProvider` so SSH keys or OAuth (Device Flow / PKCE) can be dropped in later with zero Git-layer refactoring.

### 1.3 Non-Goals for v1 (Intentional Scope Guardrails)

- **No OAuth / WebView Login in v1:** Avoids app-review/client-secret/callback complexity until core Git workflows are rock-solid.
- **No Interactive 3-Way Merge Conflict Resolver in v1:** Pulls use fast-forward-only (`FastForwardMode.FF_ONLY`). Diverged branches show a clear warning and safe options instead of complex mobile conflict UI.
- **No Full IDE Features:** No LSP, compiler toolchain, syntax-tree refactoring, or multi-cursor code editor. The built-in editor focuses on clean monospace reading/editing with line numbers.
- **No Direct Git Operations Inside `/sdcard`:** The `.git` directory never lives in SAF/Scoped Storage.

---

## 2. System Architecture & Package Blueprint

### 2.1 High-Level Layered Architecture

The app follows **MVVM + Clean Architecture** with unidirectional data flow (`StateFlow` + immutable UI states). Each repository has a dedicated coroutine `Mutex` so no two mutating Git operations can ever corrupt the same `.git` directory simultaneously.

```mermaid
flowchart TB
    subgraph UI["Presentation Layer (Jetpack Compose + Material 3 Expressive)"]
        ReposUI["RepositoriesScreen\n(Repo cards, SplitButton, FABMenu)"]
        HistoryUI["HistoryScreen\n(Paginated log, branch badge)"]
        DiffUI["DiffViewerScreen\n(Unified diff, FloatingToolbar)"]
        ChangesUI["ChangesAndEditorScreen\n(Status, stage, editor, commit/push)"]
        SettingsUI["SettingsAuthScreen\n(PAT vault, SAF defaults, sync prefs)"]
        Banner["GlobalJobBanner\n(LinearWavyProgressIndicator + Cancel)"]
    end

    subgraph VM["State Layer (ViewModels + StateFlow)"]
        ReposVM["RepositoriesViewModel"]
        HistoryVM["HistoryViewModel"]
        DiffVM["DiffViewModel"]
        ChangesVM["ChangesViewModel"]
        JobCoord["GitJobCoordinator\n(activeJobs: Map<repoId, RepoJobState>)"]
    end

    subgraph Domain["Domain Layer (Use Cases + Interfaces)"]
        GitIface["GitRepository (interface)"]
        AuthIface["GitAuthProvider (interface)"]
        SafIface["SafSyncEngine (interface)"]
        DiffParser["UnifiedDiffParser\n(Dispatchers.Default)"]
    end

    subgraph Data["Data & Engine Layer (Dispatchers.IO)"]
        JGitImpl["JGitRepositoryImpl\n(Per-repo Mutex + ThrottledProgressMonitor)"]
        PatAuth["PatAuthProvider\n(Keystore AES-GCM EncryptedStore)"]
        SafImpl["SafSyncEngineImpl\n(Diff-based forward/reverse sync + URI cache)"]
        RoomDB["AppDatabase (Room)\n(repositories, sync_logs, bookmarks)"]
        InternalFS["Internal Storage\nfilesDir/repos/<repoId>/.git"]
        ExternalSAF["User-Picked Folder\n(content:// tree URI)"]
        Remote["Remote Git Host\n(GitHub / GitLab / Gitea HTTPS)"]
        FGS["GitSyncForegroundService\n(Notification progress when backgrounded)"]
    end

    UI --> VM
    VM --> Banner
    ReposVM --> JobCoord
    HistoryVM --> GitIface
    DiffVM --> GitIface
    DiffVM --> DiffParser
    ChangesVM --> JobCoord
    JobCoord --> GitIface
    JobCoord --> SafIface
    JobCoord --> FGS

    GitIface -.implemented by.-> JGitImpl
    AuthIface -.implemented by.-> PatAuth
    SafIface -.implemented by.-> SafImpl

    JGitImpl --> AuthIface
    JGitImpl --> InternalFS
    JGitImpl --> Remote
    SafImpl --> InternalFS
    SafImpl --> ExternalSAF
    ReposVM --> RoomDB
    ChangesVM --> RoomDB
```

### 2.2 Complete Package & Directory Structure (`ainzkowfi.gitapp.com`)

```text
app/src/main/java/ainzkowfi/gitapp/com/
├── GitAppApplication.kt                 # @HiltAndroidApp + notification channels
├── MainActivity.kt                      # Edge-to-edge Activity hosting MaterialExpressiveTheme
│
├── core/
│   ├── common/
│   │   ├── AppDispatchers.kt            # Injected IO / Default / Main dispatchers
│   │   ├── Result.kt                    # Sealed GitResult<T> with typed GitError
│   │   └── TimeFormatter.kt             # Relative timestamps ("2m ago", "Yesterday")
│   ├── designsystem/
│   │   ├── Theme.kt                     # MaterialExpressiveTheme + MotionScheme.expressive()
│   │   ├── Color.kt                     # Dynamic + fallback seed palettes + diff colors
│   │   ├── Type.kt                      # Emphasized display/title + JetBrains Mono / monospace
│   │   ├── Shape.kt                     # Expressive rounded corner scale
│   │   └── components/
│   │       ├── WavySyncBar.kt           # LinearWavyProgressIndicator + phase/count labels
│   │       ├── RepoSyncSpinner.kt       # CircularWavyProgressIndicator badge
│   │       ├── GlobalJobBanner.kt       # Persistent bottom job strip + Cancel button
│   │       └── ShimmerSkeleton.kt       # History & diff skeleton placeholder rows
│   ├── security/
│   │   ├── KeystoreCipher.kt            # Android Keystore AES-256-GCM encrypt/decrypt
│   │   └── CredentialVault.kt           # Encrypted DataStore storing PATs keyed by host/repoId
│   └── database/
│       ├── AppDatabase.kt               # Room database v1
│       ├── dao/
│       │   ├── RepositoryDao.kt
│       │   ├── SyncLogDao.kt
│       │   └── CommitBookmarkDao.kt
│       └── entity/
│           ├── RepositoryEntity.kt
│           ├── SyncLogEntity.kt
│           └── CommitBookmarkEntity.kt
│
├── domain/
│   ├── model/
│   │   ├── RepoSummary.kt
│   │   ├── CommitItem.kt
│   │   ├── DiffModels.kt                # FileDiff, DiffHunk, DiffLine, LineType
│   │   ├── WorkingTreeStatus.kt         # Modified, Staged, Untracked, Deleted, Conflicted
│   │   ├── RepoJobState.kt              # Idle, Running, SyncingFolder, Success, Error, Cancelled
│   │   └── SyncDirection.kt             # INTERNAL_ONLY, MIRROR_TO_SAF, REVERSE_FROM_SAF
│   ├── auth/
│   │   └── GitAuthProvider.kt           # Interface returning JGit CredentialsProvider
│   ├── git/
│   │   ├── GitRepository.kt             # Core Git contract
│   │   └── UnifiedDiffParser.kt         # Pure-Kotlin parser (tested without Android)
│   └── sync/
│       └── SafSyncEngine.kt             # Forward & reverse incremental SAF sync contract
│
├── data/
│   ├── auth/
│   │   └── PatAuthProvider.kt           # HTTPS PAT CredentialsProvider implementation
│   ├── git/
│   │   ├── JGitRepositoryImpl.kt        # Eclipse JGit implementation + per-repo Mutex
│   │   ├── ThrottledProgressMonitor.kt  # Bridges JGit ProgressMonitor -> Flow (100ms throttle)
│   │   ├── RepoLockManager.kt           # ConcurrentHashMap<String, Mutex>
│   │   └── GitErrorMapper.kt            # Translates JGit/IO exceptions into GitError
│   ├── sync/
│   │   ├── SafSyncEngineImpl.kt         # DocumentsContract + cached URI map incremental sync
│   │   ├── GitIgnoreMatcher.kt          # Lightweight exclusion check + hard .git/ skip
│   │   └── FileHasher.kt                # Streaming SHA-256 for safe reverse-sync detection
│   ├── service/
│   │   ├── GitJobCoordinator.kt         # App-scoped job registry + cancellation handles
│   │   └── GitSyncForegroundService.kt  # Keeps long clones/pulls alive with notification progress
│   └── worker/
│       └── PeriodicFetchWorker.kt       # Optional WorkManager background fetch check
│
├── di/
│   ├── AppModule.kt                     # Dispatchers, ContentResolver, File roots
│   ├── DatabaseModule.kt                # Room DB + DAOs
│   ├── GitModule.kt                     # Binds GitRepository, GitAuthProvider, SafSyncEngine
│   └── SecurityModule.kt                # KeystoreCipher, CredentialVault
│
└── ui/
    ├── navigation/
    │   ├── AppNavGraph.kt               # Type-safe Navigation Compose routes
    │   └── Routes.kt                    # @Serializable route definitions
    ├── repos/
    │   ├── RepositoriesScreen.kt
    │   ├── RepositoriesViewModel.kt
    │   └── AddRepoSheet.kt              # URL, PAT, branch, SAF folder picker
    ├── history/
    │   ├── HistoryScreen.kt
    │   └── HistoryViewModel.kt
    ├── diff/
    │   ├── DiffViewerScreen.kt
    │   └── DiffViewModel.kt
    ├── changes/
    │   ├── ChangesScreen.kt
    │   ├── FileEditorScreen.kt
    │   └── ChangesViewModel.kt
    └── settings/
        ├── SettingsScreen.kt
        └── SettingsViewModel.kt
```

---

## 3. Technology Stack & Gradle Configuration

### 3.1 Core Library Rationale

| Layer | Dependency | Version Guidance | Rationale |
| :--- | :--- | :--- | :--- |
| UI Framework | Jetpack Compose + **Material 3 Expressive** | `androidx.compose.material3:material3:1.5.0` (stable Nov 2026) | Ships `MaterialExpressiveTheme`, `MotionScheme.expressive()`, `LinearWavyProgressIndicator`, `CircularWavyProgressIndicator`, `ButtonGroup`, `SplitButton`, `HorizontalFloatingToolbar`, and `FloatingActionButtonMenu` as stable APIs. |
| Git Engine | Eclipse JGit (`org.eclipse.jgit`) | `7.x` (latest JVM 17 compatible) or `6.10.x` (if targeting broader JDK compat) | Pure JVM implementation; reliable across `arm64-v8a`, `armeabi-v7a`, and `x86_64` with zero C/NDK toolchain overhead. |
| Dependency Injection | Dagger Hilt | `2.52+` | Standard Android DI with clean `@HiltViewModel` and Service/Worker injection. |
| Persistence | Room + KSP | `2.7+` | Tracks cloned repos, SAF URIs, last synced SHA, bookmarks, and sync history logs. |
| Secrets | Android Keystore + DataStore | `androidx.datastore:datastore-preferences:1.1+` | Native hardware-backed AES-256-GCM encryption via `KeystoreCipher` (no deprecated `EncryptedSharedPreferences` dependency needed). |
| Background Work | WorkManager + ForegroundService | `androidx.work:work-runtime-ktx:2.10+` | Long clones survive screen lock/app switch; optional periodic background fetch checks. |
| Serialization & Nav | Navigation Compose + `kotlinx-serialization` | `2.8+` / `1.7+` | Type-safe navigation routes between Repo List, History, Diff, Changes, and Editor. |
| Icons | `material-icons-extended` or Material Symbols | Explicitly declared | Note: since `material3:1.4+`, `material-icons-core` is no longer transitive; declare explicitly. |

### 3.2 Sample `app/build.gradle.kts`

```kotlin
plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
}

android {
    namespace = "ainzkowfi.gitapp.com"
    compileSdk = 36

    defaultConfig {
        applicationId = "ainzkowfi.gitapp.com"
        minSdk = 26
        targetSdk = 36
        versionCode = 1
        versionName = "1.0.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
        isCoreLibraryDesugaringEnabled = true // Helpful for newer java.time / JGit APIs
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    packaging {
        resources {
            excludes += setOf(
                "META-INF/DEPENDENCIES",
                "META-INF/LICENSE",
                "META-INF/LICENSE.txt",
                "META-INF/NOTICE",
                "META-INF/NOTICE.txt",
                "OSGI-INF/l10n/plugin.properties"
            )
        }
    }
}

dependencies {
    coreLibraryDesugaring("com.android.tools:desugar_jdk_libs:2.1.4")

    // Compose + Material 3 Expressive (stable 1.5.0)
    implementation("androidx.compose.material3:material3:1.5.0")
    implementation("androidx.compose.material:material-icons-extended:1.7.8")
    implementation("androidx.compose.ui:ui-tooling-preview")
    debugImplementation("androidx.compose.ui:ui-tooling")

    // Navigation & Lifecycle
    implementation("androidx.navigation:navigation-compose:2.8.8")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.8.0")

    // Hilt DI
    implementation("com.google.dagger:hilt-android:2.55")
    ksp("com.google.dagger:hilt-compiler:2.55")
    implementation("androidx.hilt:hilt-navigation-compose:1.2.0")

    // Eclipse JGit (HTTPS only for v1; add SSH later if needed)
    implementation("org.eclipse.jgit:org.eclipse.jgit:6.10.0.202406032230-r")
    implementation("org.slf4j:slf4j-android:1.7.36")

    // Room
    implementation("androidx.room:room-runtime:2.7.0")
    implementation("androidx.room:room-ktx:2.7.0")
    ksp("androidx.room:room-compiler:2.7.0")

    // DataStore & Coroutines
    implementation("androidx.datastore:datastore-preferences:1.1.2")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.1")

    // WorkManager (optional periodic fetch)
    implementation("androidx.work:work-runtime-ktx:2.10.0")
    implementation("androidx.hilt:hilt-work:1.2.0")
    ksp("androidx.hilt:hilt-compiler:1.2.0")

    // DocumentFile helper (paired with direct DocumentsContract queries)
    implementation("androidx.documentfile:documentfile:1.0.1")

    // Testing
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.10.1")
}
```

### 3.3 Required `AndroidManifest.xml` Declarations

```xml
<uses-permission android:name="android.permission.INTERNET" />
<uses-permission android:name="android.permission.ACCESS_NETWORK_STATE" />
<uses-permission android:name="android.permission.POST_NOTIFICATIONS" />
<uses-permission android:name="android.permission.FOREGROUND_SERVICE" />
<uses-permission android:name="android.permission.FOREGROUND_SERVICE_DATA_SYNC" />

<application
    android:name=".GitAppApplication"
    android:allowBackup="false"
    android:fullBackupContent="false">
    <!-- Register foreground service with dataSync type -->
    <service
        android:name=".data.service.GitSyncForegroundService"
        android:exported="false"
        android:foregroundServiceType="dataSync" />
</application>
```

> **Note:** Setting `android:allowBackup="false"` prevents Android Auto Backup from accidentally trying to upload gigabytes of `.git` objects or stale Keystore-encrypted credential files that cannot decrypt on a new device.

---

## 4. Data Model & Persistence Layer

### 4.1 Room Database Schema (`AppDatabase`)

```mermaid
erDiagram
    REPOSITORIES ||--o{ SYNC_LOGS : records
    REPOSITORIES ||--o{ COMMIT_BOOKMARKS : pins

    REPOSITORIES {
        string repoId PK "UUID"
        string displayName "User-visible repo name"
        string remoteUrl "HTTPS URL without credentials"
        string localPath "filesDir/repos/{repoId}"
        string defaultBranch "e.g. main"
        string currentBranch "Active checked-out branch"
        string headCommitSha "Latest known HEAD in filesDir"
        string safTreeUri "Nullable content:// URI"
        string safDisplayName "e.g. Documents/MyRepo"
        string lastSyncedCommitSha "Last SHA mirrored to SAF"
        string syncMode "INTERNAL_ONLY | MIRROR_TO_SAF"
        string authKeyId "Nullable key into CredentialVault"
        string gitAuthorName "Commit author name"
        string gitAuthorEmail "Commit author email"
        long lastFetchedEpochMs "Last successful fetch/pull"
        long createdAtEpochMs
        boolean autoFetchEnabled
    }

    SYNC_LOGS {
        long id PK "Auto-increment"
        string repoId FK "CASCADE delete"
        string operation "CLONE | FETCH | PULL | PUSH | SAF_EXPORT | SAF_IMPORT"
        string status "SUCCESS | FAILED | CANCELLED"
        string message "Human-readable summary"
        string fromSha "Nullable old HEAD"
        string toSha "Nullable new HEAD"
        int filesChanged "Files touched"
        long durationMs "Elapsed duration"
        long timestampEpochMs
    }

    COMMIT_BOOKMARKS {
        long id PK "Auto-increment"
        string repoId FK "CASCADE delete"
        string commitSha "Full 40-char SHA"
        string shortMessage "Cached summary"
        string note "Optional user note"
        long createdAtEpochMs
    }
```

### 4.2 Credential Storage (`CredentialVault`)

- **Never** embed PATs in `remoteUrl` (e.g., never store `https://ghp_xxx@github.com/...`).
- **Never** store tokens in Room or plain `SharedPreferences`.
- Generate a dedicated AES-256-GCM master key in `AndroidKeyStore` (`alias = "ainzkowfi_gitapp_pat_key"`).
- Store `Base64(iv + ciphertext)` per `authKeyId` (either shared per host like `host:github.com` or scoped to a single `repo:<repoId>`) inside Preferences DataStore.
- Redact tokens in all exception messages, logs, and `SyncLogEntity.message` entries using a regex scrubber (`ghp_[A-Za-z0-9_]+`, `github_pat_[A-Za-z0-9_]+`, `glpat-[A-Za-z0-9_-]+`).

---

## 5. Git Engine Layer (Eclipse JGit)

### 5.1 Concurrency & Repository Locking

JGit is **not** thread-safe for concurrent mutations on the same `.git` directory. `RepoLockManager` holds a `ConcurrentHashMap<String, Mutex>` keyed by `repoId`:

- **Mutating ops** (`clone`, `fetch`, `pull`, `checkout`, `add`, `reset`, `commit`, `push`, `safExport`, `safImport`) acquire `mutex.withLock { ... }`.
- **Read-only ops** (`log`, `diff`, `status`) also check whether a mutating job is actively writing to `HEAD`/index; if so, they wait briefly or display the previous cached list with an active sync indicator.

### 5.2 Extensible Auth Contract (`GitAuthProvider`)

Designing auth behind a tiny interface keeps v1 lean (PAT only) while making future upgrades effortless:

```kotlin
interface GitAuthProvider {
    /** Returns a JGit CredentialsProvider for the given HTTPS remote URL, or null for public repos. */
    suspend fun credentialsFor(remoteUrl: String, authKeyId: String?): CredentialsProvider?
}

// v1 Implementation: HTTPS Personal Access Token
class PatAuthProvider @Inject constructor(
    private val vault: CredentialVault
) : GitAuthProvider {
    override suspend fun credentialsFor(
        remoteUrl: String,
        authKeyId: String?
    ): CredentialsProvider? {
        if (authKeyId == null) return null
        val token = vault.getToken(authKeyId) ?: return null
        // GitHub, GitLab, Gitea, and Bitbucket all accept PAT over HTTPS.
        // Username "x-access-token" works broadly on GitHub; "oauth2" on GitLab.
        val username = when {
            remoteUrl.contains("gitlab", ignoreCase = true) -> "oauth2"
            else -> "x-access-token"
        }
        return UsernamePasswordCredentialsProvider(username, token)
    }
}
```

### 5.3 Throttled `ProgressMonitor` Bridged to `StateFlow`

JGit invokes `update(completed)` thousands of times per second during packfile unpacking. Pushing every callback straight to Compose would stall the UI thread. `ThrottledProgressMonitor` throttles emissions to every **100 ms** (or whenever the task title changes, or progress hits 100%):

```kotlin
class ThrottledProgressMonitor(
    private val isJobActive: () -> Boolean,
    private val onProgress: (GitProgress) -> Unit,
    private val minEmitIntervalMs: Long = 100L
) : ProgressMonitor {

    private var currentTask: String = "Preparing…"
    private var totalWork: Int = ProgressMonitor.UNKNOWN
    private var completedWork: Int = 0
    private var lastEmitMs: Long = 0L

    override fun start(totalTasks: Int) = Unit

    override fun beginTask(title: String?, totalWork: Int) {
        currentTask = title?.takeIf { it.isNotBlank() } ?: "Working…"
        this.totalWork = totalWork
        this.completedWork = 0
        emit(force = true)
    }

    override fun update(completed: Int) {
        completedWork += completed
        emit(force = false)
    }

    override fun endTask() {
        if (totalWork > 0) completedWork = totalWork
        emit(force = true)
    }

    override fun isCancelled(): Boolean = !isJobActive()

    override fun showDuration(enabled: Boolean) = Unit

    private fun emit(force: Boolean) {
        val now = System.currentTimeMillis()
        if (!force && (now - lastEmitMs) < minEmitIntervalMs) return
        lastEmitMs = now
        val fraction = if (totalWork > 0) {
            (completedWork.toFloat() / totalWork.toFloat()).coerceIn(0f, 1f)
        } else {
            null // Indeterminate
        }
        onProgress(
            GitProgress(
                taskTitle = currentTask,
                completed = completedWork,
                total = if (totalWork > 0) totalWork else null,
                fraction = fraction
            )
        )
    }
}
```

### 5.4 Supported Git Operations Matrix

| Method | JGit Command | Dispatcher | Behavior & Notes |
| :--- | :--- | :--- | :--- |
| `clone(url, dest, branch, auth, monitor)` | `Git.cloneRepository()` | `IO` | Supports optional shallow clone (`setDepth(1)`) toggle for huge repos with a "Fetch full history" option later. |
| `fetch(repoId, auth, monitor)` | `git.fetch()` | `IO` | Downloads new objects without modifying working tree. Computes `ahead / behind` counts. |
| `pull(repoId, auth, monitor)` | `git.pull().setFastForward(FF_ONLY)` | `IO` | Records `oldHead` before and `newHead` after. Returns `PullOutcome(oldHead, newHead, changedPaths)`. |
| `log(repoId, skip, limit)` | `git.log().setSkip(skip).setMaxCount(limit)` | `IO` | Paginated (e.g., 50 commits per page) so massive histories load instantaneously. |
| `commitDiff(repoId, sha)` | `DiffFormatter` + `CanonicalTreeParser` | `Default` / `IO` | Compares commit tree against parent tree (or `EmptyTreeIterator` for the initial root commit). |
| `workingTreeStatus(repoId)` | `git.status().call()` | `IO` | Buckets paths into `staged`, `modified`, `untracked`, `deleted`, and `conflicted`. |
| `workingTreeDiff(repoId, path)` | `git.diff()` | `IO` | Compares index vs. working tree (or `HEAD` vs. index for staged diffs). |
| `stage(repoId, paths)` / `unstage` | `git.add()` / `git.reset()` | `IO` | Handles deletions properly (`setUpdate(true)` when staging removed files). |
| `commit(repoId, msg, author)` | `git.commit()` | `IO` | Validates non-empty message, author name/email, and at least one staged change. |
| `push(repoId, auth, monitor)` | `git.push()` | `IO` | Inspects `RemoteRefUpdate.Status` (`OK`, `UP_TO_DATE`, `REJECTED_NONFASTFORWARD`, etc.) and returns typed outcomes. |
| `listBranches(repoId)` / `checkout` | `git.branchList()` / `git.checkout()` | `IO` | Warns before switching branches if the working tree has uncommitted edits. |

---

## 6. Two-Folder Storage & Incremental SAF Sync Engine

### 6.1 Why Split Internal Storage from the User-Picked Folder

Android Scoped Storage (`content://` URIs returned by `OpenDocumentTree`) cannot be used directly with `java.io.File`, which Eclipse JGit requires for `.git/objects`, packfile memory-mapping, locks, and atomic renames. Splitting storage solves both constraints cleanly:

- **`context.filesDir/repos/<repoId>/` (Source of Truth):** Holds the real `.git` repository and a clean mirror of the working tree. Extremely fast local filesystem I/O.
- **User-Picked SAF Folder (`content://...tree/...`):** Optional external mirror chosen via `ActivityResultContracts.OpenDocumentTree()` with `takePersistableUriPermission(READ | WRITE)`. Only working-tree files are copied—**`.git/` is never mirrored**.

### 6.2 Incremental Forward Sync (`Pull → Export`) & Reverse Sync (`Folder → Commit → Push`)

```mermaid
sequenceDiagram
    actor User
    participant App as GitJobCoordinator
    participant JGit as JGitRepositoryImpl (filesDir)
    participant SAF as SafSyncEngineImpl (content://)
    participant Room as Room DB
    participant Host as Remote HTTPS Git

    Note over User,Host: Flow A — Incremental Pull & Export to Picked Folder
    User->>App: Tap Pull on Repo Card
    App->>Room: Read RepoEntity (oldHead, safTreeUri)
    App->>JGit: pull(FF_ONLY, ThrottledProgressMonitor)
    JGit->>Host: HTTPS fetch missing packfile objects
    Host-->>JGit: New commits / deltas
    JGit-->>App: PullOutcome(oldHead, newHead)
    App->>JGit: diffEntries(oldHead, newHead)
    JGit-->>App: [ADD, MODIFY, DELETE] paths (skip .git/)
    loop Each changed entry (URI cache avoids O(n) findFile)
        App->>SAF: Copy added/modified or delete removed file
        SAF-->>App: Progress (i / N, currentFileName)
    end
    App->>Room: Update headCommitSha, lastSyncedCommitSha, SyncLog
    App-->>User: Snackbar "Pulled 3 commits · 5 files synced"

    Note over User,Host: Flow B — External Edit in Picked Folder → Push
    User->>App: Tap "Sync from folder"
    App->>SAF: Walk external folder & compare SHA-256 vs filesDir
    SAF-->>JGit: Copy only modified/new external files into filesDir
    App->>JGit: status() → show changed files
    User->>App: Stage, write message, tap Commit & Push
    App->>JGit: add() → commit() → push(PAT)
    JGit->>Host: Upload new commit objects
    Host-->>JGit: RemoteRefUpdate OK
    App->>Room: Update headCommitSha & lastSyncedCommitSha
    App-->>User: Success confirmation
```

### 6.3 Performance Rules for SAF Syncing

1. **Never use `DocumentFile.findFile()` in a nested loop:** Each call fires a separate IPC query to Android's `MediaProvider` (`O(n)` per segment). On a 500-file repo, that can take minutes.
2. **Use `DocumentsContract` directly + a per-run directory URI cache:** Maintain `dirCache: MutableMap<String, String>` mapping relative folder paths (`"app/src/main"`) to their `documentId`. Query children of each parent directory once per sync run to build an in-memory map of `displayName → (documentId, isDir, lastModified, size)`.
3. **Skip `.git/` unconditionally** and respect a lightweight `.gitignore` matcher on reverse sync so temporary editor swap files (`*.swp`, `.DS_Store`) don't pollute `git.status()`.
4. **Handle revoked permissions gracefully:** If `SecurityException` or missing tree URI occurs, mark the repo badge *"Folder access lost"* with a one-tap **"Re-select folder"** prompt—never delete the internal `.git` repo!

---

## 7. Background Execution & Progress Feedback System

### 7.1 `RepoJobState` State Machine

Every running job is tracked globally by `repoId` inside `GitJobCoordinator.activeJobs: StateFlow<Map<String, RepoJobState>>`.

```mermaid
stateDiagram-v2
    [*] --> Idle
    Idle --> Preparing: User taps Clone / Pull / Push / Sync
    Preparing --> RunningIndeterminate: Negotiating refs / Pushing
    RunningIndeterminate --> RunningDeterminate: JGit reports totalWork > 0
    RunningDeterminate --> RunningIndeterminate: Next task has UNKNOWN total
    RunningDeterminate --> SyncingFolder: Pull finished & SAF mirror enabled
    RunningIndeterminate --> SyncingFolder: Pull finished (no counted phase)
    SyncingFolder --> Succeeded: All changed files copied
    RunningDeterminate --> Succeeded: Internal-only Pull / Push complete
    RunningIndeterminate --> Succeeded: Internal-only op complete

    Preparing --> Cancelling: User taps Cancel
    RunningIndeterminate --> Cancelling: User taps Cancel
    RunningDeterminate --> Cancelling: User taps Cancel
    SyncingFolder --> Cancelling: User taps Cancel
    Cancelling --> Cancelled: isCancelled() == true & cleanup done

    Preparing --> Failed: Auth / Network / Conflict error
    RunningIndeterminate --> Failed: Auth / Network / Conflict error
    RunningDeterminate --> Failed: Auth / Network / Conflict error
    SyncingFolder --> Failed: SAF permission / disk full error

    Succeeded --> Idle: After UI acknowledgment
    Failed --> Idle: User dismisses or retries
    Cancelled --> Idle: User dismisses
```

### 7.2 UI Hint & Indicator Mapping

| Operation | Exact Visual Hint | Cancelable? | Survives Backgrounding? |
| :--- | :--- | :--- | :--- |
| **Clone (large repo)** | `LinearWavyProgressIndicator` + phase (*"Receiving objects: 210/500"*) + `GlobalJobBanner` | Yes (`isCancelled()`) | Yes (`GitSyncForegroundService` notification) |
| **Fetch / Pull** | `CircularWavyProgressIndicator` on repo card + `LinearWavyProgressIndicator` in banner | Yes | Yes (if > 2 seconds) |
| **SAF Export / Import** | Determinate `LinearWavyProgressIndicator` + *"Syncing 14/38 · Main.kt"* | Yes (stops cleanly between files) | Yes |
| **Push** | Indeterminate `LinearWavyProgressIndicator` + disabled Push button (*"Pushing 2 commits…"*) | Best-effort before send | Yes |
| **History / Diff Load** | Shimmer skeleton rows in `LazyColumn` | Automatic on navigation exit | No (fast local op) |
| **Working Tree Scan** | Small spinning icon inside Changes tab badge | Automatic | No |
| **Completion** | Checkmark micro-animation + *"Synced just now"* + summary snackbar | — | Notification updates to done |

### 7.3 Safe Cancellation Semantics

- Pressing **Cancel** cancels the coroutine `Job` stored in `GitJobCoordinator`.
- Inside `ThrottledProgressMonitor`, `isCancelled()` immediately returns `true`, telling JGit to abort network streaming cleanly.
- If a **Clone** is cancelled mid-way, delete the incomplete `filesDir/repos/<repoId>` directory inside `finally` (`withContext(NonCancellable)`) so broken partial repos never linger on disk.

---

## 8. Material 3 Expressive UI/UX Specification

### 8.1 Theme & Design Philosophy

The app uses **`MaterialExpressiveTheme`** from `androidx.compose.material3:material3:1.5.0` with `MotionScheme.expressive()`.

- **Where to be expressive:** Navigation transitions, repo action split-buttons, morphing tab button groups, floating toolbars, FAB menu, and **wavy loading/sync progress bars**.
- **Where to stay calm:** Inside the **Diff Viewer** and **File Editor**. No bouncing text, no heavy shapes—just clean monospace typography, high-contrast line numbers, and soft green/red container tints.

```kotlin
@Composable
fun GitAppTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = true,
    content: @Composable () -> Unit
) {
    val context = LocalContext.current
    val colorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        darkTheme -> FallbackDarkColorScheme
        else -> FallbackLightColorScheme
    }

    MaterialExpressiveTheme(
        colorScheme = colorScheme,
        motionScheme = MotionScheme.expressive(),
        typography = GitAppTypography,
        shapes = GitAppShapes,
        content = content
    )
}
```

### 8.2 Dedicated Diff Color Tokens (Accessible Light & Dark)

| Token | Light Mode | Dark Mode | Usage |
| :--- | :--- | :--- | :--- |
| `diffAddedBg` | `#E6F4EA` | `#12331E` | Added line background (`+`) |
| `diffAddedAccent` | `#137333` | `#81C995` | `+` gutter marker & added-count chip |
| `diffRemovedBg` | `#FCE8E6` | `#3C1618` | Removed line background (`-`) |
| `diffRemovedAccent` | `#C5221F` | `#F28B82` | `-` gutter marker & deleted-count chip |
| `diffHunkBg` | `#E8F0FE` | `#1A2B45` | `@@ -a,b +c,d @@` hunk header strip |

### 8.3 Screen Navigation Graph

```mermaid
flowchart LR
    Repos["RepositoriesScreen\n(Start Destination)"]
    Add["AddRepoSheet\n(Modal Bottom Sheet)"]
    Detail["RepoDetailScreen\n(ButtonGroup tabs:\nHistory | Changes | Files)"]
    Diff["DiffViewerScreen\n(Commit or Working Tree diff)"]
    Editor["FileEditorScreen\n(Lightweight monospace editor)"]
    Settings["SettingsScreen\n(PAT vault, author info, auto-fetch)"]

    Repos -->|"FAB Menu: Clone"| Add
    Repos -->|"Top bar icon"| Settings
    Repos -->|"Tap repo card"| Detail
    Detail -->|"Tap commit / changed file"| Diff
    Detail -->|"Tap file in Files/Changes"| Editor
    Diff -->|"Toolbar: Open file"| Editor
    Editor -->|"Toolbar: View diff"| Diff
```

### 8.4 Detailed Screen Specifications

#### Screen 1: `RepositoriesScreen`
- **Top Bar:** App title, Settings icon button, optional search filter icon.
- **Repo Cards (`surfaceContainerLow`, rounded `20.dp`):**
  - Repository display name (emphasized title style) + active branch chip (monospace).
  - Status subtitle: *"Synced 4m ago"* or *"3 files changed"* or *"Folder access lost"*.
  - Right-side indicator: **Split Button** (`SplitButtonDefaults.LeadingButton` = **Pull**, `TrailingButton` = dropdown with *Fetch only*, *Sync from folder*, *Open folder info*, *Delete repo*). While syncing, the leading icon swaps to a `CircularWavyProgressIndicator`.
  - Slim inline `LinearWavyProgressIndicator` at the bottom edge of the card when that specific repo has an active job.
- **FAB Menu (`FloatingActionButtonMenu`):** Expands into *"Clone HTTPS Repo"* (and placeholder/future *"Create Local Repo"*).
- **Persistent Bottom Strip (`GlobalJobBanner`):** Appears above navigation insets whenever any repo is actively running a job while the user is browsing another repo.

#### Screen 2: `AddRepoSheet` (Clone Flow)
- Remote HTTPS URL input (auto-extracts default display name from URL tail).
- Branch input (optional; blank uses remote HEAD).
- Credential selector: *"Public (no token)"*, *"Pick saved PAT"*, or *"Paste new PAT"* (with option to save scoped to host or repo).
- Destination mode toggle (`ButtonGroup`):
  - **App only** (fastest)
  - **Mirror to folder** (launches `OpenDocumentTree`, shows selected path name e.g. `Documents/my-project`).
- **Shallow clone toggle** (*"Latest commit only — faster on mobile data"*).

#### Screen 3: `RepoDetailScreen` (History / Changes / Files)
- **Top Bar:** Repo name, branch selector pill, quick **Pull / Push** split action.
- **Tab Switcher:** M3 Expressive **`ButtonGroup`** with `ToggleButton` items: **History** · **Changes (count badge)** · **Files**.
- **History Tab:** Paginated `LazyColumn` of commit rows showing commit subject (emphasized), author name + relative time, short 7-char SHA badge (monospace), and bookmark icon. Shimmer rows while loading page 1.
- **Changes Tab:** Grouped sections (*Staged*, *Modified*, *Untracked*, *Deleted*). Checkbox toggles stage/unstage. Prominent **"Sync from folder"** button when `syncMode == MIRROR_TO_SAF`. Bottom dock has commit message input + **Commit** + **Commit & Push** buttons.
- **Files Tab:** Simple folder-breadcrumb tree browser backed by `filesDir/repos/<repoId>`. Tapping any text file opens `FileEditorScreen`.

#### Screen 4: `DiffViewerScreen`
- **File Filter Strip:** Horizontal chips for every modified file (`M`, `A`, `D` badge + `+12 -4` counts). Tapping a chip jumps to that file or filters to single-file focus.
- **Unified Diff Body (`LazyColumn`):**
  - Renders each `DiffLine` with old/new line numbers, `+`/`-`/` ` marker, and monospace content.
  - Supports **Horizontal Scroll** mode (default for code) or **Soft Wrap** toggle.
  - Skips binary files with a clean card (*"Binary file changed — 42 KB → 58 KB"*).
  - Truncates diffs exceeding **1,000 lines** per file with a **"Load remaining lines"** button to protect Compose frame rate and memory.
- **Floating Toolbar (`HorizontalFloatingToolbar`):** Auto-hides on downward scroll. Actions: *Toggle Wrap*, *Filter Files*, *Prev/Next Hunk*, *Open in Editor*.

#### Screen 5: `FileEditorScreen`
- Lightweight monospace `BasicTextField` with synced line-number gutter, dirty-dot indicator in the top bar, **Undo/Redo** stack, and floating toolbar with **Save**, **View Diff**, and **Save & Stage**.
- If `syncMode == MIRROR_TO_SAF`, saving writes to `filesDir` first and immediately pushes that single file to the SAF mirror URI so both locations stay consistent.

#### Screen 6: `SettingsScreen`
- Default Git Author Name & Email (required for commits).
- **Saved Personal Access Tokens:** List of saved host/repo tokens (masked: `ghp_••••••9f2a`), add/replace/delete actions.
- Optional **Periodic Background Fetch** toggle (`WorkManager`, default **Off**, configurable interval + Wi-Fi-only constraint).
- Storage usage readout (`filesDir/repos` size) + button to prune unused caches.

---

## 9. Unified Diff Parser Design (`UnifiedDiffParser`)

Running JGit's `DiffFormatter` into a `ByteArrayOutputStream` works well, provided you cap output memory and parse off the main thread (`Dispatchers.Default`):

```kotlin
enum class LineType { CONTEXT, ADDED, REMOVED, HUNK_HEADER, META }

data class DiffLine(
    val type: LineType,
    val oldLineNumber: Int?,
    val newLineNumber: Int?,
    val content: String
)

data class FileDiff(
    val oldPath: String,
    val newPath: String,
    val changeType: String, // ADD, MODIFY, DELETE, RENAME
    val isBinary: Boolean,
    val addedCount: Int,
    val removedCount: Int,
    val isTruncated: Boolean,
    val lines: List<DiffLine>
)
```

- **Hard Cap Strategy:** Stop reading lines per file at `MAX_PREVIEW_LINES = 1_000` unless the user taps *"Load full diff"*.
- **Line-Length Cap:** Clamp individual extremely long single-line minified files (e.g., > 2,000 chars/line) with a visual indicator (`… (line truncated)`) so Compose text layout doesn't hang.
- **Root Commit Edge Case:** When viewing the very first commit in a repository (0 parents), use `EmptyTreeIterator` as the old tree so every initial file shows cleanly as `ADD`.

---

## 10. Security, Error Handling & Edge-Case Matrix

| Scenario / Error | Root Cause | User-Facing Handling & Recovery |
| :--- | :--- | :--- |
| **`TransportException` (401/403)** | Missing, revoked, or under-scoped PAT | Prompt *"Authentication failed — update your token"* with a direct button to open the token sheet for that repo. |
| **`NonFastForward` on Pull/Push** | Remote history diverged from local | Never silently force-push or drop local commits. Explain whether local is ahead, behind, or diverged, and offer *Fetch only* or *Inspect changes*. |
| **SAF `SecurityException`** | User deleted folder or revoked permission | Keep internal `.git` intact. Show *"Folder access lost"* badge and a **"Re-link folder"** action. |
| **Corrupt/Partial Clone** | Network drop or Cancel tapped mid-clone | Delete incomplete `filesDir/repos/<repoId>` in `NonCancellable` cleanup; log cancellation in `SyncLogEntity`. |
| **Out of Disk Space** | Huge repo + large working tree | Catch `IOException` (`ENOSPC`), show clear storage error with current repo size readout. |
| **Uncommitted Edits on Checkout** | User switches branch with dirty working tree | Block destructive checkout; offer *Review Changes* or *Cancel*. |
| **ProGuard / R8 Shrinking** | Release build strips JGit classes/resource bundles | Add keep rules for `org.eclipse.jgit.**`, `org.slf4j.**`, and JGit message properties. |

### Required ProGuard / R8 Rules (`proguard-rules.pro`)

```proguard
-keep class org.eclipse.jgit.** { *; }
-keep interface org.eclipse.jgit.** { *; }
-dontwarn org.eclipse.jgit.**
-dontwarn javax.lang.model.**
-dontwarn java.lang.management.**
-keep class org.slf4j.** { *; }
```

---

## 11. Phased Implementation Roadmap

```mermaid
gantt
    title ainzkowfi.gitapp.com — Build Milestones
    dateFormat  YYYY-MM-DD
    axisFormat  %b %d

    section M1: Core Clone & Pull
    Gradle, M3E Theme, Hilt & Room         :m1a, 2027-01-04, 3d
    Keystore PAT Vault & Auth Interface    :m1b, after m1a, 2d
    JGit Clone/Pull + Throttled Monitor    :m1c, after m1b, 4d
    SAF OpenDocumentTree Incremental Sync  :m1d, after m1c, 3d

    section M2: History & Diffs
    Paginated Commit History Screen        :m2a, after m1d, 3d
    UnifiedDiffParser + Compose Viewer     :m2b, after m2a, 4d
    FloatingToolbar & Diff Truncation      :m2c, after m2b, 2d

    section M3: Edit, Commit & Push
    Working Tree Status & Stage/Unstage    :m3a, after m2c, 3d
    Reverse SAF Sync & SHA-256 Check       :m3b, after m3a, 2d
    FileEditorScreen + Commit & Push       :m3c, after m3b, 4d

    section M4: Background & Polish
    ForegroundService Notification Bar     :m4a, after m3c, 3d
    Branch Switch, Bookmarks & Error UX    :m4b, after m4a, 3d
    Unit/UI Tests & R8 Release Build       :m4c, after m4b, 3d
```

### Milestone Acceptance Criteria

- **Milestone 1 — Stop Redownloading Repos:**
  - Can clone a public or private HTTPS repo (with PAT) into `filesDir/repos/<repoId>`.
  - `LinearWavyProgressIndicator` displays real JGit task title and progress %.
  - Tapping **Pull** downloads only new commits and incrementally mirrors *only changed files* into a user-picked SAF folder.
  - Cancelling a clone cleanly deletes the partial directory.
- **Milestone 2 — Commit History & Diff Viewer:**
  - Commit log paginates smoothly in 50-commit pages without freezing on large repos.
  - Tapping any commit (including the root commit) opens a readable unified diff with file chips, hunk headers, and color-tinted `+`/`-` lines.
  - Binary files and >1,000-line diffs are safely handled without OOM or frame drops.
- **Milestone 3 — Local Edits, Commit & Push:**
  - External edits in the picked SAF folder can be pulled back via **"Sync from folder"**.
  - Built-in monospace editor can open, edit, save, and stage text files.
  - Users can enter a commit message, commit with configured author info, and push over HTTPS using their encrypted PAT.
- **Milestone 4 — Background Reliability & Polish:**
  - Large clones/pulls keep running cleanly via `GitSyncForegroundService` with an Android notification progress bar and Cancel action.
  - Optional `WorkManager` periodic fetch notifies when new remote commits are detected.
  - Release APK built with R8/ProGuard passes all core clone/pull/diff/push smoke tests.

---

## 12. Testing & Verification Strategy

1. **JVM Unit Tests (`src/test`):**
   - `JGitRepositoryImplTest`: Creates real temporary local bare + working Git repos with `JUnit TemporaryFolder` (no network required!) to verify `clone`, `pull --ff-only`, `non-fast-forward` rejection, `log` pagination, `status`, `add`/`reset`, `commit`, and `push`.
   - `UnifiedDiffParserTest`: Covers normal edits, root commit (all `ADD`), renames, deletions, binary detection, empty diffs, and >1,000-line truncation.
   - `ThrottledProgressMonitorTest`: Verifies 100 ms emission throttling, indeterminate fallback (`UNKNOWN` total), forced final `endTask()` emit, and `isCancelled()` propagation.
   - `GitErrorMapperTest`: Ensures PAT tokens are always scrubbed from error strings.
2. **Instrumented / Android Tests (`src/androidTest`):**
   - `AppDatabaseTest`: Verifies Room CRUD and `CASCADE` deletes of `sync_logs` and `commit_bookmarks`.
   - `KeystoreCipherTest`: Verifies encrypt/decrypt round-trip and IV uniqueness.
3. **Manual Device Smoke Tests:**
   - Clone a repo with 1,000+ files over throttled mobile data; lock the screen mid-clone to confirm `GitSyncForegroundService` keeps progress alive.
   - Push a commit from desktop, pull on phone, verify only changed files update in the picked SAF folder (timestamps on untouched files stay intact).
   - Revoke PAT on GitHub and confirm the app shows a clean re-auth prompt without losing local commits or crashing.
   - Revoke folder access in Android settings and verify the *"Folder access lost"* recovery flow works without deleting `.git/`.
