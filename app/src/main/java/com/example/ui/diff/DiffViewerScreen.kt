package com.example.ui.diff

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.WrapText
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.domain.git.SyntaxHighlighter
import com.example.domain.git.UnifiedDiffParser
import com.example.domain.model.DiffLine
import com.example.domain.model.DiffLineType
import com.example.domain.model.FileDiff
import com.example.ui.components.ShimmerSkeletonList
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.PocketGitThemeTokens
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DiffViewerScreen(
    title: String,
    subtitle: String,
    loadRawDiff: suspend () -> String?,
    precomputedDiffs: List<FileDiff>? = null,
    onBack: () -> Unit,
    onOpenInEditor: ((String) -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val extra = PocketGitThemeTokens.extraColors
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()
    val hScroll = rememberScrollState()

    var fileDiffs by remember { mutableStateOf<List<FileDiff>>(precomputedDiffs.orEmpty()) }
    var rawCache by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(precomputedDiffs == null) }
    var selectedFileIdx by remember { mutableIntStateOf(0) }
    var softWrap by remember { mutableStateOf(false) }

    LaunchedEffect(title, subtitle, precomputedDiffs) {
        if (precomputedDiffs != null) {
            fileDiffs = precomputedDiffs
            loading = false
            return@LaunchedEffect
        }
        loading = true
        val raw = loadRawDiff()
        rawCache = raw
        fileDiffs = if (raw.isNullOrBlank()) emptyList() else withContext(Dispatchers.Default) {
            UnifiedDiffParser.parse(raw)
        }
        selectedFileIdx = 0
        loading = false
    }

    val activeDiff = fileDiffs.getOrNull(selectedFileIdx)
    val lang = remember(activeDiff?.displayPath) {
        activeDiff?.let { SyntaxHighlighter.detectLanguage(it.displayPath) }
    }
    val hunkIndices = remember(activeDiff?.lines) {
        activeDiff?.lines?.mapIndexedNotNull { idx, l -> if (l.type == DiffLineType.HUNK_HEADER) idx else null }.orEmpty()
    }

    Box(modifier = modifier.fillMaxSize().background(extra.codeSurface)) {
        Column(modifier = Modifier.fillMaxSize()) {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("diff_back_button")) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                    }
                },
                title = {
                    Column {
                        Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            text = subtitle,
                            fontFamily = JetBrainsMonoFontFamily,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = extra.codeGutter),
            )

            if (fileDiffs.size > 1) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(extra.codeGutter)
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    fileDiffs.forEachIndexed { idx, fd ->
                        FilterChip(
                            selected = selectedFileIdx == idx,
                            onClick = {
                                selectedFileIdx = idx
                                scope.launch { listState.scrollToItem(0) }
                            },
                            label = {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Text(
                                        fd.shortBadge,
                                        fontFamily = JetBrainsMonoFontFamily,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 11.sp,
                                    )
                                    Text(
                                        fd.displayPath.substringAfterLast('/'),
                                        fontFamily = JetBrainsMonoFontFamily,
                                        fontSize = 12.sp,
                                        maxLines = 1,
                                    )
                                    if (!fd.isBinary) {
                                        Text("+${fd.addedCount}", color = extra.diffAddedAccent, fontSize = 10.5.sp)
                                        Text("-${fd.removedCount}", color = extra.diffRemovedAccent, fontSize = 10.5.sp)
                                    }
                                }
                            },
                        )
                    }
                }
            }

            if (loading) {
                ShimmerSkeletonList(count = 8)
            } else if (activeDiff == null) {
                Box(
                    modifier = Modifier.fillMaxSize().padding(24.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        "No text differences to display.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else if (activeDiff.isBinary) {
                Box(
                    modifier = Modifier.fillMaxSize().padding(24.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                    ) {
                        Column(
                            modifier = Modifier.padding(20.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text("Binary file changed", style = MaterialTheme.typography.titleMedium)
                            Text(
                                activeDiff.displayPath,
                                fontFamily = JetBrainsMonoFontFamily,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            } else {
                // Header summary strip for current file
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(extra.codeGutter.copy(alpha = 0.7f))
                        .border(0.5.dp, extra.codeBorder)
                        .padding(horizontal = 14.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = activeDiff.displayPath,
                        fontFamily = JetBrainsMonoFontFamily,
                        fontSize = 11.5.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "${lang?.label ?: "Text"}  +${activeDiff.addedCount} -${activeDiff.removedCount}",
                        fontFamily = JetBrainsMonoFontFamily,
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                val bodyModifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .let { if (!softWrap) it.horizontalScroll(hScroll) else it }

                LazyColumn(
                    state = listState,
                    modifier = bodyModifier,
                    contentPadding = PaddingValues(bottom = 92.dp),
                ) {
                    itemsIndexed(activeDiff.lines, key = { i, _ -> "${selectedFileIdx}_$i" }) { _, line ->
                        DiffCodeLineRow(
                            line = line,
                            language = lang ?: com.example.domain.git.CodeLanguage.PLAIN,
                            softWrap = softWrap,
                        )
                    }
                    if (activeDiff.isTruncated && rawCache != null) {
                        item {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(16.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                FilledTonalButton(
                                    onClick = {
                                        scope.launch {
                                            fileDiffs = withContext(Dispatchers.Default) {
                                                UnifiedDiffParser.parse(rawCache!!, maxLinesPerFile = 20_000)
                                            }
                                        }
                                    },
                                ) {
                                    Text("Load remaining lines (${activeDiff.totalRawLines} total)")
                                }
                            }
                        }
                    }
                }
            }
        }

        // Calm Floating Toolbar
        if (activeDiff != null && !activeDiff.isBinary) {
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
                        onClick = { softWrap = !softWrap },
                        modifier = Modifier.testTag("diff_toggle_wrap"),
                    ) {
                        Icon(
                            Icons.AutoMirrored.Rounded.WrapText,
                            contentDescription = "Toggle soft wrap",
                            tint = if (softWrap) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    IconButton(
                        onClick = {
                            val current = listState.firstVisibleItemIndex
                            val prev = hunkIndices.lastOrNull { it < current } ?: hunkIndices.firstOrNull()
                            if (prev != null) scope.launch { listState.animateScrollToItem(prev) }
                        },
                        enabled = hunkIndices.isNotEmpty(),
                    ) {
                        Icon(Icons.Rounded.KeyboardArrowUp, contentDescription = "Previous hunk")
                    }
                    IconButton(
                        onClick = {
                            val current = listState.firstVisibleItemIndex
                            val next = hunkIndices.firstOrNull { it > current } ?: hunkIndices.lastOrNull()
                            if (next != null) scope.launch { listState.animateScrollToItem(next) }
                        },
                        enabled = hunkIndices.isNotEmpty(),
                    ) {
                        Icon(Icons.Rounded.KeyboardArrowDown, contentDescription = "Next hunk")
                    }
                    if (onOpenInEditor != null && activeDiff.changeType != "DELETE") {
                        IconButton(
                            onClick = { onOpenInEditor(activeDiff.displayPath) },
                            modifier = Modifier.testTag("diff_open_editor"),
                        ) {
                            Icon(Icons.Rounded.Edit, contentDescription = "Open file in editor")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DiffCodeLineRow(
    line: DiffLine,
    language: com.example.domain.git.CodeLanguage,
    softWrap: Boolean,
) {
    val extra = PocketGitThemeTokens.extraColors
    val bg = when (line.type) {
        DiffLineType.ADDED -> extra.diffAddedBg
        DiffLineType.REMOVED -> extra.diffRemovedBg
        DiffLineType.HUNK_HEADER -> extra.diffHunkBg
        else -> extra.codeSurface
    }
    val gutterColor = when (line.type) {
        DiffLineType.ADDED -> extra.diffAddedAccent
        DiffLineType.REMOVED -> extra.diffRemovedAccent
        DiffLineType.HUNK_HEADER -> extra.diffHunkAccent
        else -> extra.codeLineNumber
    }
    val prefix = when (line.type) {
        DiffLineType.ADDED -> "+"
        DiffLineType.REMOVED -> "-"
        else -> " "
    }

    val highlighted = remember(line.content, language, line.type, extra.syntax) {
        if (line.type == DiffLineType.HUNK_HEADER || line.type == DiffLineType.META) {
            null
        } else {
            SyntaxHighlighter.highlightLine(line.content, language, extra.syntax)
        }
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(bg)
            .padding(vertical = 1.5.dp),
        verticalAlignment = Alignment.Top,
    ) {
        if (line.type == DiffLineType.HUNK_HEADER) {
            Text(
                text = line.content,
                fontFamily = JetBrainsMonoFontFamily,
                fontSize = 11.5.sp,
                color = extra.diffHunkAccent,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
            )
        } else {
            Text(
                text = line.oldLineNumber?.toString() ?: "",
                fontFamily = JetBrainsMonoFontFamily,
                fontSize = 10.5.sp,
                color = extra.codeLineNumber,
                textAlign = TextAlign.End,
                modifier = Modifier
                    .width(34.dp)
                    .padding(end = 4.dp),
            )
            Text(
                text = line.newLineNumber?.toString() ?: "",
                fontFamily = JetBrainsMonoFontFamily,
                fontSize = 10.5.sp,
                color = extra.codeLineNumber,
                textAlign = TextAlign.End,
                modifier = Modifier
                    .width(34.dp)
                    .padding(end = 6.dp),
            )
            Text(
                text = prefix,
                fontFamily = JetBrainsMonoFontFamily,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                color = gutterColor,
                modifier = Modifier.width(14.dp),
            )
            if (highlighted != null) {
                Text(
                    text = highlighted,
                    fontFamily = JetBrainsMonoFontFamily,
                    fontSize = 12.sp,
                    lineHeight = 18.sp,
                    softWrap = softWrap,
                    modifier = Modifier.padding(end = 16.dp),
                )
            } else {
                Text(
                    text = line.content,
                    fontFamily = JetBrainsMonoFontFamily,
                    fontSize = 12.sp,
                    color = extra.codeLineNumber,
                    softWrap = softWrap,
                    modifier = Modifier.padding(end = 16.dp),
                )
            }
        }
    }
}
