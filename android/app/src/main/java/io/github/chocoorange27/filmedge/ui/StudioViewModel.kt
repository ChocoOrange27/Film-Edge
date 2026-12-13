package io.github.chocoorange27.filmedge.ui

import android.app.Application
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.github.chocoorange27.filmedge.NativeRenderer
import io.github.chocoorange27.filmedge.core.BatchExporter
import io.github.chocoorange27.filmedge.core.BatchJob
import io.github.chocoorange27.filmedge.core.Catalog
import io.github.chocoorange27.filmedge.core.CropSettings
import io.github.chocoorange27.filmedge.core.FilmLayout
import io.github.chocoorange27.filmedge.core.FilmLayoutEngine
import io.github.chocoorange27.filmedge.core.FilmSettings
import io.github.chocoorange27.filmedge.core.FilmSettingsInput
import io.github.chocoorange27.filmedge.core.FilmSettingsRules
import io.github.chocoorange27.filmedge.core.Glyphs
import io.github.chocoorange27.filmedge.core.ImageSize
import io.github.chocoorange27.filmedge.core.Marks
import io.github.chocoorange27.filmedge.core.MaterialParams
import io.github.chocoorange27.filmedge.core.Scene
import io.github.chocoorange27.filmedge.core.toInput
import io.github.chocoorange27.filmedge.data.AppPreferences
import io.github.chocoorange27.filmedge.data.AssetExtractor
import io.github.chocoorange27.filmedge.data.ExportDestinationMode
import io.github.chocoorange27.filmedge.data.ExportedPhoto
import io.github.chocoorange27.filmedge.data.FilmRecipe
import io.github.chocoorange27.filmedge.data.PhotoImporter
import io.github.chocoorange27.filmedge.data.PhotoExporter
import io.github.chocoorange27.filmedge.data.PhotoRecord
import io.github.chocoorange27.filmedge.data.PreferencesStore
import io.github.chocoorange27.filmedge.data.PreviewScheduler
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

/** One photo in the queue, with its own settings and undo stack. */
data class StudioPhoto(
    val record: PhotoRecord,
    val settings: FilmSettings,
    val undo: List<FilmSettings> = emptyList(),
) {
    val id: String get() = record.id
    val isDemo: Boolean get() = record.isDemo
    val canUndo: Boolean get() = undo.isNotEmpty()
}

/** Progress of a single or batch export. */
data class ExportProgressState(
    val active: Boolean = false,
    val currentName: String = "",
    val done: Int = 0,
    val total: Int = 0,
    val cancelling: Boolean = false,
    val lastExported: ExportedPhoto? = null,
    val errors: List<String> = emptyList(),
    val summary: String = "",
)

/** The whole studio screen's immutable state. */
data class StudioUiState(
    val ready: Boolean = false,
    val initError: String = "",
    val catalog: Catalog? = null,
    val backend: String = "",
    val gpuName: String = "",
    val vulkanError: String = "",
    val queue: List<StudioPhoto> = emptyList(),
    val selectedId: String? = null,
    val defaults: FilmSettings = FilmSettingsRules.defaults,
    val recipes: List<FilmRecipe> = emptyList(),
    val activeRecipeId: String = "",
    val quickPreview: Boolean = false,
    val exportMode: ExportDestinationMode = ExportDestinationMode.GALLERY,
    val exportTreeUri: String? = null,
    val exportTreeLabel: String? = null,
    val showOriginal: Boolean = false,
    val originalBitmap: Bitmap? = null,
    val previewBitmap: Bitmap? = null,
    val scene: Scene? = null,
    val outputWidth: Int = 0,
    val outputHeight: Int = 0,
    val retainedFraction: Double = 1.0,
    val cropped: Boolean = false,
    val formatLabel: String = "",
    val stockName: String = "",
    val rendering: Boolean = false,
    val renderError: String = "",
    val cropDraft: StudioStateLogic.CropDraft? = null,
    val export: ExportProgressState = ExportProgressState(),
    val notice: String = "",
    val noticeIsError: Boolean = false,
    val licenseTexts: Map<String, String> = emptyMap(),
) {
    val current: StudioPhoto? get() = queue.firstOrNull { it.id == selectedId }
    val canUndo: Boolean get() = current?.canUndo == true
    val cropMode: Boolean get() = cropDraft != null
}

/**
 * Owns the studio's state, the preview pipeline and the export queue.
 *
 * The pure rules live in [StudioStateLogic] so they can be tested on the JVM;
 * this class wires them to the Android data layer and the native renderer.
 */
class StudioViewModel(application: Application) : AndroidViewModel(application) {

    private val _state = MutableStateFlow(StudioUiState())
    val state: StateFlow<StudioUiState> = _state.asStateFlow()

    private var catalog: Catalog? = null
    private var marks: Marks? = null
    private var preferences: PreferencesStore? = null
    private var importer: PhotoImporter? = null
    private var exporter: PhotoExporter? = null
    private var nativeRenderer: NativeRenderer? = null
    private var scheduler: PreviewScheduler? = null
    private var batch: BatchExporter<PhotoRecord, ExportedPhoto>? = null

    private val stateMutex = Mutex()
    private val renderMutex = Mutex()
    private var exportJob: Job? = null
    private var sliderUndoTaken = false
    private var initJob: Job? = null

    init {
        initJob = viewModelScope.launch { initialise() }
    }

    // ------------------------------------------------------------- lifecycle

    private suspend fun initialise() = withContext(Dispatchers.IO) {
        try {
            val context = getApplication<Application>()
            val cat = AssetExtractor.loadCatalog(context)
            val measurer = AssetExtractor.loadFontMeasurer(context)
            val glyphs = Glyphs(cat.faces)
            catalog = cat
            marks = Marks(cat, glyphs, measurer)
            preferences = PreferencesStore(File(context.filesDir, "preferences.json"), cat)
            importer = PhotoImporter(context)
            exporter = PhotoExporter(context)
            val renderer = NativeRenderer(context.assets, context.filesDir)
            nativeRenderer = renderer
            val initResult = runCatching { renderer.init() }.getOrNull()
            val prefs = preferences!!.snapshot()
            batch = BatchExporter(exportImage = { record, settings, _ -> exportOne(record, settings) }, parallel = 1)
            _state.update {
                it.copy(
                    catalog = cat,
                    defaults = prefs.settings,
                    recipes = prefs.presets,
                    quickPreview = prefs.quickPreview,
                    exportMode = prefs.exportMode,
                    exportTreeUri = prefs.customTreeUri,
                    exportTreeLabel = prefs.customTreeLabel,
                    backend = initResult?.backend.orEmpty(),
                    gpuName = initResult?.gpu.orEmpty(),
                    vulkanError = initResult?.vulkanError.orEmpty(),
                )
            }
            scheduler = PreviewScheduler(viewModelScope) { quick, isCurrent ->
                renderPreview(quick, isCurrent)
            }
            loadDemoPhotoInternal()
            _state.update { it.copy(ready = true) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            _state.update { it.copy(initError = e.message ?: "初始化失败") }
        }
    }

    override fun onCleared() {
        scheduler?.cancel()
        exportJob?.cancel()
        runCatching { nativeRenderer?.dispose() }
        super.onCleared()
    }

    // ------------------------------------------------------------ queue ops

    fun loadDemoPhoto() {
        viewModelScope.launch {
            initJob?.join()
            loadDemoPhotoInternal()
        }
    }

    private suspend fun loadDemoPhotoInternal() {
        val imp = importer ?: return
        runCatching { imp.loadDemoPhoto() }
            .onSuccess { record ->
                stateMutex.withLock {
                    val existing = _state.value.queue.firstOrNull { it.id == record.id }
                    if (existing != null) {
                        _state.update { it.copy(selectedId = existing.id) }
                    } else {
                        val settings = _state.value.defaults
                        _state.update {
                            it.copy(
                                queue = it.queue + StudioPhoto(record, settings),
                                selectedId = record.id,
                            )
                        }
                    }
                }
                schedulePreview(0L)
            }
            .onFailure { notify("演示样张载入失败：${it.message}", true) }
    }

    fun importPhotos(uris: List<Uri>, copyToCache: Boolean = false) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            initJob?.join()
            val imp = importer ?: return@launch
            val (records, errors) = runCatching { imp.importUris(uris, copyToCache) }
                .getOrElse { emptyList<PhotoRecord>() to listOf(it.message ?: "导入失败") }
            addImported(records, errors)
        }
    }

    fun importFolder(treeUri: Uri) {
        viewModelScope.launch {
            initJob?.join()
            val imp = importer ?: return@launch
            val (records, errors) = runCatching { imp.importFolder(treeUri) }
                .getOrElse { emptyList<PhotoRecord>() to listOf(it.message ?: "导入失败") }
            if (records.isEmpty() && errors.isEmpty()) {
                notify("未选择文件夹，或文件夹中没有支持的照片")
            } else {
                addImported(records, errors)
            }
        }
    }

    private suspend fun addImported(records: List<PhotoRecord>, errors: List<String>) {
        if (records.isEmpty()) {
            if (errors.isNotEmpty()) notify(errors.joinToString("；"), true)
            return
        }
        var firstNew: String? = null
        var addedCount = 0
        stateMutex.withLock {
            val current = _state.value
            val template = current.current?.settings ?: current.defaults
            val queue = if (StudioStateLogic.shouldReplaceDemo(
                    current.queue.map { QueueEntry(it.id, it.settings, it.isDemo) },
                    records.size,
                )
            ) {
                emptyList()
            } else {
                current.queue
            }
            val existing = queue.map { it.id }.toSet()
            val added = mutableListOf<StudioPhoto>()
            var next = queue.size + 1
            for (record in records) {
                if (record.id in existing) continue
                // renderer.js:185 -- a new photo takes the template's look with a
                // fresh frame seed and an unrotated, unzoomed composition.
                val settings = template.copy(
                    frameSeed = next++,
                    cropX = 0.0,
                    cropY = 0.0,
                    zoom = 1.0,
                    rotation = 0,
                )
                added.add(StudioPhoto(record, settings))
                if (firstNew == null) firstNew = record.id
            }
            addedCount = added.size
            val merged = queue + added
            val selected = firstNew ?: records.first().id.takeIf { id -> merged.any { it.id == id } }
            _state.update { it.copy(queue = merged, selectedId = selected ?: it.selectedId) }
        }
        when {
            errors.isNotEmpty() -> notify(errors.joinToString("；"), true)
            addedCount > 0 -> notify("已导入 $addedCount 张照片")
            else -> notify("所选照片已在列表中")
        }
        schedulePreview(0L)
    }

    fun selectPhoto(id: String) {
        if (_state.value.queue.none { it.id == id }) return
        _state.update { it.copy(selectedId = id, showOriginal = false, cropDraft = null, renderError = "") }
        schedulePreview(0L)
    }

    fun reverseQueue() {
        var selectionChanged = false
        _state.update { current ->
            selectionChanged = false
            if (current.export.active || current.cropDraft != null || current.queue.size < 2) return@update current
            val reversed = StudioStateLogic.reverseQueue(current.queue)
            val nextSelected = StudioStateLogic.reversedSelectionId(current.queue, current.selectedId) { it.id }
            selectionChanged = nextSelected != current.selectedId
            current.copy(
                queue = reversed,
                selectedId = nextSelected,
                showOriginal = if (selectionChanged) false else current.showOriginal,
                cropDraft = if (selectionChanged) null else current.cropDraft,
                renderError = if (selectionChanged) "" else current.renderError,
                notice = "已倒序排列 ${reversed.size} 张照片",
                noticeIsError = false,
            )
        }
        if (selectionChanged) schedulePreview(0L)
    }

    fun movePhoto(fromIndex: Int, toIndex: Int): Boolean {
        var moved = false
        _state.update { current ->
            moved = false
            if (current.export.active || current.cropDraft != null) return@update current
            val reordered = StudioStateLogic.moveQueueItem(current.queue, fromIndex, toIndex)
            if (reordered === current.queue) return@update current
            moved = true
            current.copy(queue = reordered)
        }
        return moved
    }

    fun removePhoto(id: String) {
        viewModelScope.launch {
            var emptyAfter = false
            stateMutex.withLock {
                val current = _state.value
                val index = current.queue.indexOfFirst { it.id == id }
                if (index < 0) return@withLock
                val queue = current.queue.filterNot { it.id == id }
                emptyAfter = queue.isEmpty()
                val selected = if (current.selectedId == id) {
                    queue.getOrNull(minOf(index, queue.size - 1))?.id
                } else {
                    current.selectedId
                }
                _state.update {
                    it.copy(
                        queue = queue,
                        selectedId = selected,
                        cropDraft = it.cropDraft?.takeIf { draft -> draft.photoId != id },
                        previewBitmap = if (emptyAfter) null else it.previewBitmap,
                        originalBitmap = if (emptyAfter) null else it.originalBitmap,
                        scene = if (emptyAfter) null else it.scene,
                        outputWidth = if (emptyAfter) 0 else it.outputWidth,
                        outputHeight = if (emptyAfter) 0 else it.outputHeight,
                        showOriginal = if (emptyAfter) false else it.showOriginal,
                        rendering = if (emptyAfter) false else it.rendering,
                        renderError = if (emptyAfter) "" else it.renderError,
                    )
                }
            }
            importer?.evictPreview(id)
            if (emptyAfter) scheduler?.cancel() else schedulePreview(0L)
        }
    }

    fun clearQueue() {
        scheduler?.cancel()
        viewModelScope.launch {
            stateMutex.withLock {
                _state.update {
                    it.copy(
                        queue = emptyList(),
                        selectedId = null,
                        cropDraft = null,
                        previewBitmap = null,
                        originalBitmap = null,
                        scene = null,
                        outputWidth = 0,
                        outputHeight = 0,
                        showOriginal = false,
                        rendering = false,
                        renderError = "",
                    )
                }
            }
            importer?.clearPreviewCache()
        }
    }

    // ------------------------------------------------------- settings edits

    /** A discrete change: one undo step, a saved default, an 80 ms preview. */
    fun updateSettings(values: FilmSettingsInput, formatGroup: String? = null) {
        val cat = catalog ?: return
        val current = _state.value.current ?: return
        val normalized = FilmSettingsRules.normalize(values, cat)
        val group = formatGroup ?: cat.format(normalized.format)?.group.orEmpty()
        val next = StudioStateLogic.settingsAfterDiscreteChange(current.settings, normalized, group)
        applySettingsSync(current.id, next, pushUndo = true, persist = true)
        scheduler?.schedule(80L)
    }

    /** Convenience lambda form for Compose controls. */
    fun updateCurrentSettings(transform: (FilmSettings) -> FilmSettings) {
        val current = _state.value.current ?: return
        updateSettings(transform(current.settings).toInput())
    }

    /** The start of a slider drag: one undo step for the whole gesture. */
    fun beginSliderAdjust() {
        if (sliderUndoTaken) return
        val current = _state.value.current ?: return
        pushUndoSync(current.id)
        sliderUndoTaken = true
    }

    /** Mid-drag: synchronous state update, no undo step, no disk write until release. */
    fun adjustSetting(values: FilmSettingsInput) {
        val cat = catalog ?: return
        val current = _state.value.current ?: return
        val next = FilmSettingsRules.normalize(values, cat)
        applySettingsSync(current.id, next, pushUndo = false, persist = false)
        if (_state.value.quickPreview) scheduler?.adjust() else scheduler?.schedule(80L)
    }

    /** Convenience lambda form for Compose sliders. */
    fun adjustCurrentSetting(transform: (FilmSettings) -> FilmSettings) {
        val current = _state.value.current ?: return
        adjustSetting(transform(current.settings).toInput())
    }

    fun endSliderAdjust() {
        sliderUndoTaken = false
        _state.value.current?.let { persistDefaults(it.settings) }
        if (!_state.value.quickPreview) return
        scheduler?.adjust()
    }

    private fun applySettingsSync(photoId: String, next: FilmSettings, pushUndo: Boolean, persist: Boolean) {
        _state.update { state ->
            val queue = state.queue.map { photo ->
                if (photo.id != photoId) {
                    photo
                } else {
                    val stack = ArrayDeque(photo.undo)
                    if (pushUndo) StudioStateLogic.pushUndo(stack, photo.settings)
                    photo.copy(settings = next, undo = stack.toList())
                }
            }
            state.copy(queue = queue, activeRecipeId = "")
        }
        if (persist) persistDefaults(next)
    }

    private fun pushUndoSync(photoId: String) {
        _state.update { state ->
            state.copy(
                queue = state.queue.map { photo ->
                    if (photo.id != photoId) {
                        photo
                    } else {
                        val stack = ArrayDeque(photo.undo)
                        StudioStateLogic.pushUndo(stack, photo.settings)
                        photo.copy(undo = stack.toList())
                    }
                },
            )
        }
    }

    fun undo() {
        val current = _state.value.current ?: return
        val restored = StudioStateLogic.popUndo(ArrayDeque(current.undo)) ?: return
        _state.update { state ->
            state.copy(
                queue = state.queue.map { if (it.id == current.id) it.copy(settings = restored, undo = it.undo.dropLast(1)) else it },
                activeRecipeId = "",
            )
        }
        persistDefaults(restored)
        schedulePreview(0L)
    }

    fun resetCurrentPhoto() {
        val current = _state.value.current ?: return
        val next = StudioStateLogic.resetSettings(FilmSettingsRules.defaults, current.settings)
        applySettingsSync(current.id, next, pushUndo = true, persist = true)
        notify("已重置当前照片，可使用撤销恢复")
        schedulePreview(0L)
    }

    fun randomizeFrameSeed() {
        val current = _state.value.current ?: return
        val seed = (java.security.SecureRandom().nextInt() and 0x7fffffff)
        applySettingsSync(current.id, current.settings.copy(frameSeed = seed), pushUndo = true, persist = true)
        scheduler?.schedule(80L)
    }

    fun stepFrameNumber(delta: Int) {
        val current = _state.value.current ?: return
        val next = (current.settings.frameNumber + delta).coerceIn(1, 99)
        if (next == current.settings.frameNumber) return
        applySettingsSync(current.id, current.settings.copy(frameNumber = next), pushUndo = true, persist = true)
        scheduler?.schedule(80L)
    }

    fun rotate90() {
        val current = _state.value.current ?: return
        applySettingsSync(current.id, StudioStateLogic.rotatedSettings(current.settings), pushUndo = true, persist = true)
        scheduler?.schedule(80L)
    }

    fun applyStyleToAll() {
        val state = _state.value
        val source = state.current?.settings ?: return
        viewModelScope.launch {
            val changed = StudioStateLogic.applyStyleToAll(
                state.queue.map { QueueEntry(it.id, it.settings, it.isDemo) },
                state.selectedId,
                source,
            )
            if (changed.isEmpty()) {
                notify("队列中没有其他照片需要应用样式")
                return@launch
            }
            val byId = changed.toMap()
            stateMutex.withLock {
                _state.update { current ->
                    current.copy(
                        queue = current.queue.map { photo ->
                            val next = byId[photo.id] ?: return@map photo
                            val stack = ArrayDeque(photo.undo)
                            StudioStateLogic.pushUndo(stack, photo.settings)
                            photo.copy(settings = next, undo = stack.toList())
                        },
                    )
                }
            }
            notify("已将样式应用到 ${state.queue.size} 张照片，保留各自构图")
        }
    }

    // ----------------------------------------------------------- crop draft

    fun enterCrop() {
        val current = _state.value.current ?: return
        if (_state.value.scene == null || _state.value.cropDraft != null) return
        // A composition gesture must never re-render, so any pending preview is
        // dropped before the draft opens.
        scheduler?.cancel()
        _state.update { it.copy(cropDraft = StudioStateLogic.enterCrop(current.id, current.settings), showOriginal = false) }
    }

    /** Records one crop undo snapshot at the start of a drag, pinch, or zoom slider gesture. */
    fun beginCropGesture() {
        _state.update { state ->
            val draft = state.cropDraft ?: return@update state
            state.copy(cropDraft = StudioStateLogic.pushCropUndo(draft))
        }
    }

    /** Gestures never re-render: they only move the draft. */
    fun panCrop(dx: Double, dy: Double, pixelsPerMM: Double) {
        val scene = _state.value.scene ?: return
        _state.update { state ->
            val draft = state.cropDraft ?: return@update state
            state.copy(cropDraft = StudioStateLogic.panCrop(scene, draft, dx, dy, pixelsPerMM))
        }
    }

    fun zoomCrop(value: Double, point: List<Double>? = null) {
        val scene = _state.value.scene ?: return
        _state.update { state ->
            val draft = state.cropDraft ?: return@update state
            state.copy(cropDraft = StudioStateLogic.zoomCrop(scene, draft, value, point))
        }
    }

    fun setCropZoom(zoom: Double) = zoomCrop(zoom)

    fun toggleCropThirds() {
        _state.update { state ->
            val draft = state.cropDraft ?: return@update state
            state.copy(cropDraft = draft.copy(showThirds = !draft.showThirds))
        }
    }

    fun undoCrop() {
        _state.update { state ->
            val draft = state.cropDraft ?: return@update state
            state.copy(cropDraft = StudioStateLogic.undoCrop(draft))
        }
    }

    fun resetCrop() {
        _state.update { state ->
            val draft = state.cropDraft ?: return@update state
            state.copy(cropDraft = StudioStateLogic.resetCrop(draft))
        }
    }

    fun cancelCrop() {
        _state.update { it.copy(cropDraft = null) }
        schedulePreview(0L)
    }

    /** Commits the draft as one undo step and renders once. */
    fun applyCrop() {
        val draft = _state.value.cropDraft ?: return
        val current = _state.value.current ?: return
        val next = StudioStateLogic.commitCrop(current.settings, draft)
        _state.update { it.copy(cropDraft = null) }
        applySettingsSync(current.id, next, pushUndo = true, persist = true)
        notify("已应用当前照片的构图")
        schedulePreview(0L)
    }

    // -------------------------------------------------------------- recipes

    fun defaultRecipeName(): String {
        val cat = catalog ?: return ""
        val settings = _state.value.current?.settings ?: return ""
        val stock = cat.stock(settings.stockId)?.shortName ?: settings.stockId
        val format = cat.format(settings.format)?.label ?: settings.format
        return StudioStateLogic.defaultRecipeName(stock, format)
    }

    fun saveRecipe(name: String) {
        val cat = catalog ?: return
        val current = _state.value.current ?: return
        val trimmed = name.trim().take(40)
        if (trimmed.isEmpty()) return
        val recipe = FilmRecipe(
            id = UUID.randomUUID().toString(),
            name = trimmed,
            settings = FilmSettingsRules.normalize(
                StudioStateLogic.recipeSettings(current.settings).toInput(),
                cat,
            ),
        )
        val next = (_state.value.recipes + recipe).takeLast(MAX_RECIPES)
        _state.update { it.copy(recipes = next, activeRecipeId = recipe.id) }
        persistRecipes(next)
        notify("已保存配方「$trimmed」")
    }

    fun applyRecipe(id: String) {
        val recipe = _state.value.recipes.firstOrNull { it.id == id } ?: return
        val current = _state.value.current ?: return
        val next = StudioStateLogic.applyRecipeSettings(recipe.settings, current.settings)
        applySettingsSync(current.id, next, pushUndo = true, persist = true)
        _state.update { it.copy(activeRecipeId = id) }
        schedulePreview(0L)
    }

    fun deleteRecipe(id: String) {
        val recipe = _state.value.recipes.firstOrNull { it.id == id } ?: return
        val next = _state.value.recipes.filterNot { it.id == id }
        _state.update { it.copy(recipes = next, activeRecipeId = if (it.activeRecipeId == id) "" else it.activeRecipeId) }
        persistRecipes(next)
        notify("已删除配方「${recipe.name}」")
    }

    // ------------------------------------------------------ export prefs

    fun setQuickPreview(enabled: Boolean) {
        _state.update { it.copy(quickPreview = enabled) }
        persist { it.copy(quickPreview = enabled) }
        if (!enabled) schedulePreview(0L)
    }

    fun setExportTarget(mode: ExportDestinationMode) {
        _state.update { it.copy(exportMode = mode) }
        persist { it.copy(exportMode = mode) }
    }

    fun setExportFolder(treeUri: Uri, label: String) {
        val uri = treeUri.toString()
        _state.update { it.copy(exportMode = ExportDestinationMode.CUSTOM_SAF, exportTreeUri = uri, exportTreeLabel = label) }
        persist { it.copy(exportMode = ExportDestinationMode.CUSTOM_SAF, customTreeUri = uri, customTreeLabel = label) }
    }

    // ------------------------------------------------------------- preview

    fun setShowOriginal(show: Boolean) {
        _state.update { it.copy(showOriginal = show) }
    }

    private fun schedulePreview(delayMs: Long) {
        scheduler?.schedule(delayMs)
    }

    private suspend fun renderPreview(quick: Boolean, isCurrent: () -> Boolean) {
        val cat = catalog ?: return
        val mk = marks ?: return
        val imp = importer ?: return
        val renderer = nativeRenderer ?: return
        val snapshot = _state.value
        val photo = snapshot.current ?: return
        if (snapshot.cropDraft != null) return
        renderMutex.withLock {
            if (!isCurrent()) return@withLock
            _state.update { it.copy(rendering = true, renderError = "") }
            var out: Bitmap? = null
            var source: Bitmap? = null
            try {
                val layout = withContext(Dispatchers.Default) {
                    FilmLayoutEngine.computeLayout(photo.settings.toInput(), photo.record.imageSize, cat, mk)
                }
                val (width, height) = StudioStateLogic.previewSize(layout, quick)
                val scene = MaterialParams.sceneFor(layout, photo.record.imageSize)
                val rect = MaterialParams.pictureRect(layout, photo.record.imageSize)
                val decoded = imp.getPreviewSource(photo.record)
                source = decoded.bitmap
                if (!isCurrent()) return@withLock
                out = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
                val renderResult = renderer.render(
                    layout = layout,
                    source = decoded.bitmap,
                    output = out!!,
                    image = photo.record.imageSize,
                    opaquePhoto = !photo.record.hasAlpha,
                )
                if (!renderResult.ok) {
                    out?.recycle()
                    if (isCurrent()) {
                        _state.update {
                            it.copy(
                                rendering = false,
                                renderError = renderResult.error.ifEmpty { "渲染失败" },
                            )
                        }
                    }
                    return@withLock
                }
                if (!isCurrent()) {
                    out?.recycle()
                    return@withLock
                }
                // Never manually recycle the previous published previewBitmap: Compose's
                // RenderThread may still draw it during the current vsync frame; API 29+
                // NativeAllocationRegistry reclaims it safely once unreferenced.
                _state.update {
                    it.copy(
                        previewBitmap = out,
                        originalBitmap = decoded.bitmap,
                        scene = scene,
                        outputWidth = MaterialParams.exportSize(layout).width,
                        outputHeight = MaterialParams.exportSize(layout).height,
                        retainedFraction = io.github.chocoorange27.filmedge.core.CropMath.retained(
                            scene,
                            CropSettings(photo.settings.zoom, photo.settings.cropX, photo.settings.cropY),
                        ),
                        cropped = StudioStateLogic.isCropped(
                            rect.uprightW, rect.uprightH,
                            photo.record.width, photo.record.height, photo.settings.zoom,
                        ),
                        formatLabel = cat.format(photo.settings.format)?.label.orEmpty(),
                        stockName = cat.stock(photo.settings.stockId)?.name.orEmpty(),
                        backend = renderResult.backend.ifEmpty { it.backend },
                        gpuName = renderResult.gpu.ifEmpty { it.gpuName },
                        vulkanError = renderResult.fallbackReason.ifEmpty { it.vulkanError },
                        rendering = false,
                        renderError = "",
                    )
                }
            } catch (e: CancellationException) {
                out?.recycle()
                throw e
            } catch (e: Exception) {
                out?.recycle()
                if (isCurrent()) {
                    _state.update { it.copy(rendering = false, renderError = e.message ?: "预览失败") }
                }
            }
        }
    }

    // -------------------------------------------------------------- export

    fun exportCurrent() = startExport(all = false)

    fun exportAll() = startExport(all = true)

    private fun startExport(all: Boolean) {
        val b = batch ?: return
        val state = _state.value
        if (state.export.active) return
        if (state.cropDraft != null) {
            notify("先应用或取消当前裁切，再导出照片", true)
            return
        }
        if (state.exportMode == ExportDestinationMode.CUSTOM_SAF && state.exportTreeUri.isNullOrBlank()) {
            notify("请先选择一个导出文件夹", true)
            return
        }
        val config = state.current?.settings ?: return
        val targets = if (all) state.queue else listOfNotNull(state.current)
        if (targets.isEmpty()) return
        val jobs = targets.mapIndexed { index, photo ->
            val settings = photo.settings.copy(
                exportFormat = config.exportFormat,
                quality = config.quality,
                longEdge = config.longEdge,
                exportSuffix = config.exportSuffix,
            )
            val numbered = if (all && config.autoNumber) {
                settings.copy(frameNumber = StudioStateLogic.batchFrameNumber(config.frameNumber, index))
            } else {
                settings
            }
            BatchJob(photo.id, numbered.toInput())
        }
        _state.update {
            it.copy(export = ExportProgressState(active = true, total = jobs.size, done = 0))
        }
        exportJob = viewModelScope.launch {
            val records = state.queue.associate { it.id to it.record }
            try {
                val result = b.run(
                    jobs = jobs,
                    resolveRecord = { id -> records[id] },
                    directory = if (state.exportMode == ExportDestinationMode.CUSTOM_SAF) {
                        state.exportTreeUri.orEmpty()
                    } else {
                        PhotoExporter.ALBUM_NAME
                    },
                    catalog = catalog!!,
                    nameOf = { it.name },
                    onProgress = { progress ->
                        _state.update {
                            it.copy(
                                export = it.export.copy(
                                    currentName = progress.name,
                                    done = progress.done,
                                    total = progress.total,
                                ),
                            )
                        }
                    },
                )
                val count = result.completed.size
                val summary = buildString {
                    if (result.cancelled) append("已停止导出，")
                    append("$count 张照片已保存")
                    if (result.errors.isNotEmpty()) append("，${result.errors.size} 张失败")
                }
                _state.update {
                    it.copy(
                        export = it.export.copy(
                            active = false,
                            cancelling = false,
                            done = count,
                            lastExported = result.completed.lastOrNull(),
                            errors = result.errors.map { error -> "${error.name}：${error.message}" },
                            summary = summary,
                        ),
                        notice = summary,
                        noticeIsError = result.errors.isNotEmpty(),
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update {
                    it.copy(
                        export = it.export.copy(active = false, cancelling = false),
                        notice = "导出失败：${e.message}",
                        noticeIsError = true,
                    )
                }
            }
        }
    }

    fun cancelExport() {
        batch?.cancel()
        _state.update { it.copy(export = it.export.copy(cancelling = true)) }
    }

    fun dismissExportSummary() {
        _state.update { it.copy(export = it.export.copy(errors = emptyList(), summary = "")) }
    }

    fun clearNotice() {
        _state.update { it.copy(notice = "", noticeIsError = false) }
    }

    fun buildShareIntent(exported: ExportedPhoto): Intent? = exporter?.buildShareIntent(exported)

    fun buildViewIntent(exported: ExportedPhoto): Intent? = exporter?.buildViewIntent(exported)

    private suspend fun exportOne(record: PhotoRecord, settings: FilmSettings): ExportedPhoto {
        val cat = catalog!!
        val mk = marks!!
        val imp = importer!!
        val exp = exporter!!
        val renderer = nativeRenderer!!
        val state = _state.value
        // images.cjs:121 -- a JPEG cannot keep transparent holes.
        val resolved = StudioStateLogic.resolveExportSettings(settings)
        val layout = withContext(Dispatchers.Default) {
            FilmLayoutEngine.computeLayout(resolved.toInput(), record.imageSize, cat, mk)
        }
        val size = MaterialParams.exportSize(layout)
        if (size.width.toLong() * size.height.toLong() > MAX_EXPORT_PIXELS) {
            throw IllegalStateException("导出尺寸过大，请减小最长边后重试")
        }
        val (sourceW, sourceH) = StudioStateLogic.exportSourceSize(
            layout, size.width, size.height, record.width, record.height,
        )
        var source: Bitmap? = null
        var out: Bitmap? = null
        try {
            source = imp.decodeForExport(record, sourceW, sourceH)
            out = Bitmap.createBitmap(size.width, size.height, Bitmap.Config.ARGB_8888)
            val result = renderer.render(
                layout = layout,
                source = source!!,
                output = out!!,
                image = record.imageSize,
                opaquePhoto = !record.hasAlpha,
            )
            if (!result.ok) throw IllegalStateException(result.error.ifEmpty { "渲染失败" })
            return exp.saveRenderedBitmap(
                bitmap = out!!,
                record = record,
                settings = resolved,
                mode = state.exportMode,
                customTreeUri = state.exportTreeUri?.let { Uri.parse(it) },
                backend = result.backend,
                seconds = result.seconds,
            )
        } finally {
            // The decode is per export and large; release it here rather than
            // waiting for the collector.
            out?.recycle()
            source?.recycle()
        }
    }

    // ------------------------------------------------------------- license

    fun loadLicenseTexts() {
        viewModelScope.launch {
            val context = getApplication<Application>()
            val texts = withContext(Dispatchers.IO) {
                listOf(
                    "LICENSE" to "legal/LICENSE",
                    "NOTICE.md" to "legal/NOTICE.md",
                    "fonts/spektra/LICENSE" to "fonts/spektra/LICENSE",
                    "fonts/spektra/COPYING" to "fonts/spektra/COPYING",
                ).associate { (label, path) -> label to AssetExtractor.readLegalText(context, path) }
            }
            _state.update { it.copy(licenseTexts = texts) }
        }
    }

    // ---------------------------------------------------------- persistence

    private fun persistDefaults(settings: FilmSettings) {
        persist { it.copy(settings = settings) }
    }

    private fun persistRecipes(recipes: List<FilmRecipe>) {
        persist { it.copy(presets = recipes) }
    }

    private fun persist(transform: (AppPreferences) -> AppPreferences) {
        val store = preferences ?: return
        viewModelScope.launch {
            runCatching { store.update(transform) }
                .onFailure { notify("偏好未能保存：${it.message}", true) }
        }
    }

    private fun notify(message: String, isError: Boolean = false) {
        _state.update { it.copy(notice = message, noticeIsError = isError) }
    }

    companion object {
        /** `PreferencesStore` caps recipes at 100. */
        const val MAX_RECIPES = 100

        /** `src/images.cjs` INPUT.limitInputPixels. */
        private const val MAX_EXPORT_PIXELS = 180_000_000L
    }
}
