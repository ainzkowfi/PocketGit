package com.example.ui.detail

import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.database.RepositoryEntity
import com.example.domain.git.PatchFileChangeType
import com.example.domain.git.PatchFileSummary
import com.example.domain.git.PatchParser
import com.example.ui.components.CircularWavyBadge
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.PocketGitThemeTokens
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets

private const val MAX_PATCH_FILE_BYTES = 5 * 1024 * 1024 // 5 MB

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ApplyPatchSheet(
    repo: RepositoryEntity,
    defaultAuthorName: String,
    defaultAuthorEmail: String,
    uncommittedChangesCount: Int,
    isBusy: Boolean,
    onDismiss: () -> Unit,
    onSubmit: (
        patchText: String,
        sourceName: String?,
        commitMessage: String,
        authorName: String,
        authorEmail: String,
        commitAndPush: Boolean,
    ) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val extra = PocketGitThemeTokens.extraColors
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    var patchText by remember(repo.repoId) { mutableStateOf("") }
    var pickedFileName by remember(repo.repoId) { mutableStateOf<String?>(null) }
    var fileLoadError by remember(repo.repoId) { mutableStateOf<String?>(null) }
    var loadingFile by remember(repo.repoId) { mutableStateOf(false) }

    var commitMessage by remember(repo.repoId) { mutableStateOf("") }
    var commitMessageEdited by remember(repo.repoId) { mutableStateOf(false) }

    val initialAuthorName = repo.gitAuthorName?.takeIf { it.isNotBlank() } ?: defaultAuthorName
    val initialAuthorEmail = repo.gitAuthorEmail?.takeIf { it.isNotBlank() } ?: defaultAuthorEmail
    var authorName by remember(repo.repoId, initialAuthorName) { mutableStateOf(initialAuthorName) }
    var authorEmail by remember(repo.repoId, initialAuthorEmail) { mutableStateOf(initialAuthorEmail) }
    val needsAuthorInputs = initialAuthorName.isBlank() || initialAuthorEmail.isBlank()

    val parsed = remember(patchText, pickedFileName) {
        if (patchText.isBlank()) null else PatchParser.parse(patchText, pickedFileName)
    }

    LaunchedEffect(parsed?.suggestedCommitMessage, parsed?.isValid) {
        if (parsed != null && parsed.isValid && !commitMessageEdited) {
            commitMessage = parsed.suggestedCommitMessage
        }
    }

    val documentPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            loadingFile = true
            fileLoadError = null
            val loadResult = readPatchDocumentSafely(context, uri)
            loadingFile = false
            loadResult
                .onSuccess { (name, text) ->
                    pickedFileName = name
                    patchText = text
                    commitMessageEdited = false
                }
                .onFailure { err ->
                    fileLoadError = err.message ?: "Unable to read the selected patch file."
                }
        }
    }

    val canApply = !isBusy && !loadingFile && parsed?.isValid == true
    val canCommitAndPush = canApply &&
        commitMessage.isNotBlank() &&
        authorName.isNotBlank() &&
        authorEmail.isNotBlank()

    ModalBottomSheet(
        onDismissRequest = { if (!isBusy) onDismiss() },
        sheetState = sheetState,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Apply patch",
                        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold),
                    )
                    Text(
                        text = "${repo.displayName} · ${repo.currentBranch}",
                        fontFamily = JetBrainsMonoFontFamily,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                IconButton(
                    onClick = onDismiss,
                    enabled = !isBusy,
                    modifier = Modifier.testTag("patch_sheet_close_button"),
                ) {
                    Icon(Icons.Rounded.Close, contentDescription = "Close apply patch sheet")
                }
            }

            // Input actions: Pick file + Paste
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(
                    onClick = { documentPicker.launch(arrayOf("*/*")) },
                    enabled = !isBusy && !loadingFile,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("patch_pick_file_button"),
                ) {
                    if (loadingFile) {
                        CircularWavyBadge(size = 16.dp)
                    } else {
                        Icon(Icons.Rounded.UploadFile, contentDescription = null, modifier = Modifier.size(18.dp))
                    }
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = if (loadingFile) "Reading…" else "Choose .patch file",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                OutlinedButton(
                    onClick = {
                        val cm = context.getSystemService(ClipboardManager::class.java)
                        val pasted = cm?.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString()
                        if (pasted.isNullOrBlank()) {
                            fileLoadError = "Clipboard is empty."
                        } else {
                            fileLoadError = null
                            pickedFileName = null
                            patchText = pasted
                            commitMessageEdited = false
                        }
                    },
                    enabled = !isBusy && !loadingFile,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .height(48.dp)
                        .testTag("patch_paste_clipboard_button"),
                ) {
                    Icon(Icons.Rounded.ContentPaste, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Paste")
                }
            }

            // Selected file chip
            if (pickedFileName != null) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.7f),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 12.dp, end = 4.dp, top = 2.dp, bottom = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Description,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.size(18.dp),
                        )
                        Text(
                            text = pickedFileName.orEmpty(),
                            fontFamily = JetBrainsMonoFontFamily,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        IconButton(
                            onClick = {
                                pickedFileName = null
                                patchText = ""
                                commitMessage = ""
                                commitMessageEdited = false
                                fileLoadError = null
                            },
                            enabled = !isBusy,
                            modifier = Modifier.testTag("patch_clear_file_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = "Clear selected patch file",
                                tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                }
            }

            if (!fileLoadError.isNullOrBlank()) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.errorContainer,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            Icons.Rounded.ErrorOutline,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.size(18.dp),
                        )
                        Text(
                            text = fileLoadError.orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                        )
                    }
                }
            }

            // Patch text input / editor
            OutlinedTextField(
                value = patchText,
                onValueChange = {
                    patchText = it
                    fileLoadError = null
                },
                label = { Text("Patch / unified diff content") },
                placeholder = {
                    Text(
                        "diff --git a/file.kt b/file.kt\n--- a/file.kt\n+++ b/file.kt\n@@ ...",
                        fontFamily = JetBrainsMonoFontFamily,
                        fontSize = 11.sp,
                    )
                },
                textStyle = MaterialTheme.typography.bodySmall.copy(
                    fontFamily = JetBrainsMonoFontFamily,
                    fontSize = 11.sp,
                ),
                minLines = 4,
                maxLines = 7,
                enabled = !isBusy,
                shape = RoundedCornerShape(14.dp),
                trailingIcon = if (patchText.isNotEmpty() && !isBusy) {
                    {
                        IconButton(onClick = {
                            patchText = ""
                            pickedFileName = null
                            commitMessage = ""
                            commitMessageEdited = false
                        }) {
                            Icon(Icons.Rounded.Close, contentDescription = "Clear patch text")
                        }
                    }
                } else null,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("patch_text_input"),
            )

            // Live parse status & preview
            if (parsed != null) {
                if (!parsed.isValid) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.errorContainer,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.Top,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(
                                Icons.Rounded.ErrorOutline,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier.size(18.dp),
                            )
                            Text(
                                text = parsed.errorMessage ?: "Invalid patch content.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                            )
                        }
                    }
                } else {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Icon(
                                        Icons.Rounded.CheckCircle,
                                        contentDescription = null,
                                        tint = extra.successAccent,
                                        modifier = Modifier.size(16.dp),
                                    )
                                    Text(
                                        text = buildString {
                                            append("${parsed.files.size} file(s)")
                                            if (parsed.commitCount > 1) append(" · ${parsed.commitCount} patches")
                                        },
                                        style = MaterialTheme.typography.labelLarge,
                                    )
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text(
                                        text = "+${parsed.totalAdded}",
                                        fontFamily = JetBrainsMonoFontFamily,
                                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                        color = extra.successAccent,
                                    )
                                    Text(
                                        text = "-${parsed.totalRemoved}",
                                        fontFamily = JetBrainsMonoFontFamily,
                                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                        color = MaterialTheme.colorScheme.error,
                                    )
                                }
                            }

                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(max = 150.dp)
                                    .verticalScroll(rememberScrollState()),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                parsed.files.forEach { file ->
                                    PatchFilePreviewRow(file = file)
                                }
                            }
                        }
                    }
                }
            }

            if (uncommittedChangesCount > 0) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            Icons.Rounded.Warning,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(16.dp),
                        )
                        Text(
                            text = "This repo has $uncommittedChangesCount uncommitted change(s). Only files touched by the patch will be committed and pushed.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            // Commit message
            OutlinedTextField(
                value = commitMessage,
                onValueChange = {
                    commitMessage = it
                    commitMessageEdited = true
                },
                label = { Text("Commit message") },
                placeholder = { Text("Describe the patched changes") },
                singleLine = true,
                enabled = !isBusy,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("patch_commit_message_input"),
            )

            // Author fields only shown when missing from Settings/repo config
            if (needsAuthorInputs) {
                Text(
                    text = "Set Git author to commit:",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedTextField(
                        value = authorName,
                        onValueChange = { authorName = it },
                        label = { Text("Name") },
                        singleLine = true,
                        enabled = !isBusy,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("patch_author_name_input"),
                    )
                    OutlinedTextField(
                        value = authorEmail,
                        onValueChange = { authorEmail = it },
                        label = { Text("Email") },
                        singleLine = true,
                        enabled = !isBusy,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("patch_author_email_input"),
                    )
                }
            }

            // Primary actions
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(
                    onClick = {
                        onSubmit(
                            patchText,
                            pickedFileName,
                            commitMessage.trim(),
                            authorName.trim(),
                            authorEmail.trim(),
                            false,
                        )
                    },
                    enabled = canApply,
                    shape = RoundedCornerShape(14.dp),
                    contentPadding = PaddingValues(horizontal = 14.dp),
                    modifier = Modifier
                        .height(48.dp)
                        .testTag("patch_apply_only_button"),
                ) {
                    Text("Apply only", maxLines = 1)
                }

                Button(
                    onClick = {
                        onSubmit(
                            patchText,
                            pickedFileName,
                            commitMessage.trim(),
                            authorName.trim(),
                            authorEmail.trim(),
                            true,
                        )
                    },
                    enabled = canCommitAndPush,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("patch_apply_push_button"),
                ) {
                    if (isBusy) {
                        CircularWavyBadge(size = 16.dp, color = MaterialTheme.colorScheme.onPrimary)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Applying…")
                    } else {
                        Icon(Icons.Rounded.ArrowUpward, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Apply & Push", maxLines = 1)
                    }
                }
            }

            if (!canCommitAndPush && canApply && commitMessage.isBlank()) {
                TextButton(
                    onClick = { commitMessage = parsed?.suggestedCommitMessage.orEmpty().ifBlank { "Apply patch" } },
                    enabled = !isBusy,
                ) {
                    Text("Use default commit message")
                }
            }
        }
    }
}

@Composable
private fun PatchFilePreviewRow(file: PatchFileSummary) {
    val extra = PocketGitThemeTokens.extraColors
    val badgeColor = when (file.changeType) {
        PatchFileChangeType.ADD -> extra.successAccent
        PatchFileChangeType.DELETE -> MaterialTheme.colorScheme.error
        PatchFileChangeType.RENAME -> MaterialTheme.colorScheme.tertiary
        PatchFileChangeType.MODIFY -> MaterialTheme.colorScheme.primary
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(
            modifier = Modifier
                .size(20.dp)
                .clip(RoundedCornerShape(5.dp))
                .background(badgeColor.copy(alpha = 0.16f)),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = file.changeType.badge,
                fontFamily = JetBrainsMonoFontFamily,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                color = badgeColor,
            )
        }
        Text(
            text = if (file.changeType == PatchFileChangeType.RENAME && file.oldPath != file.path) {
                "${file.oldPath} → ${file.path}"
            } else {
                file.path
            },
            fontFamily = JetBrainsMonoFontFamily,
            style = MaterialTheme.typography.bodySmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (file.isBinary) {
            Text(
                text = "bin",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            Text(
                text = "+${file.addedCount} -${file.removedCount}",
                fontFamily = JetBrainsMonoFontFamily,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
            )
        }
    }
}

private suspend fun readPatchDocumentSafely(
    context: Context,
    uri: Uri,
): Result<Pair<String, String>> = withContext(Dispatchers.IO) {
    try {
        val displayName = context.contentResolver.query(
            uri,
            arrayOf(OpenableColumns.DISPLAY_NAME),
            null,
            null,
            null,
        )?.use { cursor ->
            if (cursor.moveToFirst()) {
                val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0) cursor.getString(idx) else null
            } else null
        }?.takeIf { it.isNotBlank() } ?: uri.lastPathSegment?.substringAfterLast('/') ?: "patch.diff"

        val input = context.contentResolver.openInputStream(uri)
            ?: return@withContext Result.failure(IllegalStateException("Could not open selected file."))

        val out = ByteArrayOutputStream()
        input.use { stream ->
            val buf = ByteArray(8192)
            var total = 0
            while (true) {
                val read = stream.read(buf)
                if (read <= 0) break
                total += read
                if (total > MAX_PATCH_FILE_BYTES) {
                    return@withContext Result.failure(IllegalStateException("Patch file exceeds 5 MB limit."))
                }
                out.write(buf, 0, read)
            }
        }
        val text = out.toString(StandardCharsets.UTF_8.name())
        if (text.isBlank()) {
            return@withContext Result.failure(IllegalStateException("Selected patch file is empty."))
        }
        Result.success(displayName to text)
    } catch (t: Throwable) {
        Result.failure(t)
    }
}
