package com.example.ui.detail

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CompareArrows
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.domain.model.ConflictChoice
import com.example.domain.model.SyncPlan
import com.example.domain.model.SyncPlanItem
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.PocketGitThemeTokens

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SafConflictPreviewSheet(
    plan: SyncPlan,
    folderName: String,
    onCompareConflict: (SyncPlanItem) -> Unit,
    onApply: (Map<String, ConflictChoice>) -> Unit,
    onDismiss: () -> Unit,
) {
    val extra = PocketGitThemeTokens.extraColors
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val choices = remember(plan) {
        mutableStateMapOf<String, ConflictChoice>().apply {
            plan.conflicts.forEach { put(it.relativePath, it.conflictChoice) }
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("Folder Sync Preview", style = MaterialTheme.typography.headlineSmall)
            Text(
                "Review exact changes between PocketGit and \"$folderName\" before any file is overwritten.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            if (plan.isEmpty) {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = extra.successBg,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(Icons.Rounded.CheckCircle, null, tint = extra.successAccent)
                        Text(
                            "Everything is already in sync — zero differences found.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = extra.successAccent,
                        )
                    }
                }
                Button(
                    onClick = onDismiss,
                    modifier = Modifier.fillMaxWidth().height(48.dp),
                    shape = RoundedCornerShape(14.dp),
                ) {
                    Text("Done")
                }
            } else {
                // Summary chips
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (plan.conflicts.isNotEmpty()) {
                        SyncSummaryBadge("${plan.conflicts.size} conflicts", extra.conflictBg, extra.conflictAccent)
                    }
                    if (plan.toExport.isNotEmpty()) {
                        SyncSummaryBadge("${plan.toExport.size} export", extra.diffHunkBg, extra.diffHunkAccent)
                    }
                    if (plan.toImport.isNotEmpty()) {
                        SyncSummaryBadge("${plan.toImport.size} import", extra.successBg, extra.successAccent)
                    }
                    val deletes = plan.toDeleteSaf.size + plan.toDeleteRepo.size
                    if (deletes > 0) {
                        SyncSummaryBadge("$deletes delete", extra.diffRemovedBg, extra.diffRemovedAccent)
                    }
                }

                if (plan.conflicts.size > 1) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = { plan.conflicts.forEach { choices[it.relativePath] = ConflictChoice.KEEP_REPO } },
                            shape = RoundedCornerShape(10.dp),
                        ) {
                            Text("All Keep Repo")
                        }
                        OutlinedButton(
                            onClick = { plan.conflicts.forEach { choices[it.relativePath] = ConflictChoice.KEEP_FOLDER } },
                            shape = RoundedCornerShape(10.dp),
                        ) {
                            Text("All Keep Folder")
                        }
                    }
                }

                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 360.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (plan.conflicts.isNotEmpty()) {
                        item {
                            Text(
                                "Conflicts (changed in both places)",
                                style = MaterialTheme.typography.titleSmall,
                                color = extra.conflictAccent,
                            )
                        }
                        items(plan.conflicts, key = { "c_${it.relativePath}" }) { item ->
                            val selected = choices[item.relativePath] ?: ConflictChoice.KEEP_REPO
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = extra.conflictBg.copy(alpha = 0.65f),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .border(1.dp, extra.conflictAccent.copy(alpha = 0.35f), RoundedCornerShape(14.dp)),
                            ) {
                                Column(
                                    modifier = Modifier.padding(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Icon(Icons.Rounded.Warning, null, tint = extra.conflictAccent, modifier = Modifier.size(16.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(
                                            text = item.relativePath,
                                            fontFamily = JetBrainsMonoFontFamily,
                                            style = MaterialTheme.typography.labelSmall,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f),
                                        )
                                        if (item.internalExists && item.externalExists) {
                                            TextButton(onClick = { onCompareConflict(item) }) {
                                                Icon(Icons.Rounded.CompareArrows, null, modifier = Modifier.size(15.dp))
                                                Spacer(modifier = Modifier.width(4.dp))
                                                Text("Compare")
                                            }
                                        }
                                    }
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        FilterChip(
                                            selected = selected == ConflictChoice.KEEP_REPO,
                                            onClick = { choices[item.relativePath] = ConflictChoice.KEEP_REPO },
                                            label = { Text(if (item.internalExists) "Keep Repo" else "Delete Folder Copy") },
                                        )
                                        FilterChip(
                                            selected = selected == ConflictChoice.KEEP_FOLDER,
                                            onClick = { choices[item.relativePath] = ConflictChoice.KEEP_FOLDER },
                                            label = { Text(if (item.externalExists) "Keep Folder" else "Delete Repo Copy") },
                                        )
                                    }
                                }
                            }
                        }
                    }

                    if (plan.toImport.isNotEmpty()) {
                        item {
                            Text("Import (Folder → Repo)", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 6.dp))
                        }
                        items(plan.toImport, key = { "i_${it.relativePath}" }) { item ->
                            SimpleSyncRow(item.relativePath, Icons.Rounded.ArrowDownward, extra.successAccent)
                        }
                    }

                    if (plan.toExport.isNotEmpty()) {
                        item {
                            Text("Export (Repo → Folder)", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 6.dp))
                        }
                        items(plan.toExport, key = { "e_${it.relativePath}" }) { item ->
                            SimpleSyncRow(item.relativePath, Icons.Rounded.ArrowUpward, extra.diffHunkAccent)
                        }
                    }

                    if (plan.toDeleteSaf.isNotEmpty()) {
                        item {
                            Text("Delete from Folder", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 6.dp))
                        }
                        items(plan.toDeleteSaf, key = { "ds_${it.relativePath}" }) { item ->
                            SimpleSyncRow(item.relativePath, Icons.Rounded.Delete, extra.diffRemovedAccent)
                        }
                    }

                    if (plan.toDeleteRepo.isNotEmpty()) {
                        item {
                            Text("Delete from Repo", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 6.dp))
                        }
                        items(plan.toDeleteRepo, key = { "dr_${it.relativePath}" }) { item ->
                            SimpleSyncRow(item.relativePath, Icons.Rounded.Delete, extra.diffRemovedAccent)
                        }
                    }
                }

                Spacer(modifier = Modifier.height(4.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    OutlinedButton(
                        onClick = onDismiss,
                        modifier = Modifier.weight(0.4f).height(50.dp),
                        shape = RoundedCornerShape(14.dp),
                    ) {
                        Text("Cancel")
                    }
                    Button(
                        onClick = { onApply(choices.toMap()) },
                        modifier = Modifier
                            .weight(0.6f)
                            .height(50.dp)
                            .testTag("apply_saf_sync_button"),
                        shape = RoundedCornerShape(14.dp),
                    ) {
                        Text("Apply ${plan.totalChanges} change(s)")
                    }
                }
            }
        }
    }
}

@Composable
private fun SyncSummaryBadge(text: String, bg: Color, fg: Color) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelMedium,
        fontWeight = FontWeight.SemiBold,
        color = fg,
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(bg)
            .padding(horizontal = 8.dp, vertical = 4.dp),
    )
}

@Composable
private fun SimpleSyncRow(path: String, icon: androidx.compose.ui.graphics.vector.ImageVector, tint: Color) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .padding(horizontal = 12.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(icon, null, tint = tint, modifier = Modifier.size(16.dp))
        Text(
            text = path,
            fontFamily = JetBrainsMonoFontFamily,
            style = MaterialTheme.typography.bodySmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
