package io.github.chocoorange27.filmedge.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.scrollBy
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DragHandle
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Photo
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import io.github.chocoorange27.filmedge.data.ExportedPhoto
import io.github.chocoorange27.filmedge.ui.theme.FilmEdgeColors
import io.github.chocoorange27.filmedge.ui.theme.TabularNumberStyle
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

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
    val listState = rememberLazyListState()
    val coroutineScope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current
    val canReorder = state.queue.size >= 2 && !state.export.active && !state.cropMode
    val latestQueue by rememberUpdatedState(state.queue)
    val latestCanReorder by rememberUpdatedState(canReorder)
    var draggedId by remember { mutableStateOf<String?>(null) }
    var dragOffsetY by remember { mutableFloatStateOf(0f) }
    var sheetNotice by remember { mutableStateOf("") }

    fun trySwapDraggedItem() {
        val activeId = draggedId ?: return
        val actualIndex = latestQueue.indexOfFirst { it.id == activeId }
        if (actualIndex < 0) return
        val visible = listState.layoutInfo.visibleItemsInfo
        val currentInfo = visible.firstOrNull { it.key == activeId } ?: return
        // Wait until LazyColumn has laid out the previous move before checking again.
        if (currentInfo.index != actualIndex) return
        val slots = visible.map { StudioStateLogic.QueueItemSlot(it.index, it.offset, it.size) }
        val currentSlot = StudioStateLogic.QueueItemSlot(currentInfo.index, currentInfo.offset, currentInfo.size)
        val (target, nextOffsetY) = StudioStateLogic.findDragSwapTarget(currentSlot, dragOffsetY, slots) ?: return
        val anchorIndex = listState.firstVisibleItemIndex
        val anchorOffset = listState.firstVisibleItemScrollOffset
        if (viewModel.movePhoto(currentSlot.index, target.index)) {
            dragOffsetY = nextOffsetY
            if (currentSlot.index == 0 || target.index == 0) {
                listState.requestScrollToItem(anchorIndex, anchorOffset)
            }
        }
    }

    LaunchedEffect(canReorder) {
        if (!canReorder) {
            draggedId = null
            dragOffsetY = 0f
        }
    }

    LaunchedEffect(sheetNotice) {
        if (sheetNotice.isNotEmpty()) {
            delay(2_500L)
            sheetNotice = ""
        }
    }

    LaunchedEffect(draggedId) {
        val activeId = draggedId ?: return@LaunchedEffect
        val edgePx = with(density) { 48.dp.toPx() }
        val maxStepPx = with(density) { 10.dp.toPx() }
        while (draggedId == activeId) {
            withFrameMillis { }
            val info = listState.layoutInfo
            val currentItem = info.visibleItemsInfo.firstOrNull { it.key == activeId } ?: continue
            val actualIndex = latestQueue.indexOfFirst { it.id == activeId }
            if (actualIndex < 0 || currentItem.index != actualIndex) continue
            val itemTop = currentItem.offset + dragOffsetY
            val itemBottom = itemTop + currentItem.size
            val viewportStart = info.viewportStartOffset.toFloat()
            val viewportEnd = info.viewportEndOffset.toFloat()
            val scrollRequest = when {
                itemBottom > viewportEnd - edgePx && listState.canScrollForward ->
                    (((itemBottom - (viewportEnd - edgePx)) / edgePx).coerceIn(0.2f, 1.5f)) * maxStepPx
                itemTop < viewportStart + edgePx && listState.canScrollBackward ->
                    -((((viewportStart + edgePx) - itemTop) / edgePx).coerceIn(0.2f, 1.5f)) * maxStepPx
                else -> 0f
            }
            if (scrollRequest != 0f) {
                val consumed = listState.scrollBy(scrollRequest)
                if (consumed != 0f) {
                    dragOffsetY += consumed
                    trySwapDraggedItem()
                }
            }
        }
    }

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
                        draggedId = null
                        dragOffsetY = 0f
                        viewModel.clearQueue()
                        onDismiss()
                    },
                    enabled = state.queue.isNotEmpty() && !state.export.active,
                    kind = StudioButtonKind.Quiet,
                    modifier = Modifier.weight(1f),
                )
            }
            if (state.queue.isNotEmpty()) {
                Spacer(Modifier.height(10.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = sheetNotice.ifEmpty {
                            if (state.queue.size >= 2) "拖动右侧手柄可调整顺序" else "导入多张照片后可倒序或拖拽调序"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = if (sheetNotice.isNotEmpty()) FilmEdgeColors.Accent else FilmEdgeColors.Muted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    StudioButton(
                        text = "一键倒序",
                        onClick = {
                            draggedId = null
                            dragOffsetY = 0f
                            viewModel.reverseQueue()
                            sheetNotice = "已倒序排列 ${state.queue.size} 张，当前第 01 张"
                            coroutineScope.launch { listState.animateScrollToItem(0) }
                        },
                        enabled = canReorder,
                        leading = { Icon(Icons.Default.SwapVert, contentDescription = null, Modifier.size(15.dp)) },
                    )
                }
            }
            Spacer(Modifier.height(10.dp))

            if (state.queue.isEmpty()) {
                Hint("队列是空的。导入照片或载入演示样张开始。")
                Spacer(Modifier.height(12.dp))
            } else {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.heightIn(max = 420.dp),
                ) {
                    itemsIndexed(state.queue, key = { _, photo -> photo.id }) { index, photo ->
                        val selected = photo.id == state.selectedId
                        val isDragging = photo.id == draggedId
                        Row(
                            modifier = Modifier
                                .then(if (!isDragging) Modifier.animateItem() else Modifier)
                                .fillMaxWidth()
                                .zIndex(if (isDragging) 1f else 0f)
                                .graphicsLayer {
                                    if (isDragging) {
                                        translationY = dragOffsetY
                                        scaleX = 1.02f
                                        scaleY = 1.02f
                                        shadowElevation = with(density) { 8.dp.toPx() }
                                    }
                                }
                                .padding(vertical = 3.dp)
                                .clip(StudioWidgets.ControlShape)
                                .background(
                                    when {
                                        isDragging -> FilmEdgeColors.PanelRaised
                                        selected -> FilmEdgeColors.SelectedCard
                                        else -> FilmEdgeColors.InputBg
                                    },
                                )
                                .border(
                                    1.dp,
                                    when {
                                        isDragging -> FilmEdgeColors.Accent
                                        selected -> FilmEdgeColors.BorderActive
                                        else -> FilmEdgeColors.LineSoft
                                    },
                                    StudioWidgets.ControlShape,
                                )
                                .clickable(enabled = draggedId == null) {
                                    viewModel.selectPhoto(photo.id)
                                    onDismiss()
                                }
                                .padding(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                "%02d".format(index + 1),
                                style = MaterialTheme.typography.labelSmall.merge(TabularNumberStyle),
                                color = if (isDragging || selected) FilmEdgeColors.Accent else FilmEdgeColors.Subtle,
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
                                        color = if (selected || isDragging) FilmEdgeColors.Text else FilmEdgeColors.TextSecondary,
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
                            IconAction(
                                onClick = {
                                    if (draggedId == photo.id) {
                                        draggedId = null
                                        dragOffsetY = 0f
                                    }
                                    viewModel.removePhoto(photo.id)
                                },
                                enabled = !state.export.active,
                            ) {
                                Icon(Icons.Default.Delete, contentDescription = "移除", Modifier.size(16.dp))
                            }
                            if (state.queue.size >= 2) {
                                Box(
                                    modifier = Modifier
                                        .size(34.dp)
                                        .clip(StudioWidgets.ControlShape)
                                        .pointerInput(photo.id) {
                                            detectDragGestures(
                                                onDragStart = {
                                                    if (!latestCanReorder) return@detectDragGestures
                                                    draggedId = photo.id
                                                    dragOffsetY = 0f
                                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                                },
                                                onDrag = { change, dragAmount ->
                                                    if (draggedId != photo.id) return@detectDragGestures
                                                    change.consume()
                                                    dragOffsetY += dragAmount.y
                                                    trySwapDraggedItem()
                                                },
                                                onDragEnd = {
                                                    if (draggedId == photo.id) {
                                                        draggedId = null
                                                        dragOffsetY = 0f
                                                    }
                                                },
                                                onDragCancel = {
                                                    if (draggedId == photo.id) {
                                                        draggedId = null
                                                        dragOffsetY = 0f
                                                    }
                                                },
                                            )
                                        },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        Icons.Default.DragHandle,
                                        contentDescription = "拖动调整顺序",
                                        tint = when {
                                            !canReorder -> FilmEdgeColors.Subtle
                                            isDragging -> FilmEdgeColors.Accent
                                            else -> FilmEdgeColors.Muted
                                        },
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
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
