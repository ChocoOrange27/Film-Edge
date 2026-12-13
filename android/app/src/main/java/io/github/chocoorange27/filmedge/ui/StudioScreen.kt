package io.github.chocoorange27.filmedge.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Crop
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Photo
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.chocoorange27.filmedge.ui.theme.FilmEdgeColors
import io.github.chocoorange27.filmedge.ui.theme.TabularNumberStyle
import kotlinx.coroutines.delay

/** How long a notice stays on screen before it clears itself. */
private const val NOTICE_MS = 3_000L

/**
 * The darkroom workbench: the toolbar, the preview stage and the six-tab
 * control drawer, with the queue sheet, export overlay and about dialog on top.
 */
@Composable
fun StudioScreen(
    viewModel: StudioViewModel,
    onPickPhotos: () -> Unit,
    onPickFolder: () -> Unit,
    onPickExportFolder: () -> Unit,
    onShare: (io.github.chocoorange27.filmedge.data.ExportedPhoto) -> Unit,
    onView: (io.github.chocoorange27.filmedge.data.ExportedPhoto) -> Unit,
) {
    val state by viewModel.state.collectAsState()
    var tab by rememberSaveable { mutableStateOf(StudioTab.Stock) }
    var showQueue by rememberSaveable { mutableStateOf(false) }
    var showAbout by rememberSaveable { mutableStateOf(false) }
    // Holding the stage compares against the original with no delay.
    var pressing by remember { mutableStateOf(false) }

    if (state.cropMode) {
        CropScreen(state, viewModel)
        return
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(FilmEdgeColors.Bg)
            .statusBarsPadding()
            .navigationBarsPadding(),
    ) {
        StudioToolbar(
            state = state,
            viewModel = viewModel,
            onOpenQueue = { showQueue = true },
        )

        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .background(
                    Brush.radialGradient(
                        colors = listOf(FilmEdgeColors.StageCenter, FilmEdgeColors.Bg),
                        radius = 900f,
                    )
                ),
        ) {
            StudioStage(
                state = state,
                viewModel = viewModel,
                pressing = pressing,
                onPressingChange = { pressing = it },
                onPickPhotos = onPickPhotos,
                onPickFolder = onPickFolder,
                modifier = Modifier.fillMaxSize(),
            )
            if (state.notice.isNotEmpty()) {
                LaunchedEffect(state.notice) {
                    delay(NOTICE_MS)
                    viewModel.clearNotice()
                }
                NoticePill(
                    text = state.notice,
                    isError = state.noticeIsError,
                    onDismiss = { viewModel.clearNotice() },
                    modifier = Modifier.align(Alignment.TopCenter).padding(top = 8.dp),
                )
            }
        }

        TabStrip(selected = tab, onSelect = { tab = it })

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 300.dp, max = 340.dp)
                .background(FilmEdgeColors.Panel)
                .border(1.dp, FilmEdgeColors.LineSoft)
                .padding(horizontal = 16.dp, vertical = 12.dp),
        ) {
            StudioDrawer(
                state = state,
                tab = tab,
                viewModel = viewModel,
                onPickExportFolder = onPickExportFolder,
                onShowAbout = { showAbout = true },
                modifier = Modifier.fillMaxSize(),
            )
        }
    }

    if (showQueue) {
        PhotoQueueSheet(
            state = state,
            viewModel = viewModel,
            onPickPhotos = onPickPhotos,
            onPickFolder = onPickFolder,
            onDismiss = { showQueue = false },
        )
    }
    if (showAbout) {
        AboutLicenseDialog(state = state, viewModel = viewModel, onDismiss = { showAbout = false })
    }

    if (state.export.active || state.export.summary.isNotEmpty() || state.export.errors.isNotEmpty()) {
        Box(
            modifier = Modifier.fillMaxSize().navigationBarsPadding(),
            contentAlignment = Alignment.BottomCenter,
        ) {
            ExportProgressOverlay(
                state = state,
                viewModel = viewModel,
                onShare = onShare,
                onView = onView,
            )
        }
    }
}

@Composable
private fun StudioToolbar(
    state: StudioUiState,
    viewModel: StudioViewModel,
    onOpenQueue: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(52.dp)
            .background(FilmEdgeColors.Panel)
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // The queue button: a photo icon with the position or an import prompt.
        Row(
            modifier = Modifier
                .heightIn(min = 34.dp)
                .clip(StudioWidgets.ControlShape)
                .background(FilmEdgeColors.PanelRaised)
                .border(1.dp, FilmEdgeColors.Line, StudioWidgets.ControlShape)
                .clickable(onClick = onOpenQueue)
                .padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Default.Photo, contentDescription = "照片队列", Modifier.size(16.dp), tint = FilmEdgeColors.Accent)
            Spacer(Modifier.width(6.dp))
            Text(
                if (state.queue.isEmpty()) {
                    "导入"
                } else {
                    val index = state.queue.indexOfFirst { it.id == state.selectedId }
                    "%02d / %02d".format(index + 1, state.queue.size)
                },
                style = MaterialTheme.typography.labelMedium.merge(TabularNumberStyle),
                color = FilmEdgeColors.Text,
            )
        }

        Spacer(Modifier.weight(1f))

        IconAction(onClick = { viewModel.undo() }, enabled = state.canUndo) {
            Icon(Icons.AutoMirrored.Filled.Undo, contentDescription = "撤回", Modifier.size(18.dp))
        }
        IconAction(onClick = { viewModel.resetCurrentPhoto() }, enabled = state.current != null) {
            Icon(Icons.Default.Restore, contentDescription = "重置", Modifier.size(18.dp))
        }
        Box {
            IconAction(onClick = { viewModel.enterCrop() }, enabled = state.current != null) {
                Icon(Icons.Default.Crop, contentDescription = "构图裁切", Modifier.size(18.dp))
            }
            if (state.cropped) {
                ActiveDot(modifier = Modifier.align(Alignment.TopEnd).padding(6.dp))
            }
        }
        Spacer(Modifier.width(6.dp))
        StudioButton(
            text = "导出",
            onClick = { viewModel.exportCurrent() },
            enabled = state.current != null && !state.export.active,
            kind = StudioButtonKind.Primary,
        )
    }
}

@Composable
private fun StudioStage(
    state: StudioUiState,
    viewModel: StudioViewModel,
    pressing: Boolean,
    onPressingChange: (Boolean) -> Unit,
    onPickPhotos: () -> Unit,
    onPickFolder: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier) {
        // The floating capsule row: the frame/original switch and the busy pill.
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SegmentedChoice(
                options = listOf(false to "边框预览", true to "原图"),
                selected = state.showOriginal,
                onSelect = { viewModel.setShowOriginal(it) },
                modifier = Modifier.width(160.dp),
                enabled = state.current != null,
            )
            Spacer(Modifier.weight(1f))
            if (state.rendering) {
                Row(
                    modifier = Modifier
                        .clip(StudioWidgets.PillShape)
                        .background(FilmEdgeColors.PanelRaised.copy(alpha = 0.85f))
                        .padding(horizontal = 10.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(11.dp),
                        strokeWidth = 1.5.dp,
                        color = FilmEdgeColors.Accent,
                    )
                    Spacer(Modifier.width(6.dp))
                    Text("渲染中", style = MaterialTheme.typography.labelSmall, color = FilmEdgeColors.TextSecondary)
                }
            }
        }

        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(horizontal = 12.dp),
            contentAlignment = Alignment.Center,
        ) {
            when {
                state.initError.isNotEmpty() -> ErrorCard("初始化失败：${state.initError}")
                state.renderError.isNotEmpty() -> ErrorCard("预览失败：${state.renderError}")
                state.current == null -> EmptyStage(onPickPhotos, onPickFolder, viewModel)
                else -> {
                    val showOriginal = state.showOriginal || pressing
                    val bitmap = if (showOriginal) state.originalBitmap else state.previewBitmap
                    if (bitmap != null) {
                        Image(
                            bitmap = bitmap.asImageBitmap(),
                            contentDescription = if (showOriginal) "原图" else "边框预览",
                            contentScale = ContentScale.Fit,
                            modifier = Modifier
                                .fillMaxSize()
                                .pointerInput(Unit) {
                                    detectTapGestures(
                                        onPress = {
                                            onPressingChange(true)
                                            tryAwaitRelease()
                                            onPressingChange(false)
                                        },
                                    )
                                },
                        )
                    }
                    if (!showOriginal) {
                        Text(
                            "按住对比原图",
                            style = MaterialTheme.typography.labelSmall,
                            color = FilmEdgeColors.Subtle,
                            modifier = Modifier.align(Alignment.BottomEnd).padding(6.dp),
                        )
                    }
                }
            }
        }

        // The information strip under the artwork.
        if (state.current != null) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                InfoPill(
                    text = listOf(state.formatLabel, state.stockName).filter { it.isNotEmpty() }.joinToString(" · "),
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (state.outputWidth > 0) {
                    InfoPill(text = "导出 ${state.outputWidth} × ${state.outputHeight}")
                }
                if (state.cropped) {
                    InfoPill(
                        text = "保留 ${(state.retainedFraction * 100).toInt()}%",
                        onClick = { viewModel.enterCrop() },
                    )
                }
            }
        }

        // The film strip of thumbnails, shown once there is more than one photo.
        if (state.queue.size >= 2) {
            val stripState = rememberLazyListState()
            val selectedIndex = state.queue.indexOfFirst { it.id == state.selectedId }
            LaunchedEffect(state.selectedId, state.queue.firstOrNull()?.id) {
                if (selectedIndex >= 0) {
                    val visible = stripState.layoutInfo.visibleItemsInfo.any { it.index == selectedIndex }
                    if (!visible) stripState.animateScrollToItem(selectedIndex)
                }
            }
            LazyRow(
                state = stripState,
                modifier = Modifier.fillMaxWidth().height(60.dp).padding(horizontal = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                itemsIndexed(state.queue, key = { _, photo -> photo.id }) { _, photo ->
                    val selected = photo.id == state.selectedId
                    val thumb = photo.record.thumbnail
                    Box(
                        modifier = Modifier
                            .size(width = 64.dp, height = 48.dp)
                            .clip(StudioWidgets.ControlShape)
                            .background(FilmEdgeColors.InputBg)
                            .border(
                                if (selected) 2.dp else 1.dp,
                                if (selected) FilmEdgeColors.Accent else FilmEdgeColors.Line,
                                StudioWidgets.ControlShape,
                            )
                            .clickable { viewModel.selectPhoto(photo.id) },
                        contentAlignment = Alignment.Center,
                    ) {
                        if (thumb != null) {
                            Image(
                                bitmap = thumb.asImageBitmap(),
                                contentDescription = photo.record.name,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize(),
                            )
                        }
                    }
                }
                item {
                    Box(
                        modifier = Modifier
                            .size(width = 48.dp, height = 48.dp)
                            .clip(StudioWidgets.ControlShape)
                            .border(1.dp, FilmEdgeColors.Line, StudioWidgets.ControlShape)
                            .clickable(onClick = onPickPhotos),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(Icons.Default.Add, contentDescription = "导入照片", Modifier.size(18.dp), tint = FilmEdgeColors.TextSecondary)
                    }
                }
            }
            Spacer(Modifier.height(6.dp))
        }
    }
}

@Composable
private fun EmptyStage(
    onPickPhotos: () -> Unit,
    onPickFolder: () -> Unit,
    viewModel: StudioViewModel,
) {
    Column(
        modifier = Modifier.padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("导入照片开始冲印", style = MaterialTheme.typography.titleMedium, color = FilmEdgeColors.Text)
        Spacer(Modifier.height(6.dp))
        Text(
            "支持 JPEG、PNG、HEIC 与 WebP，全部在本机渲染",
            style = MaterialTheme.typography.bodySmall,
            color = FilmEdgeColors.Muted,
        )
        Spacer(Modifier.height(18.dp))
        StudioButton(
            text = "导入照片",
            onClick = onPickPhotos,
            kind = StudioButtonKind.Primary,
            leading = { Icon(Icons.Default.Photo, contentDescription = null, Modifier.size(16.dp)) },
        )
        Spacer(Modifier.height(8.dp))
        StudioButton(
            text = "导入文件夹",
            onClick = onPickFolder,
            leading = { Icon(Icons.Default.Folder, contentDescription = null, Modifier.size(16.dp)) },
        )
        Spacer(Modifier.height(8.dp))
        StudioButton(text = "载入演示样张", onClick = { viewModel.loadDemoPhoto() }, kind = StudioButtonKind.Quiet)
    }
}

@Composable
private fun TabStrip(selected: StudioTab, onSelect: (StudioTab) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(FilmEdgeColors.Panel)
            .padding(horizontal = 8.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        StudioTab.entries.forEach { item ->
            val active = item == selected
            Column(
                modifier = Modifier
                    .weight(1f)
                    .clip(StudioWidgets.ControlShape)
                    .clickable { onSelect(item) }
                    .padding(vertical = 6.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    item.label,
                    style = MaterialTheme.typography.labelMedium,
                    color = if (active) FilmEdgeColors.Accent else FilmEdgeColors.Muted,
                    maxLines = 1,
                )
                Spacer(Modifier.height(4.dp))
                Box(
                    modifier = Modifier
                        .width(20.dp)
                        .height(2.dp)
                        .clip(StudioWidgets.PillShape)
                        .background(if (active) FilmEdgeColors.Accent else Color.Transparent),
                )
            }
        }
    }
}

@Composable
private fun NoticePill(
    text: String,
    isError: Boolean,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .padding(horizontal = 16.dp)
            .clip(StudioWidgets.PanelShape)
            .background(if (isError) FilmEdgeColors.ErrorSurface else FilmEdgeColors.PanelRaised)
            .border(
                1.dp,
                if (isError) FilmEdgeColors.Error.copy(alpha = 0.6f) else FilmEdgeColors.Line,
                StudioWidgets.PanelShape,
            )
            .clickable(onClick = onDismiss)
            .padding(horizontal = 14.dp, vertical = 10.dp),
    ) {
        Text(
            text,
            style = MaterialTheme.typography.labelMedium,
            color = if (isError) FilmEdgeColors.Error else FilmEdgeColors.Text,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
