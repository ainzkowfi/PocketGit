package com.example.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.BuildConfig
import com.example.core.common.TimeFormatter
import com.example.core.database.SyncLogEntity
import com.example.core.security.AppPreferences
import com.example.core.security.CredentialVault
import com.example.core.security.RemoteProviderType
import com.example.core.security.SavedCredential
import com.example.data.remote.RemoteHostApiClient
import com.example.data.sync.WorkspaceRoot
import com.example.data.update.AppUpdateManager
import com.example.data.update.AppUpdateState
import com.example.data.worker.PeriodicFetchWorker
import com.example.ui.browser.AddTokenDialog
import com.example.ui.repos.WorkspaceDirectoryBanner
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.PocketGitThemeTokens
import com.example.ui.theme.ThemeMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    preferences: AppPreferences,
    credentials: List<SavedCredential>,
    syncLogs: List<SyncLogEntity>,
    reposRootDir: File,
    repoCount: Int,
    workspaceRoot: WorkspaceRoot?,
    onPickWorkspaceFolder: () -> Unit,
    vault: CredentialVault,
    apiClient: RemoteHostApiClient,
    updateManager: AppUpdateManager,
    updateState: AppUpdateState,
    onOpenUpdateSheet: () -> Unit,
    onOpenSetupGuide: () -> Unit,
    onNotify: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val extra = PocketGitThemeTokens.extraColors

    var authorName by remember(preferences.authorName) { mutableStateOf(preferences.authorName) }
    var authorEmail by remember(preferences.authorEmail) { mutableStateOf(preferences.authorEmail) }
    var showAddToken by remember { mutableStateOf(false) }
    var storageBytes by remember { mutableLongStateOf(0L) }

    LaunchedEffect(reposRootDir) {
        storageBytes = withContext(Dispatchers.IO) {
            reposRootDir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
        }
    }

    Column(modifier = modifier.fillMaxSize()) {
        TopAppBar(
            title = { Text("Settings", style = MaterialTheme.typography.headlineSmall) },
            colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent),
        )

        LazyColumn(
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            // Shared Working Directory
            item {
                val repoSummary = "$repoCount ${if (repoCount == 1) "repo" else "repos"}"
                WorkspaceDirectoryBanner(
                    workspaceRoot = workspaceRoot,
                    statusSummary = repoSummary,
                    onPickWorkspaceFolder = onPickWorkspaceFolder,
                )
            }

            // Git Author Identity
            item {
                SettingsSectionCard(icon = Icons.Rounded.Person, title = "Git Author Identity") {
                    Text(
                        "Used when creating commits on this device.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    OutlinedTextField(
                        value = authorName,
                        onValueChange = { authorName = it },
                        label = { Text("Author name") },
                        placeholder = { Text("Alex Developer") },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth().testTag("settings_author_name"),
                    )
                    OutlinedTextField(
                        value = authorEmail,
                        onValueChange = { authorEmail = it },
                        label = { Text("Author email") },
                        placeholder = { Text("alex@example.com") },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth().testTag("settings_author_email"),
                    )
                    Button(
                        onClick = {
                            scope.launch {
                                vault.updateAuthor(authorName, authorEmail)
                                onNotify("Saved commit author info")
                            }
                        },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.testTag("settings_save_author"),
                    ) {
                        Text("Save identity")
                    }
                }
            }

            // Encrypted PAT Vault
            item {
                SettingsSectionCard(
                    icon = Icons.Rounded.Key,
                    title = if (credentials.isEmpty()) "Encrypted Token Vault" else "Encrypted Token Vault (${credentials.size})",
                ) {
                    Text(
                        "Personal Access Tokens are encrypted locally with Android Keystore (AES-256-GCM) and never stored inside URLs or backups.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (credentials.isEmpty()) {
                        Text(
                            "No tokens saved yet. Add one below, during setup, or on Browse Remotes.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else {
                        credentials.forEach { cred ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(MaterialTheme.colorScheme.surfaceContainer)
                                    .padding(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(cred.label, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(
                                        "${cred.providerType.displayName} · ${cred.host} · ${cred.maskedSuffix}",
                                        fontFamily = JetBrainsMonoFontFamily,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                IconButton(
                                    onClick = {
                                        scope.launch {
                                            vault.deleteCredential(cred.id)
                                            onNotify("Removed ${cred.label}")
                                        }
                                    },
                                ) {
                                    Icon(Icons.Rounded.Delete, contentDescription = "Delete token", tint = MaterialTheme.colorScheme.error)
                                }
                            }
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = { showAddToken = true },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.testTag("settings_add_token_button"),
                        ) {
                            Icon(Icons.Rounded.Add, null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Add PAT")
                        }
                        Button(
                            onClick = onOpenSetupGuide,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.testTag("settings_open_setup_button"),
                        ) {
                            Icon(Icons.Rounded.VerifiedUser, null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Setup Guide")
                        }
                    }
                }
            }

            // App Updates (GitHub Releases built-in checker + installer)
            item {
                SettingsSectionCard(icon = Icons.Rounded.SystemUpdate, title = "App Updates") {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("Installed version", style = MaterialTheme.typography.bodyMedium)
                        Text(
                            "v${BuildConfig.VERSION_NAME}",
                            fontFamily = JetBrainsMonoFontFamily,
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Auto-check while using app", style = MaterialTheme.typography.titleSmall)
                            Text(
                                "Checks on every open and periodically in foreground",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(
                            checked = preferences.autoCheckUpdates,
                            onCheckedChange = { enabled ->
                                scope.launch {
                                    vault.updateAppUpdateSettings(
                                        enabled,
                                        preferences.updateCheckIntervalMinutes,
                                        "",
                                        preferences.updateCredId,
                                    )
                                }
                            },
                        )
                    }
                    if (preferences.autoCheckUpdates) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(2, 5, 10, 15).forEach { min ->
                                FilterChip(
                                    selected = preferences.updateCheckIntervalMinutes == min,
                                    onClick = {
                                        scope.launch {
                                            vault.updateAppUpdateSettings(
                                                true,
                                                min,
                                                "",
                                                preferences.updateCredId,
                                            )
                                        }
                                    },
                                    label = { Text("${min}m") },
                                )
                            }
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("Update source", style = MaterialTheme.typography.bodyMedium)
                        Text(
                            AppUpdateManager.DEFAULT_UPDATE_REPO,
                            fontFamily = JetBrainsMonoFontFamily,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    val ghCreds = credentials.filter { it.providerType == RemoteProviderType.GITHUB }
                    if (ghCreds.isNotEmpty()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            FilterChip(
                                selected = preferences.updateCredId == null,
                                onClick = {
                                    scope.launch {
                                        vault.updateAppUpdateSettings(
                                            preferences.autoCheckUpdates,
                                            preferences.updateCheckIntervalMinutes,
                                            "",
                                            null,
                                        )
                                    }
                                },
                                label = { Text("Public") },
                            )
                            ghCreds.forEach { cred ->
                                FilterChip(
                                    selected = preferences.updateCredId == cred.id,
                                    onClick = {
                                        scope.launch {
                                            vault.updateAppUpdateSettings(
                                                preferences.autoCheckUpdates,
                                                preferences.updateCheckIntervalMinutes,
                                                "",
                                                cred.id,
                                            )
                                        }
                                    },
                                    label = { Text(cred.label) },
                                )
                            }
                        }
                    }
                    val statusLine = when (updateState) {
                        is AppUpdateState.Checking -> "Checking GitHub Releases…"
                        is AppUpdateState.NotConfigured -> "Update source: ${AppUpdateManager.DEFAULT_UPDATE_REPO}"
                        is AppUpdateState.UpToDate -> "Up to date · checked ${TimeFormatter.relative(updateState.checkedAtMs)}"
                        is AppUpdateState.UpdateAvailable -> "New release ${updateState.release.tagName} available!"
                        is AppUpdateState.Downloading -> "Downloading ${updateState.release.tagName}…"
                        is AppUpdateState.ReadyToInstall -> "APK ready to install (${updateState.release.tagName})"
                        is AppUpdateState.Error -> updateState.message
                        AppUpdateState.Idle -> "Checks automatically on app open."
                    }
                    Text(
                        text = statusLine,
                        style = MaterialTheme.typography.bodySmall,
                        color = when (updateState) {
                            is AppUpdateState.Error -> MaterialTheme.colorScheme.error
                            is AppUpdateState.UpdateAvailable, is AppUpdateState.ReadyToInstall -> MaterialTheme.colorScheme.primary
                            else -> MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = {
                                scope.launch {
                                    vault.updateAppUpdateSettings(
                                        preferences.autoCheckUpdates,
                                        preferences.updateCheckIntervalMinutes,
                                        "",
                                        preferences.updateCredId,
                                    )
                                    updateManager.checkForUpdates("", preferences.updateCredId, manual = true)
                                }
                            },
                            enabled = updateState !is AppUpdateState.Checking && updateState !is AppUpdateState.Downloading,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.testTag("settings_check_update_button"),
                        ) {
                            Text("Check now")
                        }
                        if (updateState is AppUpdateState.UpdateAvailable || updateState is AppUpdateState.Downloading || updateState is AppUpdateState.ReadyToInstall) {
                            Button(
                                onClick = onOpenUpdateSheet,
                                shape = RoundedCornerShape(12.dp),
                            ) {
                                Text(if (updateState is AppUpdateState.ReadyToInstall) "Install" else "View update")
                            }
                        }
                    }
                }
            }

            // Appearance & Dynamic Material You
            item {
                SettingsSectionCard(icon = Icons.Rounded.Palette, title = "Appearance") {
                    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                        ThemeMode.entries.forEachIndexed { idx, mode ->
                            SegmentedButton(
                                selected = preferences.themeMode == mode,
                                onClick = { scope.launch { vault.updateTheme(mode, preferences.dynamicColor) } },
                                shape = SegmentedButtonDefaults.itemShape(idx, ThemeMode.entries.size),
                            ) {
                                Text(
                                    when (mode) {
                                        ThemeMode.SYSTEM -> "System"
                                        ThemeMode.LIGHT -> "Light"
                                        ThemeMode.DARK -> "Dark"
                                    },
                                )
                            }
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Dynamic Material You colors", style = MaterialTheme.typography.titleSmall)
                            Text(
                                "Adapts chrome to your wallpaper on Android 12+",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(
                            checked = preferences.dynamicColor,
                            onCheckedChange = { enabled ->
                                scope.launch { vault.updateTheme(preferences.themeMode, enabled) }
                            },
                        )
                    }
                }
            }

            // Background Sync
            item {
                SettingsSectionCard(icon = Icons.Rounded.Sync, title = "Background Fetch") {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Periodic remote check", style = MaterialTheme.typography.titleSmall)
                            Text(
                                "Notify when repos have new commits to pull",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(
                            checked = preferences.autoFetchEnabled,
                            onCheckedChange = { enabled ->
                                scope.launch {
                                    vault.updateAutoFetch(enabled, preferences.autoFetchWifiOnly, preferences.autoFetchIntervalHours)
                                    PeriodicFetchWorker.schedule(context, enabled, preferences.autoFetchWifiOnly, preferences.autoFetchIntervalHours)
                                }
                            },
                        )
                    }
                    if (preferences.autoFetchEnabled) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text("Wi-Fi only", style = MaterialTheme.typography.bodyMedium)
                            Switch(
                                checked = preferences.autoFetchWifiOnly,
                                onCheckedChange = { wifi ->
                                    scope.launch {
                                        vault.updateAutoFetch(true, wifi, preferences.autoFetchIntervalHours)
                                        PeriodicFetchWorker.schedule(context, true, wifi, preferences.autoFetchIntervalHours)
                                    }
                                },
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(1, 3, 6, 12).forEach { hrs ->
                                FilterChip(
                                    selected = preferences.autoFetchIntervalHours == hrs,
                                    onClick = {
                                        scope.launch {
                                            vault.updateAutoFetch(true, preferences.autoFetchWifiOnly, hrs)
                                            PeriodicFetchWorker.schedule(context, true, preferences.autoFetchWifiOnly, hrs)
                                        }
                                    },
                                    label = { Text("${hrs}h") },
                                )
                            }
                        }
                    }
                }
            }

            // Storage Readout
            item {
                SettingsSectionCard(icon = Icons.Rounded.Storage, title = "Internal Storage") {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("Repositories & objects", style = MaterialTheme.typography.bodyMedium)
                        Text(
                            TimeFormatter.formatBytes(storageBytes),
                            fontFamily = JetBrainsMonoFontFamily,
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
            }

            // Recent Sync Activity
            item {
                val recentLogs = remember(syncLogs) { syncLogs.take(15) }
                SettingsSectionCard(
                    icon = Icons.Rounded.History,
                    title = if (syncLogs.isEmpty()) "Recent Sync Activity" else "Recent Sync Activity (${recentLogs.size})",
                ) {
                    if (recentLogs.isEmpty()) {
                        Text(
                            "No sync operations recorded yet.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(max = 260.dp)
                                .verticalScroll(rememberScrollState())
                                .testTag("settings_sync_history_scroll"),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            recentLogs.forEach { log ->
                                val statusColor = when (log.status) {
                                    "SUCCESS" -> extra.successAccent
                                    "FAILED" -> MaterialTheme.colorScheme.error
                                    else -> extra.conflictAccent
                                }
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = MaterialTheme.colorScheme.surfaceContainer,
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Column(
                                        modifier = Modifier.padding(10.dp),
                                        verticalArrangement = Arrangement.spacedBy(2.dp),
                                    ) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                        ) {
                                            Text(
                                                "${log.operation} · ${log.status}",
                                                fontFamily = JetBrainsMonoFontFamily,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = statusColor,
                                            )
                                            Text(
                                                TimeFormatter.relative(log.timestampEpochMs),
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                        Text(
                                            log.message,
                                            style = MaterialTheme.typography.bodySmall,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                            }
                        }
                        if (syncLogs.size > recentLogs.size) {
                            Text(
                                text = "Showing latest ${recentLogs.size} entries",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
    }

    if (showAddToken) {
        AddTokenDialog(
            initialProvider = RemoteProviderType.GITHUB,
            apiClient = apiClient,
            vault = vault,
            onDismiss = { showAddToken = false },
            onSaved = { saved ->
                showAddToken = false
                onNotify("Saved ${saved.label}")
            },
        )
    }
}

@Composable
private fun SettingsSectionCard(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    content: @Composable () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier
            .fillMaxWidth()
            .border(0.8.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f), RoundedCornerShape(20.dp)),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(icon, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                Text(title, style = MaterialTheme.typography.titleMedium)
            }
            content()
        }
    }
}
