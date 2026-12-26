# PocketGit

**PocketGit** is a native Android Git client built with **Kotlin**, **Jetpack Compose**, **Material 3**, and **Eclipse JGit**. Clone HTTPS repositories once, pull only changed deltas instead of redownloading ZIP archives, visualize branch graphs, inspect syntax-highlighted diffs, edit files on-device, and mirror working trees safely to any folder you pick via Android's Storage Access Framework (SAF).

---

## Features

- **Real On-Device Git Engine (Eclipse JGit)** — Clone (full or shallow), fetch, fast-forward pull, stage/unstage, commit, branch switching/creation, and HTTPS push with per-repository locking and safe cancellation.
- **Two-Folder Storage & Conflict Preview** — Keeps `.git/` safely inside fast app-private storage while optionally mirroring working files (never `.git/`) to any user-picked `OpenDocumentTree` folder. Uses a **3-way SHA-256 hash baseline** to preview exports, imports, deletions, and dual-sided conflicts (*Keep Repo*, *Keep Folder*, or *Compare Diff*) before overwriting anything.
- **Visual Commit Graph & Branch Pills** — Paginated commit history with a custom topological swimlane graph drawn on Compose `Canvas`, color-coded branch/HEAD/tag pills, commit bookmarking, and root-commit diff support.
- **Syntax-Highlighted Diff Viewer & Code Editor** — Pure-Kotlin syntax highlighting for Kotlin, Java, Python, JS/TS, JSON, XML/HTML, Markdown, YAML, Groovy/Gradle, Shell, C/C++, Rust, and Go across both unified diffs (with file chips, hunk jumps, wrap toggle, binary cards, and 1,000-line safety caps) and the built-in editor (with line numbers, Undo/Redo, Find, Save, Save & Stage, and instant single-file SAF mirroring).
- **GitHub & GitLab Repository Browser** — Browse, search, filter (*All*, *Private*, *Public*, *Starred*), and one-tap clone repositories directly using your saved Personal Access Tokens.
- **Hardware-Backed Encrypted PAT Vault** — Personal Access Tokens are encrypted locally via Android Keystore (`AES-256-GCM`) inside Preferences DataStore, excluded from Android Auto Backup (`allowBackup="false"`), and automatically scrubbed from logs and error messages.
- **Foreground Sync & Periodic Background Fetch** — Live wavy progress bars, persistent global job banner with one-tap Cancel, `dataSync` Foreground Service notification for long operations, and optional `WorkManager` periodic fetch checks.
- **Built-In Version Awareness & In-App Updater** — Checks **GitHub Releases** automatically on **every app open** and **every few minutes while actively using the app** (default 5 min, configurable 2–15 min in Settings), downloads the new `.apk` directly inside PocketGit with live wavy progress, and launches Android's package installer via `FileProvider`.
- **Dynamic Material You + Calm Code Surfaces** — Adapts to wallpaper colors on Android 12+ with a curated teal-slate developer fallback palette, `Space Grotesk` + `Inter` + `JetBrains Mono` bundled fonts, and adaptive `NavigationBar` / `NavigationRail` layouts.

---

## Requirements

- Android 7.0+ (`minSdk 24`, `targetSdk 37`)
- JDK 11–21 for local builds (JDK 21 in CI)
- Gradle 9.3.1 (via Android Studio or CLI)

---

## Local Build

```bash
# Assemble a debug APK
./gradlew :app:assembleDebug

# Assemble a release APK (unsigned unless signing env vars are set)
./gradlew :app:assembleRelease
```

---

## GitHub Actions Release Workflow

The workflow at `.github/workflows/build-release-apk.yml` builds and publishes **raw APKs** (not wrapped in `.zip` artifacts) directly to **GitHub Releases**:

- **Triggers:**
  - Push any change to the **`main`** branch → automatically builds & updates the **Release APK** (`pocketgit-release.apk`) and sets the release page description to the newest commits.
  - Push a tag matching `v*` (e.g., `git tag v1.1 && git push origin v1.1`) → builds & publishes **Release APK** (`pocketgit-release.apk`) with commits since the previous tag as the release description.
  - Manual run from **Actions → Build Release APK → Run workflow** → choose `release` or `debug`.
- **Automatic In-App Update Feed:** During CI builds, `GITHUB_REPOSITORY` (`owner/repo`) is automatically embedded into `BuildConfig.GITHUB_UPDATE_REPO`, so installed APKs check your repository's releases out of the box.

### Recommended Signing Secrets

Configure these under **GitHub → Settings → Secrets and variables → Actions** so every release uses a permanent signature (required by Android to install in-app updates seamlessly over an existing installation):

| Secret Name | Description |
| :--- | :--- |
| `KEYSTORE_BASE64` | Base64-encoded contents of your `.jks` upload keystore |
| `STORE_PASSWORD` | Keystore password |
| `KEY_ALIAS` | Key alias (e.g., `upload`) |
| `KEY_PASSWORD` | Key password |

> If those secrets are not configured yet, the workflow generates a temporary CI keystore (`pocketgit_ci`) so you can still test installable APKs immediately.

---

## In-App Updates Setup

1. Open **PocketGit → Settings → App Updates**.
2. Confirm the **GitHub Release Repo** (`owner/repo`). APKs built from GitHub Actions prefill this automatically; local builds let you enter it once in Settings.
3. For **private repositories**, optionally select a saved GitHub PAT from your Encrypted Token Vault.
4. Choose how often PocketGit checks while open (**2m**, **5m**, **10m**, **15m**). Every app open checks immediately as well.
5. When a newer `v*` release is found, tap the update banner → **Download Update** → **Install Now**. On Android 8+, you'll be guided once to allow *Install unknown apps* for PocketGit.

> **Version Bumping:** Update `versionCode` and `versionName` in `app/build.gradle.kts`, commit, and push a matching tag (e.g. `v1.1`). PocketGit compares versions semantically (`v1.1` > `1.0`).

---

## Security Notes

- **No broad storage permissions** (`READ_EXTERNAL_STORAGE` / `MANAGE_EXTERNAL_STORAGE`) — uses `OpenDocumentTree` strictly.
- **Strict HTTPS only** — clone URLs, remote API requests, and APK update downloads reject non-HTTPS schemes and embedded credentials.
- **Path confinement** — file browser, editor, and SAF sync block path traversal and `.git/` writes unconditionally.
- **Minimal permissions** — `INTERNET`, `ACCESS_NETWORK_STATE`, `POST_NOTIFICATIONS`, `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_DATA_SYNC`, and `REQUEST_INSTALL_PACKAGES` (solely for user-initiated GitHub Release APK updates).

---

## Architecture Overview

```text
app/src/main/java/com/example/
├── AppContainer.kt                    # Manual constructor DI container
├── PocketGitApp.kt                    # Application entry & notification channels
├── MainActivity.kt                    # Edge-to-edge Compose host
├── core/
│   ├── common/                        # TimeFormatter & SecurityUtils
│   ├── database/                      # Room DB, Entities, DAOs (repos, logs, bookmarks, hashes)
│   └── security/                      # Keystore AES-256-GCM CredentialVault & DataStore prefs
├── domain/
│   ├── model/                         # Typed Git, Diff, Graph, SAF, Remote, and Error models
│   └── git/                           # CommitGraphLayoutEngine, UnifiedDiffParser, SyntaxHighlighter
├── data/
│   ├── git/                           # JGitRepositoryImpl, PatAuthProvider, RepoLockManager, Monitor
│   ├── sync/                          # SafSyncEngineImpl (DocumentsContract cache + 3-way SHA-256)
│   ├── remote/                        # RemoteHostApiClient (GitHub & GitLab REST)
│   ├── update/                        # AppUpdateManager (GitHub Releases checker, downloader, installer)
│   ├── service/                       # GitJobCoordinator & GitSyncForegroundService
│   └── worker/                        # Optional WorkManager PeriodicFetchWorker
└── ui/
    ├── theme/                         # Dynamic Material You + calm Light/Dark code tokens
    ├── components/                    # WavySyncProgressBar, GlobalJobBanner, Pills, Shimmer
    ├── repos/                         # RepositoriesScreen & AddRepoSheet
    ├── browser/                       # RemoteBrowserScreen (GitHub / GitLab)
    ├── detail/                        # RepoDetailScreen (Graph/Changes/Files) & SafConflictPreviewSheet
    ├── diff/                          # DiffViewerScreen (syntax-highlighted unified diffs)
    ├── editor/                        # FileEditorScreen (syntax-highlighted editor + Undo/Redo)
    ├── update/                        # AppUpdateSheet & UpdateAvailableBanner
    ├── settings/                      # SettingsScreen (Identity, PAT Vault, Updates, Theme, Logs)
    └── PocketGitRoot.kt               # Adaptive NavigationBar/Rail shell + foreground update loop
```

---

## License

MIT License — customize freely for your personal or team workflow.
