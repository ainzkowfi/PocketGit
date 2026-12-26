package com.example.ui.editor

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Redo
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Difference
import androidx.compose.material.icons.rounded.DoneAll
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.common.SecurityUtils
import com.example.core.database.RepositoryEntity
import com.example.data.git.JGitRepositoryImpl
import com.example.data.sync.SafSyncEngineImpl
import com.example.domain.git.SyntaxHighlighter
import com.example.domain.model.GitResult
import com.example.ui.theme.CodeTextStyle
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.PocketGitThemeTokens
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FileEditorScreen(
    repo: RepositoryEntity,
    relativePath: String,
    gitRepo: JGitRepositoryImpl,
    safSyncEngine: SafSyncEngineImpl,
    onBack: () -> Unit,
    onViewDiff: (String) -> Unit,
    onNotify: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val extra = PocketGitThemeTokens.extraColors
    val scope = rememberCoroutineScope()
    val repoDir = remember(repo.localPath) { File(repo.localPath) }
    val targetFile = remember(repoDir, relativePath) { SecurityUtils.resolveSafeRepoFile(repoDir, relativePath) }
    val language = remember(relativePath) { SyntaxHighlighter.detectLanguage(relativePath) }

    var loadedText by remember { mutableStateOf("") }
    var text by remember { mutableStateOf("") }
    var isBinary by remember { mutableStateOf(false) }
    var loadError by remember { mutableStateOf<String?>(null) }
    var showUnsavedDialog by remember { mutableStateOf(false) }
    var searchOpen by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }

    val undoStack = remember { mutableStateListOf<String>() }
    val redoStack = remember { mutableStateListOf<String>() }
    val isDirty = text != loadedText

    val vScroll = rememberScrollState()
    val hScroll = rememberScrollState()

    val syntaxVisualTransformation = remember(language, extra.syntax) {
        VisualTransformation { annotated ->
            val raw = annotated.text
            if (raw.length > 60_000) {
                TransformedText(annotated, OffsetMapping.Identity)
            } else {
                TransformedText(
                    SyntaxHighlighter.highlightDocument(raw, language, extra.syntax),
                    OffsetMapping.Identity,
                )
            }
        }
    }

    LaunchedEffect(targetFile) {
        if (targetFile == null || !targetFile.exists()) {
            loadError = "File not found or path blocked for safety."
            return@LaunchedEffect
        }
        withContext(Dispatchers.IO) {
            try {
                val bytes = targetFile.readBytes()
                val looksBinary = bytes.take(1024).any { it == 0.toByte() }
                if (looksBinary) {
                    isBinary = true
                } else if (bytes.size > 1_000_000) {
                    loadError = "File is too large (>1 MB) to edit safely on device."
                } else {
                    val str = String(bytes, Charsets.UTF_8)
                    loadedText = str
                    text = str
                }
            } catch (e: Exception) {
                loadError = e.message ?: "Unable to read file."
            }
        }
    }

    fun requestBack() {
        if (isDirty) showUnsavedDialog = true else onBack()
    }

    BackHandler(enabled = true) { requestBack() }

    fun saveFile(alsoStage: Boolean) {
        val file = targetFile ?: return
        scope.launch {
            withContext(Dispatchers.IO) {
                file.parentFile?.mkdirs()
                file.writeText(text, Charsets.UTF_8)
            }
            loadedText = text
            var extraMsg = ""
            if (repo.syncMode == RepositoryEntity.SYNC_MODE_MIRROR_TO_SAF && !repo.safTreeUri.isNullOrBlank()) {
                val exp = safSyncEngine.exportSpecificPaths(repo.repoId, repoDir, repo.safTreeUri, listOf(relativePath))
                if (exp is GitResult.Success) extraMsg = " · mirrored"
            }
            if (alsoStage) {
                gitRepo.stagePaths(repo.repoId, repoDir, listOf(relativePath))
                extraMsg += " · staged"
            }
            onNotify("Saved ${relativePath.substringAfterLast('/')}$extraMsg")
        }
    }

    Box(modifier = modifier.fillMaxSize().background(extra.codeSurface)) {
        Column(modifier = Modifier.fillMaxSize()) {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = ::requestBack, modifier = Modifier.testTag("editor_back_button")) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                    }
                },
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Column(modifier = Modifier.weight(1f, fill = false)) {
                            Text(
                                text = relativePath.substringAfterLast('/'),
                                fontFamily = JetBrainsMonoFontFamily,
                                style = MaterialTheme.typography.titleSmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = "${language.label} · ${text.count { it == '\n' } + 1} lines",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        if (isDirty) {
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(extra.conflictAccent),
                            )
                        }
                    }
                },
                actions = {
                    IconButton(
                        onClick = { searchOpen = !searchOpen },
                        modifier = Modifier.testTag("editor_search_toggle"),
                    ) {
                        Icon(if (searchOpen) Icons.Rounded.Close else Icons.Rounded.Search, contentDescription = "Find in file")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = extra.codeGutter),
            )

            AnimatedVisibility(visible = searchOpen) {
                val matchCount = remember(text, searchQuery) {
                    if (searchQuery.isBlank()) 0
                    else Regex(Regex.escape(searchQuery), RegexOption.IGNORE_CASE).findAll(text).count()
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(extra.codeGutter)
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        placeholder = { Text("Find text…") },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(12.dp),
                    )
                    Text(
                        text = if (searchQuery.isBlank()) "" else "$matchCount",
                        fontFamily = JetBrainsMonoFontFamily,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            if (isBinary || loadError != null) {
                Box(modifier = Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                    Text(
                        text = loadError ?: "Binary file — preview editing is disabled.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                val lineCount = remember(text) { text.count { it == '\n' } + 1 }
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .verticalScroll(vScroll)
                        .padding(bottom = 88.dp),
                ) {
                    // Synchronized line number gutter
                    Column(
                        modifier = Modifier
                            .background(extra.codeGutter)
                            .border(0.5.dp, extra.codeBorder)
                            .padding(horizontal = 8.dp, vertical = 12.dp),
                        horizontalAlignment = Alignment.End,
                    ) {
                        for (i in 1..lineCount) {
                            Text(
                                text = i.toString(),
                                fontFamily = JetBrainsMonoFontFamily,
                                fontSize = 12.sp,
                                lineHeight = 19.sp,
                                color = extra.codeLineNumber,
                                textAlign = TextAlign.End,
                            )
                        }
                    }

                    // Live syntax-highlighted monospace editor
                    BasicTextField(
                        value = text,
                        onValueChange = { updated ->
                            if (updated != text) {
                                if (undoStack.size >= 40) undoStack.removeAt(0)
                                undoStack.add(text)
                                redoStack.clear()
                                text = updated
                            }
                        },
                        textStyle = CodeTextStyle.copy(color = extra.syntax.defaultText),
                        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                        visualTransformation = syntaxVisualTransformation,
                        modifier = Modifier
                            .weight(1f)
                            .horizontalScroll(hScroll)
                            .padding(horizontal = 12.dp, vertical = 12.dp)
                            .testTag("editor_text_field"),
                    )
                }
            }
        }

        // Calm Editor Floating Toolbar
        if (!isBinary && loadError == null) {
            Surface(
                shape = RoundedCornerShape(28.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHighest,
                tonalElevation = 6.dp,
                shadowElevation = 6.dp,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 18.dp),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    IconButton(
                        enabled = undoStack.isNotEmpty(),
                        onClick = {
                            if (undoStack.isNotEmpty()) {
                                redoStack.add(text)
                                text = undoStack.removeAt(undoStack.lastIndex)
                            }
                        },
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.Undo, contentDescription = "Undo")
                    }
                    IconButton(
                        enabled = redoStack.isNotEmpty(),
                        onClick = {
                            if (redoStack.isNotEmpty()) {
                                undoStack.add(text)
                                text = redoStack.removeAt(redoStack.lastIndex)
                            }
                        },
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.Redo, contentDescription = "Redo")
                    }
                    IconButton(
                        onClick = { onViewDiff(relativePath) },
                        modifier = Modifier.testTag("editor_view_diff"),
                    ) {
                        Icon(Icons.Rounded.Difference, contentDescription = "View diff")
                    }
                    IconButton(
                        enabled = isDirty,
                        onClick = { saveFile(alsoStage = false) },
                        modifier = Modifier.testTag("editor_save_button"),
                    ) {
                        Icon(
                            Icons.Rounded.Save,
                            contentDescription = "Save file",
                            tint = if (isDirty) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    IconButton(
                        onClick = { saveFile(alsoStage = true) },
                        modifier = Modifier.testTag("editor_save_stage_button"),
                    ) {
                        Icon(Icons.Rounded.DoneAll, contentDescription = "Save and stage")
                    }
                }
            }
        }
    }

    if (showUnsavedDialog) {
        AlertDialog(
            onDismissRequest = { showUnsavedDialog = false },
            title = { Text("Unsaved changes") },
            text = { Text("Save your changes to ${relativePath.substringAfterLast('/')} before leaving?") },
            confirmButton = {
                Button(onClick = {
                    showUnsavedDialog = false
                    saveFile(alsoStage = false)
                    onBack()
                }) { Text("Save & exit") }
            },
            dismissButton = {
                TextButton(onClick = {
                    showUnsavedDialog = false
                    onBack()
                }) { Text("Discard") }
            },
        )
    }
}
