package io.github.chocoorange27.filmedge.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Photo
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.chocoorange27.filmedge.data.ExportedPhoto
import io.github.chocoorange27.filmedge.ui.theme.FilmEdgeColors
import io.github.chocoorange27.filmedge.ui.theme.TabularNumberStyle

/**
 * The photo queue panel. Every row carries its number, name, pixel size and a
 * demo badge, and selecting one closes the sheet.
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun PhotoQueueSheet(
    state: StudioUiState,
    viewModel: StudioViewModel,
    onPickPhotos: () -> Unit,
    onPickFolder: () -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = FilmEdgeColors.Panel,
        dragHandle = null,
    ) {
        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Text("照片队列", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.weight(1f))
                Text(
                    "${state.queue.size} 张",
                    style = MaterialTheme.typography.labelSmall,
                    color = FilmEdgeColors.Muted,
                )
                IconAction(onClick = onDismiss) {
                    Icon(Icons.Default.Close, contentDescription = "关闭", Modifier.size(18.dp))
                }
            }
            Spacer(Modifier.height(10.dp))

            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                StudioButton(
                    text = "选择照片",
                    onClick = {
                        onDismiss()
                        onPickPhotos()
                    },
                    modifier = Modifier.weight(1f),
                    leading = { Icon(Icons.Default.Photo, contentDescription = null, Modifier.size(15.dp)) },
                )
                StudioButton(
                    text = "导入文件夹",
                    onClick = {
                        onDismiss()
                        onPickFolder()
                    },
                    modifier = Modifier.weight(1f),
                    leading = { Icon(Icons.Default.Folder, contentDescription = null, Modifier.size(15.dp)) },
                )
            }
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                StudioButton(
                    text = "演示样张",
                    onClick = {
                        viewModel.loadDemoPhoto()
                        onDismiss()
                    },
                    modifier = Modifier.weight(1f),
                )
                StudioButton(
                    text = "清空队列",
                    onClick = {
                        viewModel.clearQueue()
                        onDismiss()
                    },
                    enabled = state.queue.isNotEmpty(),
                    kind = StudioButtonKind.Quiet,
                    modifier = Modifier.weight(1f),
                )
            }
            Spacer(Modifier.height(12.dp))

            if (state.queue.isEmpty()) {
                Hint("队列是空的。导入照片或载入演示样张开始。")
                Spacer(Modifier.height(12.dp))
            } else {
                LazyColumn(modifier = Modifier.heightIn(max = 420.dp)) {
                    itemsIndexed(state.queue, key = { _, photo -> photo.id }) { index, photo ->
                        val selected = photo.id == state.selectedId
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 3.dp)
                                .clip(StudioWidgets.ControlShape)
                                .background(if (selected) FilmEdgeColors.SelectedCard else FilmEdgeColors.InputBg)
                                .border(
                                    1.dp,
                                    if (selected) FilmEdgeColors.BorderActive else FilmEdgeColors.LineSoft,
                                    StudioWidgets.ControlShape,
                                )
                                .clickable {
                                    viewModel.selectPhoto(photo.id)
                                    onDismiss()
                                }
                                .padding(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                "%02d".format(index + 1),
                                style = MaterialTheme.typography.labelSmall.merge(TabularNumberStyle),
                                color = FilmEdgeColors.Subtle,
                                modifier = Modifier.width(26.dp),
                            )
                            photo.record.thumbnail?.let { thumb ->
                                androidx.compose.foundation.Image(
                                    bitmap = thumb.asImageBitmap(),
                                    contentDescription = null,
                                    modifier = Modifier
                                        .size(48.dp)
                                        .clip(StudioWidgets.ControlShape),
                                )
                                Spacer(Modifier.width(10.dp))
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        photo.record.name,
                                        style = MaterialTheme.typography.labelMedium,
                                        color = if (selected) FilmEdgeColors.Text else FilmEdgeColors.TextSecondary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f, fill = false),
                                    )
                                    if (photo.isDemo) {
                                        Spacer(Modifier.width(6.dp))
                                        Text(
                                            "演示",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = FilmEdgeColors.AccentDark,
                                        )
                                    }
                                }
                                Text(
                                    "${photo.record.width} × ${photo.record.height}",
                                    style = MaterialTheme.typography.labelSmall.merge(TabularNumberStyle),
                                    color = FilmEdgeColors.Muted,
                                )
                            }
                            if (selected) {
                                ActiveDot(modifier = Modifier.padding(horizontal = 6.dp))
                            }
                            IconAction(onClick = { viewModel.removePhoto(photo.id) }) {
                                Icon(Icons.Default.Delete, contentDescription = "移除", Modifier.size(16.dp))
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
        }
    }
}

/**
 * The export progress card and, once finished, the completion banner.
 */
@Composable
fun ExportProgressOverlay(
    state: StudioUiState,
    viewModel: StudioViewModel,
    onShare: (ExportedPhoto) -> Unit,
    onView: (ExportedPhoto) -> Unit,
) {
    val export = state.export
    if (export.active) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp)
                .clip(StudioWidgets.PanelShape)
                .background(FilmEdgeColors.PanelRaised)
                .border(1.dp, FilmEdgeColors.Line, StudioWidgets.PanelShape)
                .padding(14.dp),
        ) {
            Column {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Text(
                        if (export.cancelling) "完成正在导出的照片后停止…" else export.currentName,
                        style = MaterialTheme.typography.labelMedium,
                        color = FilmEdgeColors.Text,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        "${export.done} / ${export.total}",
                        style = MaterialTheme.typography.labelSmall.merge(TabularNumberStyle),
                        color = FilmEdgeColors.Muted,
                    )
                }
                Spacer(Modifier.height(8.dp))
                LinearProgressIndicator(
                    progress = { if (export.total > 0) export.done.toFloat() / export.total else 0f },
                    color = FilmEdgeColors.Accent,
                    trackColor = FilmEdgeColors.Line,
                    modifier = Modifier.fillMaxWidth().height(3.dp),
                )
                Spacer(Modifier.height(10.dp))
                StudioButton(
                    text = if (export.cancelling) "正在停止…" else "完成当前张后停止",
                    onClick = { viewModel.cancelExport() },
                    enabled = !export.cancelling,
                    kind = StudioButtonKind.Quiet,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
        return
    }

    if (export.summary.isEmpty() && export.errors.isEmpty()) return
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp)
            .clip(StudioWidgets.PanelShape)
            .background(FilmEdgeColors.PanelRaised)
            .border(
                1.dp,
                if (export.errors.isEmpty()) FilmEdgeColors.Line else FilmEdgeColors.Error.copy(alpha = 0.6f),
                StudioWidgets.PanelShape,
            )
            .padding(14.dp),
    ) {
        Column {
            Text(
                export.summary.ifEmpty { "导出已结束" },
                style = MaterialTheme.typography.labelMedium,
                color = FilmEdgeColors.Text,
            )
            val last = export.lastExported
            if (last != null) {
                Text(
                    last.displayName,
                    style = MaterialTheme.typography.bodySmall,
                    color = FilmEdgeColors.Muted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (export.errors.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                export.errors.forEach { error ->
                    Text(
                        error,
                        style = MaterialTheme.typography.bodySmall,
                        color = FilmEdgeColors.Error,
                        modifier = Modifier.padding(vertical = 2.dp),
                    )
                }
            }
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                if (last != null) {
                    StudioButton(
                        text = "分享",
                        onClick = { onShare(last) },
                        kind = StudioButtonKind.Primary,
                        modifier = Modifier.weight(1f),
                    )
                    StudioButton(
                        text = "相册查看",
                        onClick = { onView(last) },
                        modifier = Modifier.weight(1f),
                    )
                }
                StudioButton(
                    text = "关闭",
                    onClick = { viewModel.dismissExportSummary() },
                    kind = StudioButtonKind.Quiet,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}
