package com.example.ui.onboarding

import android.Manifest
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.AccountTree
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.InstallMobile
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.core.security.CredentialVault
import com.example.core.security.RemoteProviderType
import com.example.core.security.SavedCredential
import com.example.data.remote.RemoteHostApiClient
import com.example.data.sync.BranchMirrorStore
import com.example.data.sync.SafSyncEngineImpl
import com.example.data.update.AppUpdateManager
import com.example.domain.model.GitResult
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.PocketGitThemeTokens
import kotlinx.coroutines.launch

@Composable
fun OnboardingScreen(
    savedCredentials: List<SavedCredential>,
    vault: CredentialVault,
    apiClient: RemoteHostApiClient,
    updateManager: AppUpdateManager,
    branchMirrorStore: BranchMirrorStore,
    safSyncEngine: SafSyncEngineImpl,
    onFinish: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()

    var step by remember { mutableIntStateOf(0) } // 0=Welcome, 1=Permissions, 2=Working Directory, 3=Connect PAT

    fun checkNotificationGranted(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
                PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    var notifGranted by remember { mutableStateOf(checkNotificationGranted()) }
    var installAllowed by remember { mutableStateOf(updateManager.canInstallPackages()) }

    val notifLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        notifGranted = granted || checkNotificationGranted()
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                notifGranted = checkNotificationGranted()
                installAllowed = updateManager.canInstallPackages()
                updateManager.refreshInstallPermissionState()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .windowInsetsPadding(WindowInsets.safeDrawing),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 560.dp)
                .padding(horizontal = 20.dp, vertical = 12.dp),
        ) {
            // Top bar with step indicators and Skip
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    repeat(4) { idx ->
                        val active = idx == step
                        val done = idx < step
                        Box(
                            modifier = Modifier
                                .height(6.dp)
                                .width(if (active) 24.dp else 8.dp)
                                .clip(CircleShape)
                                .background(
                                    when {
                                        active -> MaterialTheme.colorScheme.primary
                                        done -> MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
                                        else -> MaterialTheme.colorScheme.surfaceContainerHighest
                                    },
                                ),
                        )
                    }
                }
                TextButton(
                    onClick = onFinish,
                    modifier = Modifier.testTag("onboarding_skip_button"),
                ) {
                    Text("Skip")
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            // Animated step body
            AnimatedContent(
                targetState = step,
                transitionSpec = {
                    val forward = targetState > initialState
                    (slideInHorizontally(tween(240)) { if (forward) it / 3 else -it / 3 } + fadeIn(tween(220))) togetherWith
                        (slideOutHorizontally(tween(200)) { if (forward) -it / 3 else it / 3 } + fadeOut(tween(180)))
                },
                modifier = Modifier.weight(1f),
                label = "onboarding_step",
            ) { currentStep ->
                when (currentStep) {
                    0 -> WelcomeStep()
                    1 -> PermissionsStep(
                        notifGranted = notifGranted,
                        installAllowed = installAllowed,
                        onRequestNotifications = {
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                            }
                        },
                        onRequestInstallPermission = {
                            context.startActivity(updateManager.openInstallUnknownAppsSettings())
                        },
                    )
                    2 -> WorkingDirectoryStep(
                        branchMirrorStore = branchMirrorStore,
                        safSyncEngine = safSyncEngine,
                    )
                    3 -> ConnectPatStep(
                        savedCredentials = savedCredentials,
                        vault = vault,
                        apiClient = apiClient,
                        onSavedToken = { },
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            // Bottom navigation row
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (step > 0) {
                    OutlinedButton(
                        onClick = { step -= 1 },
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier
                            .height(52.dp)
                            .testTag("onboarding_back_button"),
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Back")
                    }
                }
                Button(
                    onClick = {
                        if (step < 3) step += 1 else onFinish()
                    },
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(52.dp)
                        .testTag(if (step < 3) "onboarding_next_button" else "onboarding_finish_button"),
                ) {
                    Text(
                        text = when (step) {
                            0 -> "Get Started"
                            1 -> "Continue"
                            2 -> "Continue"
                            else -> if (savedCredentials.isNotEmpty()) "Finish Setup" else "Continue without PAT"
                        },
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Icon(
                        if (step < 3) Icons.AutoMirrored.Rounded.ArrowForward else Icons.Rounded.CheckCircle,
                        null,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun WelcomeStep() {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .border(0.8.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f), RoundedCornerShape(24.dp)),
        ) {
            Image(
                painter = painterResource(id = R.drawable.img_empty_repos_hero),
                contentDescription = "PocketGit workspace illustration",
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }

        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                "Welcome to PocketGit",
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                "Clone repositories, review syntax-highlighted diffs, edit files, and mirror working trees safely from your phone.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        FeatureHighlightCard(
            icon = Icons.Rounded.AccountTree,
            title = "Real on-device Git engine",
            description = "Pull deltas instead of re-downloading ZIPs, visualize branch graphs, stage, commit, and push over HTTPS.",
        )
        FeatureHighlightCard(
            icon = Icons.Rounded.FolderOpen,
            title = "Two-way folder mirroring",
            description = "Keeps .git/ safely private while mirroring working files to any folder with 3-way conflict preview.",
        )
        FeatureHighlightCard(
            icon = Icons.Rounded.Security,
            title = "Hardware-encrypted Token Vault",
            description = "Personal Access Tokens are locked with Android Keystore AES-256-GCM and excluded from backups.",
        )
    }
}

@Composable
private fun FeatureHighlightCard(
    icon: ImageVector,
    title: String,
    description: String,
) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier
            .fillMaxWidth()
            .border(0.8.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f), RoundedCornerShape(18.dp)),
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.Top,
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.primaryContainer),
                contentAlignment = Alignment.Center,
            ) {
                Icon(icon, null, tint = MaterialTheme.colorScheme.onPrimaryContainer, modifier = Modifier.size(20.dp))
            }
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, style = MaterialTheme.typography.titleSmall)
                Text(description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun PermissionsStep(
    notifGranted: Boolean,
    installAllowed: Boolean,
    onRequestNotifications: () -> Unit,
    onRequestInstallPermission: () -> Unit,
) {
    val extra = PocketGitThemeTokens.extraColors
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                "Grant app permissions",
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                "PocketGit only requests the minimal permissions needed for sync progress, background checks, and built-in updates.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        PermissionRowCard(
            icon = Icons.Rounded.Notifications,
            title = "Notifications",
            description = "Shows live clone/pull/push progress bars and alerts when background fetches find new commits.",
            granted = notifGranted,
            actionLabel = "Allow",
            grantedLabel = "Allowed",
            accentColor = extra.successAccent,
            onAction = onRequestNotifications,
            testTag = "onboarding_allow_notifications",
        )

        PermissionRowCard(
            icon = Icons.Rounded.InstallMobile,
            title = "Install app updates",
            description = "Lets PocketGit launch the Android installer after downloading newer GitHub Releases from ainzkowfi/PocketGit.",
            granted = installAllowed,
            actionLabel = "Open Settings",
            grantedLabel = "Allowed",
            accentColor = extra.successAccent,
            onAction = onRequestInstallPermission,
            testTag = "onboarding_allow_install",
        )

        PermissionRowCard(
            icon = Icons.Rounded.FolderOpen,
            title = "Folder access (on demand)",
            description = "No broad storage permission required. You pick individual folders securely whenever you clone or mirror a repo.",
            granted = true,
            actionLabel = "",
            grantedLabel = "Zero-permission",
            accentColor = extra.successAccent,
            onAction = {},
            testTag = "onboarding_folder_info",
        )
    }
}

@Composable
private fun PermissionRowCard(
    icon: ImageVector,
    title: String,
    description: String,
    granted: Boolean,
    actionLabel: String,
    grantedLabel: String,
    accentColor: androidx.compose.ui.graphics.Color,
    onAction: () -> Unit,
    testTag: String,
) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier
            .fillMaxWidth()
            .border(
                width = 1.dp,
                color = if (granted) accentColor.copy(alpha = 0.45f) else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                shape = RoundedCornerShape(20.dp),
            ),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(42.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(
                            if (granted) accentColor.copy(alpha = 0.14f)
                            else MaterialTheme.colorScheme.primaryContainer,
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = if (granted) Icons.Rounded.CheckCircle else icon,
                        contentDescription = null,
                        tint = if (granted) accentColor else MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.size(22.dp),
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(title, style = MaterialTheme.typography.titleMedium)
                    Text(
                        text = if (granted) grantedLabel else "Recommended",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (granted) accentColor else MaterialTheme.colorScheme.primary,
                    )
                }
            }
            Text(
                text = description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (!granted && actionLabel.isNotBlank()) {
                FilledTonalButton(
                    onClick = onAction,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .height(48.dp)
                        .testTag(testTag),
                ) {
                    Text(actionLabel)
                }
            }
        }
    }
}

@Composable
private fun WorkingDirectoryStep(
    branchMirrorStore: BranchMirrorStore,
    safSyncEngine: SafSyncEngineImpl,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val extra = PocketGitThemeTokens.extraColors
    val workspaceRoot by branchMirrorStore.workspaceRoot.collectAsStateWithLifecycle()

    var folderName by remember(workspaceRoot?.rootFolderName) {
        mutableStateOf(workspaceRoot?.rootFolderName?.ifBlank { "PocketGit" } ?: "PocketGit")
    }
    var createSubfolder by remember { mutableStateOf(true) }
    var working by remember { mutableStateOf(false) }
    var statusMsg by remember { mutableStateOf<String?>(null) }
    var statusIsError by remember { mutableStateOf(false) }

    val previewRootName = remember(folderName, createSubfolder, workspaceRoot?.displayName) {
        if (createSubfolder) {
            safSyncEngine.sanitizeFolderName(folderName) ?: "PocketGit"
        } else {
            workspaceRoot?.displayName ?: "SelectedFolder"
        }
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        try {
            context.contentResolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
            )
        } catch (_: Exception) {
        }
        scope.launch {
            working = true
            statusMsg = null
            val pickedName = safSyncEngine.resolveTreeDisplayName(uri)
            if (createSubfolder) {
                val cleanName = safSyncEngine.sanitizeFolderName(folderName)
                if (cleanName == null) {
                    statusMsg = "Enter a valid folder name (avoid slashes, dots, or .git)."
                    statusIsError = true
                    working = false
                    return@launch
                }
                if (safSyncEngine.matchesFolderName(uri, cleanName)) {
                    branchMirrorStore.setWorkspaceRoot(
                        treeUri = uri.toString(),
                        displayName = pickedName,
                        rootFolderName = "",
                    )
                    statusMsg = "Using selected folder: $pickedName"
                    statusIsError = false
                } else {
                    when (val res = safSyncEngine.ensureNestedDirDocId(uri, listOf(cleanName))) {
                        is GitResult.Success -> {
                            branchMirrorStore.setWorkspaceRoot(
                                treeUri = uri.toString(),
                                displayName = pickedName,
                                rootFolderName = cleanName,
                            )
                            statusMsg = "Ready: ${res.data.second}"
                            statusIsError = false
                        }
                        is GitResult.Failure -> {
                            statusMsg = res.error.message
                            statusIsError = true
                        }
                    }
                }
            } else {
                branchMirrorStore.setWorkspaceRoot(
                    treeUri = uri.toString(),
                    displayName = pickedName,
                    rootFolderName = "",
                )
                statusMsg = "Ready: $pickedName"
                statusIsError = false
            }
            working = false
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                "Create your working directory",
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                "Choose one location on your phone. PocketGit will keep every repository and branch neatly separated inside its own folder.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        Surface(
            shape = RoundedCornerShape(18.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            modifier = Modifier
                .fillMaxWidth()
                .border(0.8.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f), RoundedCornerShape(18.dp)),
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    "Folder layout",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = "$previewRootName /\n  ├── myProject / main / (full files)\n  └── myProject / dev  / (full files)",
                    fontFamily = JetBrainsMonoFontFamily,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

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
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Checkbox(
                        checked = createSubfolder,
                        onCheckedChange = {
                            createSubfolder = it
                            statusMsg = null
                        },
                        modifier = Modifier.testTag("onboarding_create_subfolder_checkbox"),
                    )
                    Text(
                        text = "Create this folder automatically inside the location I pick",
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.weight(1f),
                    )
                }

                if (createSubfolder) {
                    OutlinedTextField(
                        value = folderName,
                        onValueChange = {
                            folderName = it
                            statusMsg = null
                        },
                        label = { Text("Working directory name") },
                        placeholder = { Text("PocketGit") },
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("onboarding_workspace_name_input"),
                    )
                }

                if (statusMsg != null) {
                    Text(
                        text = statusMsg!!,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (statusIsError) MaterialTheme.colorScheme.error else extra.successAccent,
                    )
                }

                Button(
                    onClick = {
                        if (createSubfolder && safSyncEngine.sanitizeFolderName(folderName) == null) {
                            statusMsg = "Enter a valid folder name (avoid slashes, dots, or .git)."
                            statusIsError = true
                            return@Button
                        }
                        picker.launch(null)
                    },
                    enabled = !working,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("onboarding_pick_workspace_button"),
                ) {
                    if (working) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                    } else {
                        Icon(
                            imageVector = if (createSubfolder) Icons.Rounded.CreateNewFolder else Icons.Rounded.FolderOpen,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            when {
                                workspaceRoot != null -> "Change working directory"
                                createSubfolder -> "Pick location & create folder"
                                else -> "Pick working directory"
                            },
                        )
                    }
                }
            }
        }

        workspaceRoot?.let { root ->
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, extra.successAccent.copy(alpha = 0.45f), RoundedCornerShape(18.dp)),
            ) {
                Row(
                    modifier = Modifier.padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.CheckCircle,
                        contentDescription = null,
                        tint = extra.successAccent,
                        modifier = Modifier.size(22.dp),
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Working directory configured",
                            style = MaterialTheme.typography.titleSmall,
                        )
                        Text(
                            text = root.effectiveDisplayPath,
                            fontFamily = JetBrainsMonoFontFamily,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ConnectPatStep(
    savedCredentials: List<SavedCredential>,
    vault: CredentialVault,
    apiClient: RemoteHostApiClient,
    onSavedToken: (SavedCredential) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val extra = PocketGitThemeTokens.extraColors

    var provider by remember { mutableStateOf(RemoteProviderType.GITHUB) }
    var label by remember { mutableStateOf("") }
    var host by remember { mutableStateOf(RemoteProviderType.GITHUB.defaultHost) }
    var token by remember { mutableStateOf("") }
    var showToken by remember { mutableStateOf(false) }
    var verifying by remember { mutableStateOf(false) }
    var statusMsg by remember { mutableStateOf<String?>(null) }
    var statusIsError by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                "Connect your Git account",
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                "Paste a Personal Access Token (PAT) to browse repositories and clone private repos. It is encrypted locally and visible in Settings → Encrypted Token Vault.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
            RemoteProviderType.entries.forEachIndexed { idx, p ->
                SegmentedButton(
                    selected = provider == p,
                    onClick = {
                        provider = p
                        host = p.defaultHost
                        statusMsg = null
                    },
                    shape = SegmentedButtonDefaults.itemShape(idx, RemoteProviderType.entries.size),
                ) {
                    Text(if (p == RemoteProviderType.GENERIC) "Generic" else p.displayName, maxLines = 1)
                }
            }
        }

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
                OutlinedTextField(
                    value = token,
                    onValueChange = {
                        token = it
                        statusMsg = null
                    },
                    label = { Text("Personal Access Token") },
                    placeholder = {
                        Text(
                            when (provider) {
                                RemoteProviderType.GITHUB -> "ghp_… or github_pat_…"
                                RemoteProviderType.GITLAB -> "glpat-…"
                                RemoteProviderType.GENERIC -> "HTTPS token"
                            },
                        )
                    },
                    visualTransformation = if (showToken) VisualTransformation.None else PasswordVisualTransformation(),
                    singleLine = true,
                    trailingIcon = {
                        Row {
                            IconButton(
                                onClick = {
                                    val cm = context.getSystemService(ClipboardManager::class.java)
                                    val clipText = cm?.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString().orEmpty().trim()
                                    if (clipText.isNotEmpty()) {
                                        token = clipText
                                        statusMsg = null
                                    } else {
                                        statusMsg = "Clipboard is empty."
                                        statusIsError = true
                                    }
                                },
                                modifier = Modifier.testTag("onboarding_paste_pat"),
                            ) {
                                Icon(Icons.Rounded.ContentPaste, contentDescription = "Paste token from clipboard")
                            }
                            IconButton(onClick = { showToken = !showToken }) {
                                Icon(
                                    imageVector = if (showToken) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                    contentDescription = if (showToken) "Hide token" else "Show token",
                                )
                            }
                        }
                    },
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("onboarding_pat_input"),
                )

                OutlinedTextField(
                    value = label,
                    onValueChange = { label = it },
                    label = { Text("Label (optional)") },
                    placeholder = { Text("My ${provider.displayName}") },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth(),
                )

                if (provider == RemoteProviderType.GENERIC) {
                    OutlinedTextField(
                        value = host,
                        onValueChange = { host = it },
                        label = { Text("Git host") },
                        placeholder = { Text("git.example.com") },
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }

                if (statusMsg != null) {
                    Text(
                        text = statusMsg!!,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (statusIsError) MaterialTheme.colorScheme.error else extra.successAccent,
                    )
                }

                Button(
                    onClick = {
                        val cleanToken = token.trim()
                        if (cleanToken.isBlank()) {
                            statusMsg = "Paste a token first."
                            statusIsError = true
                            return@Button
                        }
                        scope.launch {
                            verifying = true
                            statusMsg = null
                            try {
                                val verify = apiClient.verifyToken(provider, host, cleanToken)
                                if (verify is GitResult.Success || provider == RemoteProviderType.GENERIC) {
                                    val hint = (verify as? GitResult.Success)?.data.orEmpty()
                                    val saved = vault.saveCredential(
                                        label = label.trim().ifBlank {
                                            if (hint.isNotBlank() && provider != RemoteProviderType.GENERIC) {
                                                "${provider.displayName} (@$hint)"
                                            } else {
                                                provider.displayName
                                            }
                                        },
                                        host = host.trim().ifEmpty { provider.defaultHost },
                                        providerType = provider,
                                        rawToken = cleanToken,
                                        usernameHint = if (provider == RemoteProviderType.GITLAB) "oauth2" else "x-access-token",
                                    )
                                    token = ""
                                    label = ""
                                    statusMsg = "Saved ${saved.label} to Encrypted Token Vault!"
                                    statusIsError = false
                                    onSavedToken(saved)
                                } else if (verify is GitResult.Failure) {
                                    statusMsg = verify.error.message
                                    statusIsError = true
                                }
                            } catch (t: Throwable) {
                                statusMsg = "Failed to save token securely: ${t.message ?: "Unknown error"}"
                                statusIsError = true
                            } finally {
                                verifying = false
                            }
                        }
                    },
                    enabled = !verifying,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("onboarding_save_pat_button"),
                ) {
                    if (verifying) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                    } else {
                        Icon(Icons.Rounded.Key, null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Verify & Save PAT")
                    }
                }
            }
        }

        if (savedCredentials.isNotEmpty()) {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier
                    .fillMaxWidth()
                    .border(0.8.dp, extra.successAccent.copy(alpha = 0.45f), RoundedCornerShape(18.dp)),
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(Icons.Rounded.CheckCircle, null, tint = extra.successAccent, modifier = Modifier.size(18.dp))
                        Text(
                            "Saved in Encrypted Token Vault (${savedCredentials.size})",
                            style = MaterialTheme.typography.titleSmall,
                        )
                    }
                    savedCredentials.forEach { cred ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(MaterialTheme.colorScheme.surfaceContainer)
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(cred.label, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(
                                    "${cred.host} · ${cred.maskedSuffix}",
                                    fontFamily = JetBrainsMonoFontFamily,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
