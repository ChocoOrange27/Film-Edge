package io.github.chocoorange27.filmedge.ui

import io.github.chocoorange27.filmedge.core.CropMath
import io.github.chocoorange27.filmedge.core.CropSettings
import io.github.chocoorange27.filmedge.core.FilmLayout
import io.github.chocoorange27.filmedge.core.FilmSettings
import io.github.chocoorange27.filmedge.core.MaterialParams
import io.github.chocoorange27.filmedge.core.PictureRect
import io.github.chocoorange27.filmedge.core.Scene
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

/**
 * The pure, Android-free half of the studio state: the parts a JVM test can
 * exercise without a device. Everything here mirrors `app/renderer.js` and
 * `src/images.cjs`, and nothing here touches a bitmap, a URI or a coroutine.
 */
object StudioStateLogic {

    /** `renderer.js` keeps at most 40 undo steps per photo. */
    const val MAX_UNDO = 40

    /** `src/images.cjs` proxySize. */
    const val PROXY_SIZE = 512

    /** The desktop batch export walks the frame number inside 1..99. */
    const val FRAME_NUMBER_MODULUS = 99

    // ------------------------------------------------------------- undo stack

    /**
     * `remember()`: pushes [state] unless it equals the top of the stack, and
     * drops the oldest entry once the stack is 40 deep.
     */
    fun pushUndo(stack: ArrayDeque<FilmSettings>, state: FilmSettings) {
        if (stack.lastOrNull() == state) return
        stack.addLast(state)
        while (stack.size > MAX_UNDO) stack.removeFirst()
    }

    /** `undo()`: pops the most recent state, or null when the stack is empty. */
    fun popUndo(stack: ArrayDeque<FilmSettings>): FilmSettings? =
        if (stack.isEmpty()) null else stack.removeLast()

    // ---------------------------------------------------------- demo replace

    /**
     * `renderer.js:184` -- a queue holding only the demo sample is dropped when
     * at least one real photo arrives. Returns true when the demo should go.
     */
    fun shouldReplaceDemo(queue: List<QueueEntry>, incomingRealPhotos: Int): Boolean =
        incomingRealPhotos > 0 && queue.size == 1 && queue[0].isDemo

    // --------------------------------------------------------- queue ordering

    /**
     * `app/queue.js` `reverseQueue()` -- reverses the queue when it holds at
     * least two photos. Each entry keeps its own settings, crop and undo stack.
     */
    fun <T> reverseQueue(queue: List<T>): List<T> =
        if (queue.size < 2) queue else queue.reversed()

    /**
     * Selection after reversing the queue: jumps to the new first photo so the
     * user immediately previews frame 1 of the reversed roll.
     */
    fun <T> reversedSelectionId(queue: List<T>, currentSelectedId: String?, idOf: (T) -> String): String? =
        if (queue.size < 2) currentSelectedId else idOf(queue.last())

    /**
     * `app/queue.js` `moveQueueItem()` -- moves the photo at [fromIndex] to
     * [toIndex], returning the original instance when the move is a no-op or
     * out of range.
     */
    fun <T> moveQueueItem(queue: List<T>, fromIndex: Int, toIndex: Int): List<T> {
        if (fromIndex !in queue.indices || toIndex !in queue.indices || fromIndex == toIndex) return queue
        val mutable = queue.toMutableList()
        val item = mutable.removeAt(fromIndex)
        mutable.add(toIndex, item)
        return mutable
    }

    /** A visible row's layout slice used to compute live drag-to-reorder swaps. */
    data class QueueItemSlot(
        val index: Int,
        val offset: Int,
        val size: Int,
    )

    /**
     * Given the dragged item's laid-out slot and visual Y translation
     * [dragOffsetY], returns the target slot it should swap with and the
     * compensated [dragOffsetY] that keeps the card under the finger, or null
     * when no midpoint threshold has been crossed.
     */
    fun findDragSwapTarget(
        current: QueueItemSlot,
        dragOffsetY: Float,
        visibleSlots: List<QueueItemSlot>,
    ): Pair<QueueItemSlot, Float>? {
        val draggedCenter = current.offset + dragOffsetY + current.size / 2f
        val target = when {
            dragOffsetY > 0f -> visibleSlots
                .filter { it.index > current.index }
                .lastOrNull { draggedCenter > it.offset + it.size / 2f }
            dragOffsetY < 0f -> visibleSlots
                .filter { it.index < current.index }
                .firstOrNull { draggedCenter < it.offset + it.size / 2f }
            else -> null
        } ?: return null
        val compensatedOffset = dragOffsetY - (target.offset - current.offset)
        return target to compensatedOffset
    }

    // ------------------------------------------------------- settings copy

    /**
     * `renderer.js:250` -- applies [source] to every photo except [selectedId],
     * keeping each photo's own frame seed and composition. Returns the ids that
     * changed so the caller can push one undo step for each.
     */
    fun applyStyleToAll(
        queue: List<QueueEntry>,
        selectedId: String?,
        source: FilmSettings,
    ): List<Pair<String, FilmSettings>> = queue.mapNotNull { entry ->
        if (entry.id == selectedId) return@mapNotNull null
        val own = entry.settings
        val merged = source.copy(
            frameSeed = own.frameSeed,
            cropX = own.cropX,
            cropY = own.cropY,
            zoom = own.zoom,
            orientation = own.orientation,
            rotation = own.rotation,
        )
        if (merged == own) null else entry.id to merged
    }

    /** The fields [applyStyleToAll] deliberately preserves. */
    val perPhotoFields: List<String> =
        listOf("frameSeed", "cropX", "cropY", "zoom", "orientation", "rotation")

    // ----------------------------------------------------- jpeg holes rule

    /**
     * `src/images.cjs:121` -- a JPEG cannot carry transparency, so transparent
     * holes become warm white. Every other combination is returned unchanged.
     */
    fun resolveExportSettings(settings: FilmSettings): FilmSettings =
        if (settings.exportFormat == "jpeg" && settings.holes == "transparent") {
            settings.copy(holes = "white")
        } else {
            settings
        }

    // ---------------------------------------------- export decode target

    /**
     * `src/images.cjs:87-90` -- the source resolution an export needs so the
     * gate stays sharp without decoding the whole original.
     *
     * [zoom] is how many source pixels one output pixel covers; the floor at
     * `PROXY_SIZE / longestSide` keeps the scatter proxy at least as large as
     * the shader's own proxy. The result is never larger than the original.
     */
    fun exportSourceSize(
        layout: FilmLayout,
        width: Int,
        height: Int,
        sourceWidth: Int,
        sourceHeight: Int,
    ): Pair<Int, Int> {
        val rect = MaterialParams.pictureRect(layout, io.github.chocoorange27.filmedge.core.ImageSize(sourceWidth, sourceHeight))
        val zoom = max(
            rect.iw * width / (layout.widthMM * sourceWidth),
            rect.ih * height / (layout.heightMM * sourceHeight),
        )
        val scale = min(1.0, max(zoom, PROXY_SIZE.toDouble() / max(sourceWidth, sourceHeight)))
        val w = max(1, ceil(sourceWidth * scale).toInt())
        val h = max(1, ceil(sourceHeight * scale).toInt())
        return min(w, sourceWidth) to min(h, sourceHeight)
    }

    // ------------------------------------------------- preview output size

    /** `src/images.cjs` `preview()`: `maxLong` 1600 normally, 800 for a draft. */
    fun previewSize(layout: FilmLayout, quick: Boolean): Pair<Int, Int> {
        val maxLong = if (quick) 800 else 1600
        val scale = min(1.0, maxLong.toDouble() / max(layout.out.width, layout.out.height))
        return max(1, kotlin.math.floor(layout.out.width * scale + 0.5).toInt()) to
            max(1, kotlin.math.floor(layout.out.height * scale + 0.5).toInt())
    }

    /** `render.cjs`'s `cropped` flag, from the upright gate and source ratios. */
    fun isCropped(uprightW: Double, uprightH: Double, imageWidth: Int, imageHeight: Int, zoom: Double): Boolean {
        val expected = uprightW / uprightH
        val source = imageWidth.toDouble() / imageHeight
        return kotlin.math.abs(expected / source - 1.0) > 0.015 || zoom > 1.001
    }

    // ----------------------------------------------------- batch numbering

    /**
     * `renderer.js:198` -- a batch export renumbers frames from the current
     * photo's number, wrapping inside 1..99.
     */
    fun batchFrameNumber(start: Int, index: Int): Int =
        ((max(1, start) - 1 + index) % FRAME_NUMBER_MODULUS) + 1

    // ------------------------------------------------------------- recipes

    /** `renderer.js:259` -- a recipe stores the look with the composition reset. */
    fun recipeSettings(settings: FilmSettings): FilmSettings =
        settings.copy(cropX = 0.0, cropY = 0.0, zoom = 1.0)

    /**
     * `renderer.js:260` -- applying a recipe keeps the photo's own frame seed
     * and composition.
     */
    fun applyRecipeSettings(recipe: FilmSettings, own: FilmSettings): FilmSettings =
        recipe.copy(
            frameSeed = own.frameSeed,
            cropX = own.cropX,
            cropY = own.cropY,
            zoom = own.zoom,
        )

    /** `renderer.js:259` -- the default recipe name, capped at 40 characters. */
    fun defaultRecipeName(stockShortName: String, formatLabel: String): String =
        "$stockShortName · $formatLabel".take(40)

    /** `renderer.js:244` -- reset keeps the frame seed so the gate is unchanged. */
    fun resetSettings(defaults: FilmSettings, own: FilmSettings): FilmSettings =
        defaults.copy(frameSeed = own.frameSeed)

    /** `renderer.js:241` -- rotating the border also clears the composition. */
    fun rotatedSettings(settings: FilmSettings): FilmSettings =
        settings.copy(rotation = (settings.rotation + 1) % 4, cropX = 0.0, cropY = 0.0, zoom = 1.0)

    /**
     * `renderer.js:228` -- changing the format, orientation or rotation clears
     * the composition, and a cine or full-width format forces the strip view.
     */
    fun settingsAfterDiscreteChange(
        current: FilmSettings,
        next: FilmSettings,
        formatGroup: String,
    ): FilmSettings {
        val formatChanged = next.format != current.format
        val resetCrop = formatChanged || next.orientation != current.orientation ||
            next.rotation != current.rotation
        val forcedStrip = next.format == "135_sprocket" || formatGroup == "cine"
        return next.copy(
            cropX = if (resetCrop) 0.0 else next.cropX,
            cropY = if (resetCrop) 0.0 else next.cropY,
            zoom = if (resetCrop) 1.0 else next.zoom,
            view = if (forcedStrip) "strip" else next.view,
        )
    }

    // ------------------------------------------------------------ crop draft

    /** A composition draft, mirroring `cropDraft` in `renderer.js`. */
    data class CropDraft(
        val photoId: String,
        val settings: CropSettings,
        val history: List<CropSettings> = emptyList(),
        val showThirds: Boolean = false,
    ) {
        val canUndo: Boolean get() = history.isNotEmpty()
    }

    /** `enterCrop()`: the draft starts from the photo's current composition. */
    fun enterCrop(photoId: String, settings: FilmSettings): CropDraft =
        CropDraft(photoId, CropSettings(settings.zoom, settings.cropX, settings.cropY))

    /** `remember()` in crop mode: at most 40 composition steps. */
    fun pushCropUndo(draft: CropDraft): CropDraft {
        if (draft.history.lastOrNull() == draft.settings) return draft
        val next = draft.history + draft.settings
        return draft.copy(history = if (next.size > MAX_UNDO) next.drop(next.size - MAX_UNDO) else next)
    }

    fun undoCrop(draft: CropDraft): CropDraft {
        val restored = draft.history.lastOrNull() ?: return draft
        return draft.copy(settings = restored, history = draft.history.dropLast(1))
    }

    fun resetCrop(draft: CropDraft): CropDraft =
        pushCropUndo(draft).copy(settings = CropSettings(1.0, 0.0, 0.0))

    /** The composition a committed draft writes back into the photo's settings. */
    fun commitCrop(settings: FilmSettings, draft: CropDraft): FilmSettings =
        settings.copy(cropX = draft.settings.cropX, cropY = draft.settings.cropY, zoom = draft.settings.zoom)

    // ---------------------------------------------------------- pan / zoom

    /**
     * `Crop.zoom` over a draft, with the undo step the desktop takes before a
     * gesture starts.
     */
    fun zoomCrop(scene: Scene, draft: CropDraft, value: Double, point: List<Double>?): CropDraft {
        val next = CropMath.zoom(scene, draft.settings, value, point)
        return draft.copy(settings = CropSettings(next.zoom, next.cropX, next.cropY))
    }

    fun panCrop(scene: Scene, draft: CropDraft, dx: Double, dy: Double, pixelsPerMM: Double): CropDraft {
        val next = CropMath.pan(scene, draft.settings, dx, dy, pixelsPerMM)
        return draft.copy(settings = CropSettings(draft.settings.zoom, next.cropX, next.cropY))
    }
}

/** One queued photo and its own settings, as the studio state holds it. */
data class QueueEntry(
    val id: String,
    val settings: FilmSettings,
    val isDemo: Boolean = false,
)

/** The picture rect and scene a preview render needs, kept together. */
data class PreviewGeometry(
    val scene: Scene,
    val rect: PictureRect,
)
