package com.example.ui.repos

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.core.common.SecurityUtils
import com.example.core.security.CredentialVault
import com.example.core.security.RemoteProviderType
import com.example.core.security.SavedCredential
import com.example.data.sync.WorkspaceRoot
import com.example.ui.theme.JetBrainsMonoFontFamily
import kotlinx.coroutines.launch

data class ClonePrefill(
    val url: String = "",
    val name: String = "",
    val branch: String = "",
    val credentialId: String? = null,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddRepoSheet(
    prefill: ClonePrefill,
    credentials: List<SavedCredential>,
    vault: CredentialVault,
    workspaceRoot: WorkspaceRoot?,
    onDismiss: () -> Unit,
    onStartClone: (
        url: String,
        displayName: String,
        branch: String?,
        authKeyId: String?,
        shallow: Boolean,
    ) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    var url by remember(prefill) { mutableStateOf(prefill.url) }
    var displayName by remember(prefill) { mutableStateOf(prefill.name) }
    var branch by remember(prefill) { mutableStateOf(prefill.branch) }
    var selectedCredId by remember(prefill) { mutableStateOf<String?>(prefill.credentialId) }
    var useNewToken by remember { mutableStateOf(false) }
    var newTokenValue by remember { mutableStateOf("") }
    var showToken by remember { mutableStateOf(false) }
    var shallowClone by remember { mutableStateOf(false) }
    var urlError by remember { mutableStateOf<String?>(null) }

    val previewRepoName = displayName.trim().ifBlank {
        if (url.contains("/")) SecurityUtils.extractRepoName(url) else "<repo>"
    }
    val previewBranch = branch.trim().ifBlank { "<branch>" }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("Clone HTTPS Repository", style = MaterialTheme.typography.headlineSmall)
            Text(
                "Git data stays safely inside app storage. Cloned and pulled files automatically export into your Working Directory.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            OutlinedTextField(
                value = url,
                onValueChange = {
                    url = it
                    urlError = null
                    if (displayName.isBlank() && it.contains("/")) {
                        displayName = SecurityUtils.extractRepoName(it)
                    }
                },
                label = { Text("Remote HTTPS URL") },
                placeholder = { Text("https://github.com/owner/repo.git") },
                singleLine = true,
                isError = urlError != null,
                supportingText = urlError?.let { err -> { Text(err) } },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("clone_url_input"),
                shape = RoundedCornerShape(14.dp),
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedTextField(
                    value = displayName,
                    onValueChange = { displayName = it },
                    label = { Text("Display name") },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(14.dp),
                )
                OutlinedTextField(
                    value = branch,
                    onValueChange = { branch = it },
                    label = { Text("Branch (optional)") },
                    placeholder = { Text("default") },
                    singleLine = true,
                    modifier = Modifier.weight(0.9f),
                    shape = RoundedCornerShape(14.dp),
                )
            }

            // Authentication section
            Text("Authentication", style = MaterialTheme.typography.titleSmall)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilterChip(
                    selected = !useNewToken && selectedCredId == null,
                    onClick = {
                        useNewToken = false
                        selectedCredId = null
                    },
                    label = { Text("Public") },
                )
                FilterChip(
                    selected = useNewToken,
                    onClick = {
                        useNewToken = true
                        selectedCredId = null
                    },
                    label = { Text("New PAT") },
                    leadingIcon = { Icon(Icons.Rounded.Key, null, modifier = Modifier.size(16.dp)) },
                )
            }
            if (credentials.isNotEmpty() && !useNewToken) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    credentials.forEach { cred ->
                        val active = selectedCredId == cred.id
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(
                                    if (active) MaterialTheme.colorScheme.primaryContainer
                                    else MaterialTheme.colorScheme.surfaceContainerLow,
                                )
                                .clickable { selectedCredId = cred.id }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(cred.label, style = MaterialTheme.typography.labelLarge)
                                Text(
                                    "${cred.host} · ${cred.maskedSuffix}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            if (active) {
                                Text("Selected", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                            }
                        }
                    }
                }
            }
            if (useNewToken) {
                OutlinedTextField(
                    value = newTokenValue,
                    onValueChange = { newTokenValue = it },
                    label = { Text("Personal Access Token") },
                    singleLine = true,
                    visualTransformation = if (showToken) VisualTransformation.None else PasswordVisualTransformation(),
                    trailingIcon = {
                        IconButton(onClick = { showToken = !showToken }) {
                            Icon(
                                if (showToken) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                contentDescription = "Toggle token visibility",
                            )
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                )
            }

            // Read-only Working Directory destination (no per-repo custom folder picker)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerLow)
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Folder,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp),
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (workspaceRoot != null) "Auto-export destination" else "Working Directory not set",
                        style = MaterialTheme.typography.titleSmall,
                    )
                    Text(
                        text = if (workspaceRoot != null) {
                            "${workspaceRoot.effectiveDisplayPath} / $previewRepoName / $previewBranch"
                        } else {
                            "Set it once on the home screen and all repos auto-export there."
                        },
                        fontFamily = if (workspaceRoot != null) JetBrainsMonoFontFamily else null,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            // Shallow clone option
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerLow)
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Shallow clone", style = MaterialTheme.typography.titleSmall)
                    Text(
                        "Latest commit only — faster on mobile data",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = shallowClone,
                    onCheckedChange = { shallowClone = it },
                )
            }

            Spacer(modifier = Modifier.height(4.dp))
            Button(
                onClick = {
                    val validUrl = SecurityUtils.validateHttpsRepoUrl(url)
                    if (validUrl == null) {
                        urlError = "Enter a valid https:// URL without embedded credentials."
                        return@Button
                    }
                    scope.launch {
                        val finalCredId = if (useNewToken && newTokenValue.trim().isNotBlank()) {
                            val host = SecurityUtils.extractHost(validUrl) ?: "custom"
                            val provider = when {
                                host.contains("github") -> RemoteProviderType.GITHUB
                                host.contains("gitlab") -> RemoteProviderType.GITLAB
                                else -> RemoteProviderType.GENERIC
                            }
                            vault.saveCredential(
                                label = "${provider.displayName} ($host)",
                                host = host,
                                providerType = provider,
                                rawToken = newTokenValue.trim(),
                            ).id
                        } else {
                            selectedCredId
                        }
                        onStartClone(
                            validUrl,
                            displayName.ifBlank { SecurityUtils.extractRepoName(validUrl) },
                            branch.trim().takeIf { it.isNotEmpty() },
                            finalCredId,
                            shallowClone,
                        )
                        onDismiss()
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .testTag("start_clone_button"),
                shape = RoundedCornerShape(16.dp),
            ) {
                Text("Start Clone")
            }
        }
    }
}
