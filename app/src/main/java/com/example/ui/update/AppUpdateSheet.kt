package com.example.ui.update

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.InstallMobile
import androidx.compose.material.icons.rounded.NewReleases
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.core.common.TimeFormatter
import com.example.data.update.AppUpdateState
import com.example.data.update.UpdateReleaseInfo
import com.example.ui.components.WavySyncProgressBar
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.PocketGitThemeTokens

@Composable
fun UpdateAvailableBanner(
    state: AppUpdateState,
    dismissedTag: String,
    onOpenSheet: () -> Unit,
    onDismiss: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val visible = when (state) {
        is AppUpdateState.UpdateAvailable -> state.release.tagName != dismissedTag
        is AppUpdateState.Downloading -> true
        is AppUpdateState.ReadyToInstall -> true
        else -> false
    }

    AnimatedVisibility(
        visible = visible,
        enter = slideInVertically { -it } + fadeIn(),
        exit = slideOutVertically { -it } + fadeOut(),
        modifier = modifier,
    ) {
        val (title, subtitle, tag, fraction) = when (state) {
            is AppUpdateState.UpdateAvailable -> Quad(
                "Update available · ${state.release.tagName}",
                "Tap to view changelog & download APK",
                state.release.tagName,
                null,
            )
            is AppUpdateState.Downloading -> {
                val readStr = TimeFormatter.formatBytes(state.bytesRead)
                val totStr = if (state.totalBytes > 0) " / ${TimeFormatter.formatBytes(state.totalBytes)}" else ""
                Quad(
                    "Downloading ${state.release.tagName}…",
                    "$readStr$totStr",
                    state.release.tagName,
                    state.fraction,
                )
            }
            is AppUpdateState.ReadyToInstall -> Quad(
                "Ready to install · ${state.release.tagName}",
                if (state.needsPermission) "Tap to allow install & finish updating" else "Tap to install PocketGit ${state.release.tagName}",
                state.release.tagName,
                1f,
            )
            else -> Quad("", "", "", null)
        }

        Surface(
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.primaryContainer,
            tonalElevation = 4.dp,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 6.dp)
                .border(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f), RoundedCornerShape(16.dp))
                .clip(RoundedCornerShape(16.dp))
                .clickable(onClick = onOpenSheet)
                .testTag("update_available_banner"),
        ) {
            Column(modifier = Modifier.padding(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 8.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(
                        imageVector = if (state is AppUpdateState.ReadyToInstall) Icons.Rounded.InstallMobile else Icons.Rounded.NewReleases,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.size(20.dp),
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = title,
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (state is AppUpdateState.UpdateAvailable) {
                        IconButton(onClick = { onDismiss(tag) }) {
                            Icon(
                                Icons.Rounded.Close,
                                contentDescription = "Dismiss update banner",
                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                }
                if (state is AppUpdateState.Downloading) {
                    Spacer(modifier = Modifier.height(6.dp))
                    WavySyncProgressBar(
                        fraction = fraction,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        trackColor = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.2f),
                        modifier = Modifier.padding(end = 8.dp),
                    )
                }
            }
        }
    }
}

private data class Quad(val a: String, val b: String, val c: String, val d: Float?)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppUpdateSheet(
    currentVersion: String,
    state: AppUpdateState,
    onDownload: (UpdateReleaseInfo) -> Unit,
    onCancelDownload: () -> Unit,
    onInstall: (AppUpdateState.ReadyToInstall) -> Unit,
    onRequestPermissionAndInstall: () -> Unit,
    onDismiss: () -> Unit,
) {
    val extra = PocketGitThemeTokens.extraColors
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val release = when (state) {
        is AppUpdateState.UpdateAvailable -> state.release
        is AppUpdateState.Downloading -> state.release
        is AppUpdateState.ReadyToInstall -> state.release
        is AppUpdateState.Error -> state.lastRelease
        else -> null
    } ?: return

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Icon(Icons.Rounded.NewReleases, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(26.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(release.releaseTitle, style = MaterialTheme.typography.headlineSmall)
                    if (release.publishedAtIso.isNotBlank()) {
                        Text(
                            "Published ${release.publishedAtIso}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            // Version jump badge
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .clip(RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerLow)
                    .padding(horizontal = 12.dp, vertical = 8.dp),
            ) {
                Text("v$currentVersion", fontFamily = JetBrainsMonoFontFamily, style = MaterialTheme.typography.labelMedium)
                Icon(Icons.AutoMirrored.Rounded.ArrowForward, null, modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary)
                Text(
                    text = release.tagName,
                    fontFamily = JetBrainsMonoFontFamily,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary,
                    style = MaterialTheme.typography.labelMedium,
                )
                Spacer(modifier = Modifier.weight(1f))
                if (release.apkSizeBytes > 0L) {
                    Text(
                        TimeFormatter.formatBytes(release.apkSizeBytes),
                        fontFamily = JetBrainsMonoFontFamily,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            // Changelog box
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = extra.codeSurface,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 64.dp, max = 220.dp)
                    .border(0.8.dp, extra.codeBorder, RoundedCornerShape(14.dp)),
            ) {
                Column(
                    modifier = Modifier
                        .verticalScroll(rememberScrollState())
                        .padding(14.dp),
                ) {
                    Text("What's new", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = release.releaseNotes,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
            }

            when (state) {
                is AppUpdateState.Downloading -> {
                    val readStr = TimeFormatter.formatBytes(state.bytesRead)
                    val totStr = if (state.totalBytes > 0) " / ${TimeFormatter.formatBytes(state.totalBytes)}" else ""
                    val pct = state.fraction?.let { "${(it * 100).toInt()}%" }.orEmpty()
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text("Downloading ${release.apkFileName}", style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("$readStr$totStr  $pct", fontFamily = JetBrainsMonoFontFamily, style = MaterialTheme.typography.bodySmall)
                    }
                    WavySyncProgressBar(fraction = state.fraction)
                    OutlinedButton(
                        onClick = onCancelDownload,
                        modifier = Modifier.fillMaxWidth().height(48.dp),
                        shape = RoundedCornerShape(14.dp),
                    ) {
                        Text("Cancel download")
                    }
                }
                is AppUpdateState.ReadyToInstall -> {
                    if (state.needsPermission) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = extra.conflictBg,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Icon(Icons.Rounded.Security, null, tint = extra.conflictAccent, modifier = Modifier.size(18.dp))
                                Text(
                                    "Allow \"Install unknown apps\" for PocketGit to complete the in-app update.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = extra.conflictAccent,
                                )
                            }
                        }
                        Button(
                            onClick = onRequestPermissionAndInstall,
                            modifier = Modifier.fillMaxWidth().height(50.dp).testTag("update_grant_install_perm"),
                            shape = RoundedCornerShape(14.dp),
                        ) {
                            Icon(Icons.Rounded.Security, null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Allow & Install")
                        }
                    } else {
                        Button(
                            onClick = { onInstall(state) },
                            modifier = Modifier.fillMaxWidth().height(50.dp).testTag("update_install_now_button"),
                            shape = RoundedCornerShape(14.dp),
                        ) {
                            Icon(Icons.Rounded.InstallMobile, null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Install ${release.tagName} Now")
                        }
                    }
                }
                is AppUpdateState.Error -> {
                    Text(state.message, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    Button(
                        onClick = { onDownload(release) },
                        modifier = Modifier.fillMaxWidth().height(50.dp),
                        shape = RoundedCornerShape(14.dp),
                    ) {
                        Icon(Icons.Rounded.Download, null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Retry Download")
                    }
                }
                else -> {
                    Button(
                        onClick = { onDownload(release) },
                        modifier = Modifier.fillMaxWidth().height(50.dp).testTag("update_download_button"),
                        shape = RoundedCornerShape(14.dp),
                    ) {
                        Icon(Icons.Rounded.Download, null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Download Update")
                    }
                }
            }

            TextButton(
                onClick = onDismiss,
                modifier = Modifier.align(Alignment.CenterHorizontally),
            ) {
                Text("Later")
            }
        }
    }
}
