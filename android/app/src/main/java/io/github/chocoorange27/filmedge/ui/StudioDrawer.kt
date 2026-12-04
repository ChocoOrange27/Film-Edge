package io.github.chocoorange27.filmedge.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.outlined.Bookmark
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.chocoorange27.filmedge.core.FilmFormat
import io.github.chocoorange27.filmedge.core.FilmStock
import io.github.chocoorange27.filmedge.data.ExportDestinationMode
import io.github.chocoorange27.filmedge.ui.theme.FilmEdgeColors
import io.github.chocoorange27.filmedge.ui.theme.TabularNumberStyle

/** The six drawers of the darkroom control panel. */
enum class StudioTab(val label: String) {
    Recipe("配方"),
    Stock("胶卷"),
    Format("画幅"),
    Detail("细节"),
    Date("日期"),
    Export("导出"),
}

/** Which formats carry a date back, exactly as `Marks.dateMarks` decides. */
private val DATE_FORMATS = setOf("135", "135_half", "120_645")

/** The `gate` option values from `FilmSettingsRules.options`. */
private val GATE_OPTIONS = listOf(
    "auto" to "自动",
    "square" to "方形",
    "rounded" to "圆角",
    "eared" to "耳形",
    "kicked" to "切角",
    "shouldered" to "肩形",
)

/** The `holes` option values. */
private val HOLE_OPTIONS = listOf("white" to "暖白", "black" to "黑色", "transparent" to "透明")

/** The `perforation` option values. */
private val PERFORATION_OPTIONS = listOf("auto" to "自动", "none" to "无齿孔", "ks65" to "65mm 齿孔")

/** The `orientation` option values. */
private val ORIENTATION_OPTIONS = listOf("auto" to "自动", "landscape" to "横幅", "portrait" to "竖幅")

/** The `dateStyle` option values. */
private val DATE_STYLE_OPTIONS = listOf("lcd" to "LCD 七段", "dots" to "点阵", "data" to "拍摄数据")

/** The `datePlacement` option values. */
private val DATE_PLACEMENT_OPTIONS = listOf("frame" to "画面内", "between" to "帧间")

/** The `dateCorner` option values. */
private val DATE_CORNER_OPTIONS = listOf("br" to "右下", "bl" to "左下", "tr" to "右上", "tl" to "左上")

/** The `longEdge` presets; 0 means the full native resolution. */
private val LONG_EDGE_OPTIONS = listOf(0 to "原分辨率", 2048 to "2048", 3000 to "3000", 4096 to "4096")

/** The brand filters above the stock list. */
private val BRAND_FILTERS = listOf("全部", "Kodak", "Fujifilm", "Ilford", "CineStill")

@Composable
fun StudioDrawer(
    state: StudioUiState,
    tab: StudioTab,
    viewModel: StudioViewModel,
    onPickExportFolder: () -> Unit,
    onShowAbout: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier) {
        when (tab) {
            StudioTab.Recipe -> RecipeTab(state, viewModel)
            StudioTab.Stock -> StockTab(state, viewModel)
            StudioTab.Format -> FormatTab(state, viewModel)
            StudioTab.Detail -> DetailTab(state, viewModel)
            StudioTab.Date -> DateTab(state, viewModel)
            StudioTab.Export -> ExportTab(state, viewModel, onPickExportFolder, onShowAbout)
        }
    }
}

// ------------------------------------------------------------------- recipe

@Composable
private fun RecipeTab(state: StudioUiState, viewModel: StudioViewModel) {
    var showDialog by rememberSaveable { mutableStateOf(false) }
    var name by rememberSaveable { mutableStateOf("") }
    val hasPhoto = state.current != null

    Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
        StudioButton(
            text = "保存当前为配方",
            onClick = {
                name = viewModel.defaultRecipeName()
                showDialog = true
            },
            enabled = hasPhoto,
            modifier = Modifier.fillMaxWidth(),
            leading = { Icon(Icons.Outlined.Bookmark, contentDescription = null, Modifier.size(16.dp)) },
        )
        Spacer(Modifier.height(8.dp))
        StudioButton(
            text = "应用样式到全部",
            onClick = { viewModel.applyStyleToAll() },
            enabled = hasPhoto && state.queue.size > 1,
            modifier = Modifier.fillMaxWidth(),
        )
        Hint("保留每张照片各自的构图与帧号种子")
        Spacer(Modifier.height(14.dp))

        SectionLabel("已保存配方", "${state.recipes.size} / ${StudioViewModel.MAX_RECIPES}")
        if (state.recipes.isEmpty()) {
            Hint("还没有配方。保存后可一键套用同一套边框与胶卷。")
        } else {
            state.recipes.forEach { recipe ->
                val active = recipe.id == state.activeRecipeId
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 3.dp)
                        .clip(StudioWidgets.ControlShape)
                        .background(if (active) FilmEdgeColors.SelectedCard else FilmEdgeColors.InputBg)
                        .border(
                            1.dp,
                            if (active) FilmEdgeColors.BorderActive else FilmEdgeColors.LineSoft,
                            StudioWidgets.ControlShape,
                        )
                        .clickable(enabled = hasPhoto) { viewModel.applyRecipe(recipe.id) }
                        .padding(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        recipe.name,
                        style = MaterialTheme.typography.labelMedium,
                        color = if (active) FilmEdgeColors.Text else FilmEdgeColors.TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    IconAction(onClick = { viewModel.deleteRecipe(recipe.id) }) {
                        Icon(Icons.Default.Delete, contentDescription = "删除配方", Modifier.size(16.dp))
                    }
                }
            }
        }
    }

    if (showDialog) {
        AlertDialog(
            onDismissRequest = { showDialog = false },
            containerColor = FilmEdgeColors.PanelRaised,
            title = { Text("保存配方", color = FilmEdgeColors.Text) },
            text = {
                StudioTextField(
                    value = name,
                    onValueChange = { name = it.take(40) },
                    label = "配方名称",
                )
            },
            confirmButton = {
                StudioButton(
                    text = "保存",
                    onClick = {
                        viewModel.saveRecipe(name)
                        showDialog = false
                    },
                    enabled = name.isNotBlank(),
                    kind = StudioButtonKind.Primary,
                )
            },
            dismissButton = {
                StudioButton(text = "取消", onClick = { showDialog = false }, kind = StudioButtonKind.Quiet)
            },
        )
    }
}

// -------------------------------------------------------------------- stock

@Composable
private fun StockTab(state: StudioUiState, viewModel: StudioViewModel) {
    val catalog = state.catalog ?: return
    val settings = state.current?.settings ?: return
    var brand by rememberSaveable { mutableStateOf(BRAND_FILTERS.first()) }
    val filtered = remember(catalog, brand) {
        if (brand == BRAND_FILTERS.first()) {
            catalog.stocks
        } else {
            val prefix = brand.lowercase()
            catalog.stocks.filter {
                it.name.startsWith(brand, ignoreCase = true) ||
                    it.id.startsWith(prefix) ||
                    (prefix == "fujifilm" && it.name.startsWith("Fuji", ignoreCase = true))
            }
        }
    }

    Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
        catalog.stock(settings.stockId)?.let { StockCard(it) }
        Spacer(Modifier.height(10.dp))

        Row(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        ) {
            BRAND_FILTERS.forEach { option ->
                StudioChip(
                    label = option,
                    selected = brand == option,
                    onClick = { brand = option },
                )
            }
        }
        Spacer(Modifier.height(10.dp))

        filtered.forEach { item ->
            StockRow(item, item.id == settings.stockId) {
                viewModel.updateCurrentSettings { it.copy(stockId = item.id) }
            }
        }
    }
}

@Composable
private fun StockCard(stock: FilmStock) {
    DarkPanel(modifier = Modifier.fillMaxWidth()) {
        Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .width(6.dp)
                    .height(34.dp)
                    .clip(StudioWidgets.ControlShape)
                    .background(parseSwatch(stock.swatch)),
            )
            Spacer(Modifier.width(11.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    stock.name,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    buildString {
                        append(stockKindLabel(stock.kind))
                        if (stock.iso > 0) append(" · ISO ${stock.iso}")
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = FilmEdgeColors.Muted,
                )
            }
        }
    }
}

@Composable
private fun StockRow(stock: FilmStock, selected: Boolean, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp)
            .clip(StudioWidgets.ControlShape)
            .background(if (selected) FilmEdgeColors.SelectedCard else Color.Transparent)
            .border(
                1.dp,
                if (selected) FilmEdgeColors.BorderActive else Color.Transparent,
                StudioWidgets.ControlShape,
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(12.dp)
                .clip(StudioWidgets.PillShape)
                .background(parseSwatch(stock.swatch)),
        )
        Spacer(Modifier.width(10.dp))
        Text(
            stock.shortName.ifBlank { stock.name },
            style = MaterialTheme.typography.labelMedium,
            color = if (selected) FilmEdgeColors.Text else FilmEdgeColors.TextSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (stock.iso > 0) {
            Text(
                "ISO ${stock.iso}",
                style = MaterialTheme.typography.labelSmall.merge(TabularNumberStyle),
                color = FilmEdgeColors.Muted,
            )
        }
    }
}

// ------------------------------------------------------------------- format

@Composable
private fun FormatTab(state: StudioUiState, viewModel: StudioViewModel) {
    val catalog = state.catalog ?: return
    val settings = state.current?.settings ?: return
    val format = catalog.format(settings.format)
    val group = format?.group.orEmpty()
    val filedDisabled = settings.format == "135_sprocket" || group == "cine"

    Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
        listOf(
            "135" to "135 胶片",
            "120" to "120 中画幅",
            "cine" to "电影画幅",
        ).forEach { (groupId, label) ->
            SectionLabel(label)
            catalog.formats.filter { it.group == groupId }.chunked(2).forEach { pair ->
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                    pair.forEach { item ->
                        Box(modifier = Modifier.weight(1f)) {
                            FormatTile(item, item.id == settings.format) {
                                viewModel.updateCurrentSettings { it.copy(format = item.id) }
                            }
                        }
                    }
                    if (pair.size == 1) Spacer(Modifier.weight(1f))
                }
                Spacer(Modifier.height(6.dp))
            }
            Spacer(Modifier.height(8.dp))
        }

        SectionLabel("视图模式")
        SegmentedChoice(
            options = listOf("strip" to "完整片边", "filed" to "窄片边"),
            selected = settings.view,
            onSelect = { value -> viewModel.updateCurrentSettings { it.copy(view = value) } },
            enabled = !filedDisabled,
        )
        if (filedDisabled) Hint("全片宽与电影画幅只提供完整片边")
        Spacer(Modifier.height(12.dp))

        SectionLabel("片门形状")
        GATE_OPTIONS.chunked(3).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                row.forEach { (value, label) ->
                    StudioChip(
                        label = label,
                        selected = settings.gate == value,
                        onClick = { viewModel.updateCurrentSettings { it.copy(gate = value) } },
                        modifier = Modifier.weight(1f),
                    )
                }
                repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
            }
            Spacer(Modifier.height(6.dp))
        }
        Spacer(Modifier.height(8.dp))

        SectionLabel("齿孔底色")
        SegmentedChoice(
            options = HOLE_OPTIONS,
            selected = settings.holes,
            onSelect = { value -> viewModel.updateCurrentSettings { it.copy(holes = value) } },
        )
        if (format != null && !format.perforated && settings.perforation != "ks65") {
            Hint("当前画幅没有齿孔，此设置不会改变画面")
        }
        Spacer(Modifier.height(12.dp))

        if (group == "120") {
            SectionLabel("120 齿孔")
            SegmentedChoice(
                options = PERFORATION_OPTIONS,
                selected = settings.perforation,
                onSelect = { value -> viewModel.updateCurrentSettings { it.copy(perforation = value) } },
            )
            Spacer(Modifier.height(12.dp))
        }

        SectionLabel("画面方向")
        SegmentedChoice(
            options = ORIENTATION_OPTIONS,
            selected = settings.orientation,
            onSelect = { value -> viewModel.updateCurrentSettings { it.copy(orientation = value) } },
        )
        Spacer(Modifier.height(8.dp))
        StudioButton(
            text = "旋转 90°（当前 ${settings.rotation * 90}°）",
            onClick = { viewModel.rotate90() },
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun FormatTile(format: FilmFormat, selected: Boolean, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .heightIn(min = 40.dp)
            .clip(StudioWidgets.ControlShape)
            .background(if (selected) FilmEdgeColors.SelectedCard else FilmEdgeColors.InputBg)
            .border(
                1.dp,
                if (selected) FilmEdgeColors.BorderActive else FilmEdgeColors.Line,
                StudioWidgets.ControlShape,
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        Text(
            format.label,
            style = MaterialTheme.typography.labelSmall,
            color = if (selected) FilmEdgeColors.Text else FilmEdgeColors.TextSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

// ------------------------------------------------------------------- detail

@Composable
private fun DetailTab(state: StudioUiState, viewModel: StudioViewModel) {
    val settings = state.current?.settings ?: return
    var advanced by rememberSaveable { mutableStateOf(false) }

    Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
        SectionLabel("帧号")
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            IconAction(onClick = { viewModel.stepFrameNumber(-1) }) {
                Icon(Icons.Default.Remove, contentDescription = "上一帧", Modifier.size(18.dp))
            }
            Text(
                "${settings.frameNumber}",
                style = MaterialTheme.typography.titleMedium.merge(TabularNumberStyle),
                color = FilmEdgeColors.Text,
                textAlign = TextAlign.Center,
                modifier = Modifier.weight(1f),
            )
            IconAction(onClick = { viewModel.stepFrameNumber(1) }) {
                Icon(Icons.Default.Add, contentDescription = "下一帧", Modifier.size(18.dp))
            }
            Spacer(Modifier.width(8.dp))
            StudioButton(text = "换一格", onClick = { viewModel.randomizeFrameSeed() })
        }
        Spacer(Modifier.height(12.dp))

        StudioSwitchRow(
            label = "原厂片边印字",
            checked = settings.showText,
            onCheckedChange = { value -> viewModel.updateCurrentSettings { it.copy(showText = value) } },
        )

        SectionLabel("自定义片边文字", "${settings.edgeText.length} / 80")
        StudioTextField(
            value = settings.edgeText,
            onValueChange = { text ->
                viewModel.updateCurrentSettings { it.copy(edgeText = text.take(80)) }
            },
            label = "留空则使用胶卷原厂印字",
            trailing = if (settings.edgeText.isNotEmpty()) {
                {
                    IconAction(onClick = { viewModel.updateCurrentSettings { it.copy(edgeText = "") } }) {
                        Icon(Icons.Default.Close, contentDescription = "清空", Modifier.size(15.dp))
                    }
                }
            } else {
                null
            },
        )
        Spacer(Modifier.height(8.dp))

        StudioSlider(
            label = "片边文字亮度",
            value = settings.edgeBrightness.toFloat(),
            range = 0.2f..3f,
            valueText = "%.2f×".format(settings.edgeBrightness),
            onStart = { viewModel.beginSliderAdjust() },
            onValueChange = { value ->
                viewModel.adjustCurrentSetting { it.copy(edgeBrightness = value.toDouble()) }
            },
            onStop = { viewModel.endSliderAdjust() },
        )

        Spacer(Modifier.height(8.dp))
        StudioButton(
            text = if (advanced) "收起片基与扫描质感" else "展开片基与扫描质感",
            onClick = { advanced = !advanced },
            kind = StudioButtonKind.Quiet,
            modifier = Modifier.fillMaxWidth(),
        )
        if (advanced) {
            StudioSlider(
                label = "片边雾化",
                value = settings.fog.toFloat(),
                range = 0f..4f,
                valueText = "%.2f".format(settings.fog),
                onStart = { viewModel.beginSliderAdjust() },
                onValueChange = { value -> viewModel.adjustCurrentSetting { it.copy(fog = value.toDouble()) } },
                onStop = { viewModel.endSliderAdjust() },
            )
            StudioSlider(
                label = "漏光强度",
                value = settings.leaks.toFloat(),
                range = 0f..4f,
                valueText = "%.2f".format(settings.leaks),
                onStart = { viewModel.beginSliderAdjust() },
                onValueChange = { value -> viewModel.adjustCurrentSetting { it.copy(leaks = value.toDouble()) } },
                onStop = { viewModel.endSliderAdjust() },
            )
            SectionLabel("相机种子", "${settings.cameraSeed}")
            StudioButton(
                text = "随机相机种子",
                onClick = {
                    val seed = java.security.SecureRandom().nextInt() and 0x7fffffff
                    viewModel.updateCurrentSettings { it.copy(cameraSeed = seed) }
                },
                modifier = Modifier.fillMaxWidth(),
            )
        }

        Spacer(Modifier.height(8.dp))
        StudioSwitchRow(
            label = "快速调参预览",
            checked = state.quickPreview,
            onCheckedChange = { viewModel.setQuickPreview(it) },
            supporting = "拖动滑块时以 800 px 实时响应，松手后自动精渲 1600 px",
        )
    }
}

// --------------------------------------------------------------------- date

@Composable
private fun DateTab(state: StudioUiState, viewModel: StudioViewModel) {
    val settings = state.current?.settings ?: return
    val supported = settings.format in DATE_FORMATS

    Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
        if (!supported) {
            ErrorCard("日期后背仅支持 135、半格与 6×4.5 画幅。请先在「画幅」中切换。")
            return@Column
        }
        StudioSwitchRow(
            label = "日期后背",
            checked = settings.dateEnabled,
            onCheckedChange = { value -> viewModel.updateCurrentSettings { it.copy(dateEnabled = value) } },
        )
        if (!settings.dateEnabled) {
            Hint("开启后可在画面内或帧间印上日期")
            return@Column
        }

        SectionLabel("日期文字")
        StudioTextField(
            value = settings.dateText,
            onValueChange = { text ->
                viewModel.updateCurrentSettings { it.copy(dateText = text.take(48)) }
            },
            label = "留空则不印日期",
        )
        Spacer(Modifier.height(10.dp))

        SectionLabel("字模风格")
        SegmentedChoice(
            options = DATE_STYLE_OPTIONS,
            selected = settings.dateStyle,
            onSelect = { value -> viewModel.updateCurrentSettings { it.copy(dateStyle = value) } },
        )
        Spacer(Modifier.height(10.dp))

        // The desktop disables the placement and corner when the engine ignores
        // them: 120_645 always prints under the gate, and "data" always prints
        // between frames.
        val placementLocked = settings.format == "120_645" || settings.dateStyle == "data"
        SectionLabel("位置")
        SegmentedChoice(
            options = DATE_PLACEMENT_OPTIONS,
            selected = settings.datePlacement,
            onSelect = { value -> viewModel.updateCurrentSettings { it.copy(datePlacement = value) } },
            enabled = !placementLocked,
        )
        Spacer(Modifier.height(10.dp))

        val cornerLocked = placementLocked || settings.datePlacement == "between"
        SectionLabel("角落")
        SegmentedChoice(
            options = DATE_CORNER_OPTIONS,
            selected = settings.dateCorner,
            onSelect = { value -> viewModel.updateCurrentSettings { it.copy(dateCorner = value) } },
            enabled = !cornerLocked,
        )
        if (placementLocked) {
            Hint(
                if (settings.format == "120_645") "6×4.5 的日期印在片边，沿胶片排列"
                else "拍摄数据样式固定印在帧间",
            )
        }
        Spacer(Modifier.height(10.dp))

        StudioSlider(
            label = "日期尺寸",
            value = settings.dateSize.toFloat(),
            range = 0.4f..3f,
            valueText = "%.2f×".format(settings.dateSize),
            onStart = { viewModel.beginSliderAdjust() },
            onValueChange = { value -> viewModel.adjustCurrentSetting { it.copy(dateSize = value.toDouble()) } },
            onStop = { viewModel.endSliderAdjust() },
        )
        StudioSlider(
            label = "日期亮度",
            value = settings.dateBrightness.toFloat(),
            range = 0.2f..3f,
            valueText = "%.2f×".format(settings.dateBrightness),
            onStart = { viewModel.beginSliderAdjust() },
            onValueChange = { value ->
                viewModel.adjustCurrentSetting { it.copy(dateBrightness = value.toDouble()) }
            },
            onStop = { viewModel.endSliderAdjust() },
        )
    }
}

// ------------------------------------------------------------------- export

@Composable
private fun ExportTab(
    state: StudioUiState,
    viewModel: StudioViewModel,
    onPickExportFolder: () -> Unit,
    onShowAbout: () -> Unit,
) {
    val settings = state.current?.settings ?: return
    val isJpeg = settings.exportFormat == "jpeg"

    Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
        SectionLabel("格式")
        SegmentedChoice(
            options = listOf("jpeg" to "JPEG", "png" to "PNG"),
            selected = settings.exportFormat,
            onSelect = { value -> viewModel.updateCurrentSettings { it.copy(exportFormat = value) } },
        )
        if (isJpeg && settings.holes == "transparent") {
            Hint("JPEG 不支持透明通道，导出时齿孔将自动使用暖白底")
        }
        Spacer(Modifier.height(10.dp))

        SectionLabel("最长边")
        SegmentedChoice(
            options = LONG_EDGE_OPTIONS,
            selected = settings.longEdge,
            onSelect = { value -> viewModel.updateCurrentSettings { it.copy(longEdge = value) } },
        )
        Spacer(Modifier.height(10.dp))

        if (isJpeg) {
            StudioSlider(
                label = "JPEG 质量",
                value = settings.quality.toFloat(),
                range = 40f..100f,
                valueText = "${settings.quality}%",
                onStart = { viewModel.beginSliderAdjust() },
                onValueChange = { value ->
                    viewModel.adjustCurrentSetting { it.copy(quality = value.toInt()) }
                },
                onStop = { viewModel.endSliderAdjust() },
            )
        }

        SectionLabel("文件名后缀")
        StudioTextField(
            value = settings.exportSuffix,
            onValueChange = { text ->
                viewModel.updateCurrentSettings { it.copy(exportSuffix = text.take(40)) }
            },
            label = "_film-edge",
        )
        Spacer(Modifier.height(8.dp))

        StudioSwitchRow(
            label = "批量导出帧号自动递增",
            checked = settings.autoNumber,
            onCheckedChange = { value -> viewModel.updateCurrentSettings { it.copy(autoNumber = value) } },
        )

        SectionLabel("保存位置")
        SegmentedChoice(
            options = listOf(
                ExportDestinationMode.GALLERY to "系统相册",
                ExportDestinationMode.CUSTOM_SAF to "自定义文件夹",
            ),
            selected = state.exportMode,
            onSelect = { viewModel.setExportTarget(it) },
        )
        Spacer(Modifier.height(6.dp))
        val destinationText = when (state.exportMode) {
            ExportDestinationMode.GALLERY -> "系统相册：Pictures/Film Edge"
            ExportDestinationMode.CUSTOM_SAF ->
                state.exportTreeLabel?.let { "已选目录：$it" } ?: "尚未选择文件夹，请点击右侧选择"
        }
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Text(
                destinationText,
                style = MaterialTheme.typography.bodySmall,
                color = FilmEdgeColors.Muted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            StudioButton(text = "选择/更改", onClick = onPickExportFolder, kind = StudioButtonKind.Quiet)
        }
        Spacer(Modifier.height(12.dp))

        StudioButton(
            text = "导出当前照片",
            onClick = { viewModel.exportCurrent() },
            enabled = !state.export.active,
            kind = StudioButtonKind.Primary,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(6.dp))
        StudioButton(
            text = "批量导出全部（${state.queue.size} 张）",
            onClick = { viewModel.exportAll() },
            enabled = !state.export.active && state.queue.size > 1,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(10.dp))

        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Text(
                engineLabel(state),
                style = MaterialTheme.typography.bodySmall,
                color = FilmEdgeColors.Muted,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            StudioButton(text = "关于与开源许可", onClick = onShowAbout, kind = StudioButtonKind.Quiet)
        }
    }
}

/** The engine line under the export actions. */
private fun engineLabel(state: StudioUiState): String {
    val base = when {
        state.backend.contains("vulkan") ->
            "Vulkan 加速" + if (state.gpuName.isNotBlank()) " · ${state.gpuName}" else ""
        state.backend.contains("cpu") -> "CPU 多线程回退"
        else -> "渲染引擎准备中"
    }
    return if (state.vulkanError.isNotBlank()) "$base（${state.vulkanError.take(40)}）" else base
}

// -------------------------------------------------------------------- shared

/** A darkroom text field; the label doubles as the placeholder. */
@Composable
fun StudioTextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    keyboardType: KeyboardType = KeyboardType.Text,
    trailing: (@Composable () -> Unit)? = null,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        singleLine = true,
        modifier = modifier.fillMaxWidth(),
        textStyle = MaterialTheme.typography.labelMedium,
        placeholder = {
            Text(label, style = MaterialTheme.typography.labelSmall, color = FilmEdgeColors.Subtle)
        },
        trailingIcon = trailing,
        keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
        colors = OutlinedTextFieldDefaults.colors(
            focusedTextColor = FilmEdgeColors.Text,
            unfocusedTextColor = FilmEdgeColors.Text,
            focusedBorderColor = FilmEdgeColors.Accent,
            unfocusedBorderColor = FilmEdgeColors.Line,
            cursorColor = FilmEdgeColors.Accent,
            focusedContainerColor = FilmEdgeColors.InputBg,
            unfocusedContainerColor = FilmEdgeColors.InputBg,
        ),
    )
}

/** Parses a `#rrggbb` swatch, falling back to the accent colour. */
fun parseSwatch(hex: String): Color =
    runCatching { Color(android.graphics.Color.parseColor(hex)) }.getOrDefault(FilmEdgeColors.Accent)

/** The Chinese label for a stock's `kind`. */
fun stockKindLabel(kind: String): String = when (kind) {
    "colour negative" -> "彩色负片"
    "b&w negative" -> "黑白负片"
    "slide (positive)" -> "反转片"
    "cine negative" -> "电影卷"
    else -> kind
}
