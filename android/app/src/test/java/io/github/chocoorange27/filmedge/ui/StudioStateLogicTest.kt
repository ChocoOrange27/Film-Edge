package io.github.chocoorange27.filmedge.ui

import io.github.chocoorange27.filmedge.core.Catalog
import io.github.chocoorange27.filmedge.core.CropMath
import io.github.chocoorange27.filmedge.core.CropSettings
import io.github.chocoorange27.filmedge.core.FilmLayoutEngine
import io.github.chocoorange27.filmedge.core.FilmSettings
import io.github.chocoorange27.filmedge.core.FilmSettingsRules
import io.github.chocoorange27.filmedge.core.FontSetMeasurer
import io.github.chocoorange27.filmedge.core.Glyphs
import io.github.chocoorange27.filmedge.core.ImageSize
import io.github.chocoorange27.filmedge.core.Marks
import io.github.chocoorange27.filmedge.core.MaterialParams
import io.github.chocoorange27.filmedge.core.OtfTextWidthMeasurer
import io.github.chocoorange27.filmedge.core.TestResources
import io.github.chocoorange27.filmedge.core.toInput
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.BeforeClass
import org.junit.Test

/** The pure studio rules, exercised without a device. */
class StudioStateLogicTest {

    companion object {
        private lateinit var catalog: Catalog
        private lateinit var marks: Marks

        @JvmStatic
        @BeforeClass
        fun load() {
            catalog = Catalog.parse(TestResources.readCatalog())
            val fonts = OtfTextWidthMeasurer.loadDirectory(TestResources.fontDirectory())
            marks = Marks(catalog, Glyphs(catalog.faces), FontSetMeasurer(fonts))
        }
    }

    private fun entry(id: String, settings: FilmSettings = FilmSettingsRules.defaults, demo: Boolean = false) =
        QueueEntry(id, settings, demo)

    // ------------------------------------------------------- demo replace

    @Test
    fun aDemoOnlyQueueIsReplacedByRealPhotos() {
        val queue = listOf(entry("demo", demo = true))
        assertTrue(StudioStateLogic.shouldReplaceDemo(queue, incomingRealPhotos = 1))
        assertTrue(StudioStateLogic.shouldReplaceDemo(queue, incomingRealPhotos = 5))
    }

    @Test
    fun theDemoStaysWhenNoRealPhotoArrives() {
        val queue = listOf(entry("demo", demo = true))
        assertFalse(StudioStateLogic.shouldReplaceDemo(queue, incomingRealPhotos = 0))
    }

    @Test
    fun theDemoStaysAlongsideOtherPhotos() {
        val queue = listOf(entry("demo", demo = true), entry("real-1"))
        assertFalse(StudioStateLogic.shouldReplaceDemo(queue, incomingRealPhotos = 1))
    }

    @Test
    fun anEmptyQueueIsNotAReplacement() {
        assertFalse(StudioStateLogic.shouldReplaceDemo(emptyList(), incomingRealPhotos = 3))
    }

    @Test
    fun aTwoPhotoQueueIsNotAReplacement() {
        val queue = listOf(entry("a"), entry("b"))
        assertFalse(StudioStateLogic.shouldReplaceDemo(queue, incomingRealPhotos = 1))
    }

    // -------------------------------------------------------- queue ordering

    @Test
    fun reversingAShortQueueIsANoOp() {
        assertTrue(StudioStateLogic.reverseQueue(emptyList<QueueEntry>()).isEmpty())
        assertNull(StudioStateLogic.reversedSelectionId(emptyList<QueueEntry>(), null) { it.id })

        val single = listOf(entry("only"))
        assertEquals(single, StudioStateLogic.reverseQueue(single))
        assertEquals("only", StudioStateLogic.reversedSelectionId(single, "only") { it.id })
    }

    @Test
    fun reversingAQueueFlipsOrderSelectsNewFirstAndKeepsSettings() {
        val a = entry("a", FilmSettingsRules.defaults.copy(frameSeed = 1, cropX = 0.2, rotation = 1))
        val b = entry("b", FilmSettingsRules.defaults.copy(frameSeed = 2, zoom = 1.5))
        val c = entry("c", FilmSettingsRules.defaults.copy(frameSeed = 3, cropY = -0.3))
        val queue = listOf(a, b, c)

        val reversed = StudioStateLogic.reverseQueue(queue)
        val nextSelected = StudioStateLogic.reversedSelectionId(queue, "a") { it.id }

        assertEquals(listOf("c", "b", "a"), reversed.map { it.id })
        assertEquals("c", nextSelected)
        assertEquals(-0.3, reversed[0].settings.cropY, 0.0)
        assertEquals(1, reversed[2].settings.rotation)
        // Reversing twice restores the original order and first selection.
        val restored = StudioStateLogic.reverseQueue(reversed)
        assertEquals(listOf("a", "b", "c"), restored.map { it.id })
        assertEquals("a", StudioStateLogic.reversedSelectionId(reversed, nextSelected) { it.id })
    }

    @Test
    fun moveQueueItemReordersUpAndDownAndRejectsInvalidMoves() {
        val queue = listOf(entry("a"), entry("b"), entry("c"), entry("d"))

        val movedDown = StudioStateLogic.moveQueueItem(queue, 0, 2)
        assertEquals(listOf("b", "c", "a", "d"), movedDown.map { it.id })
        assertEquals(listOf("a", "b", "c", "d"), queue.map { it.id })

        val movedUp = StudioStateLogic.moveQueueItem(movedDown, 3, 1)
        assertEquals(listOf("b", "d", "c", "a"), movedUp.map { it.id })

        assertTrue(StudioStateLogic.moveQueueItem(queue, 1, 1) === queue)
        assertTrue(StudioStateLogic.moveQueueItem(queue, -1, 2) === queue)
        assertTrue(StudioStateLogic.moveQueueItem(queue, 1, 4) === queue)
    }

    @Test
    fun dragSwapTargetRespectsMidpointAndCompensatesOffset() {
        val slots = listOf(
            StudioStateLogic.QueueItemSlot(index = 0, offset = 0, size = 70),
            StudioStateLogic.QueueItemSlot(index = 1, offset = 70, size = 70),
            StudioStateLogic.QueueItemSlot(index = 2, offset = 140, size = 70),
        )

        // Not yet past slot 1's center (105): 0 + 40 + 35 = 75 -> no swap.
        assertNull(StudioStateLogic.findDragSwapTarget(slots[0], 40f, slots))
        // Zero drag or dragging past outer bounds -> no swap.
        assertNull(StudioStateLogic.findDragSwapTarget(slots[0], 0f, slots))
        assertNull(StudioStateLogic.findDragSwapTarget(slots[0], -80f, slots))
        assertNull(StudioStateLogic.findDragSwapTarget(slots[2], 80f, slots))

        // Drag slot 0 down past slot 1's center (0 + 72 + 35 = 107 > 105).
        val downOne = StudioStateLogic.findDragSwapTarget(slots[0], 72f, slots)!!
        assertEquals(1, downOne.first.index)
        assertEquals(2f, downOne.second, 0.001f)

        // Fast drag of slot 0 past slot 2's center (0 + 160 + 35 = 195 > 175).
        val downTwo = StudioStateLogic.findDragSwapTarget(slots[0], 160f, slots)!!
        assertEquals(2, downTwo.first.index)
        assertEquals(20f, downTwo.second, 0.001f)

        // Drag slot 2 up past slot 1's center (140 - 72 + 35 = 103 < 105).
        val upOne = StudioStateLogic.findDragSwapTarget(slots[2], -72f, slots)!!
        assertEquals(1, upOne.first.index)
        assertEquals(-2f, upOne.second, 0.001f)

        // Fast drag of slot 2 past slot 0's center (140 - 160 + 35 = 15 < 35).
        val upTwo = StudioStateLogic.findDragSwapTarget(slots[2], -160f, slots)!!
        assertEquals(0, upTwo.first.index)
        assertEquals(-20f, upTwo.second, 0.001f)
    }

    // ------------------------------------------------------------ undo stack

    @Test
    fun undoKeepsFortySteps() {
        val stack = ArrayDeque<FilmSettings>()
        for (i in 1..100) {
            StudioStateLogic.pushUndo(stack, FilmSettingsRules.defaults.copy(frameSeed = i))
        }
        assertEquals(40, stack.size)
        // The oldest 60 were dropped, so the stack starts at frameSeed 61.
        assertEquals(61, stack.first().frameSeed)
        assertEquals(100, stack.last().frameSeed)
    }

    @Test
    fun exactlyFortyStepsAreKept() {
        val stack = ArrayDeque<FilmSettings>()
        for (i in 1..40) {
            StudioStateLogic.pushUndo(stack, FilmSettingsRules.defaults.copy(frameSeed = i))
        }
        assertEquals(40, stack.size)
        assertEquals(1, stack.first().frameSeed)
    }

    @Test
    fun anIdenticalStateIsNotPushedTwice() {
        val stack = ArrayDeque<FilmSettings>()
        val state = FilmSettingsRules.defaults.copy(frameSeed = 7)
        StudioStateLogic.pushUndo(stack, state)
        StudioStateLogic.pushUndo(stack, state.copy())
        assertEquals(1, stack.size)
    }

    @Test
    fun undoPopsTheMostRecentState() {
        val stack = ArrayDeque<FilmSettings>()
        StudioStateLogic.pushUndo(stack, FilmSettingsRules.defaults.copy(frameSeed = 1))
        StudioStateLogic.pushUndo(stack, FilmSettingsRules.defaults.copy(frameSeed = 2))
        assertEquals(2, StudioStateLogic.popUndo(stack)?.frameSeed)
        assertEquals(1, StudioStateLogic.popUndo(stack)?.frameSeed)
        assertNull(StudioStateLogic.popUndo(stack))
    }

    // ------------------------------------------------------ applyStyleToAll

    @Test
    fun applyStyleToAllKeepsEachPhotosPrivateFields() {
        val source = FilmSettingsRules.defaults.copy(
            stockId = "fujifilm_velvia_100",
            format = "120_6x6",
            gate = "eared",
            holes = "black",
            edgeText = "SHARED",
            frameSeed = 999,
            cropX = 0.5,
            cropY = -0.5,
            zoom = 2.5,
            orientation = "landscape",
            rotation = 3,
        )
        val own = FilmSettingsRules.defaults.copy(
            frameSeed = 42,
            cropX = -0.25,
            cropY = 0.75,
            zoom = 1.25,
            orientation = "portrait",
            rotation = 1,
        )
        val queue = listOf(entry("selected"), entry("other", own))
        val changed = StudioStateLogic.applyStyleToAll(queue, "selected", source)

        assertEquals(1, changed.size)
        val merged = changed[0].second
        // The shared look arrives.
        assertEquals("fujifilm_velvia_100", merged.stockId)
        assertEquals("120_6x6", merged.format)
        assertEquals("eared", merged.gate)
        assertEquals("black", merged.holes)
        assertEquals("SHARED", merged.edgeText)
        // The per-photo fields survive.
        assertEquals(42, merged.frameSeed)
        assertEquals(-0.25, merged.cropX, 0.0)
        assertEquals(0.75, merged.cropY, 0.0)
        assertEquals(1.25, merged.zoom, 0.0)
        assertEquals("portrait", merged.orientation)
        assertEquals(1, merged.rotation)
    }

    @Test
    fun applyStyleToAllSkipsTheSelectedPhoto() {
        // The source must differ from the others, or nothing is reported changed.
        val source = FilmSettingsRules.defaults.copy(edgeText = "SHARED")
        val queue = listOf(entry("a"), entry("b"), entry("c"))
        val changed = StudioStateLogic.applyStyleToAll(queue, "b", source)
        assertEquals(listOf("a", "c"), changed.map { it.first })
    }

    @Test
    fun applyStyleToAllReportsOnlyPhotosThatActuallyChange() {
        val source = FilmSettingsRules.defaults.copy(edgeText = "X")
        val same = FilmSettingsRules.defaults.copy(edgeText = "X")
        val queue = listOf(entry("selected"), entry("identical", same))
        assertTrue(StudioStateLogic.applyStyleToAll(queue, "selected", source).isEmpty())
    }

    @Test
    fun thePrivateFieldListIsTheDesktopOne() {
        assertEquals(
            listOf("frameSeed", "cropX", "cropY", "zoom", "orientation", "rotation"),
            StudioStateLogic.perPhotoFields,
        )
    }

    // ----------------------------------------------------------- jpeg holes

    @Test
    fun jpegWithTransparentHolesBecomesWhite() {
        val settings = FilmSettingsRules.defaults.copy(exportFormat = "jpeg", holes = "transparent")
        assertEquals("white", StudioStateLogic.resolveExportSettings(settings).holes)
    }

    @Test
    fun pngKeepsTransparentHoles() {
        val settings = FilmSettingsRules.defaults.copy(exportFormat = "png", holes = "transparent")
        assertEquals("transparent", StudioStateLogic.resolveExportSettings(settings).holes)
    }

    @Test
    fun jpegWithWhiteHolesIsUnchanged() {
        val settings = FilmSettingsRules.defaults.copy(exportFormat = "jpeg", holes = "white")
        assertEquals(settings, StudioStateLogic.resolveExportSettings(settings))
    }

    @Test
    fun everyOtherCombinationIsUnchanged() {
        for (format in listOf("jpeg", "png", "tiff")) {
            for (holes in listOf("white", "black", "transparent")) {
                val settings = FilmSettingsRules.defaults.copy(exportFormat = format, holes = holes)
                val expected = if (format == "jpeg" && holes == "transparent") "white" else holes
                assertEquals("$format/$holes", expected, StudioStateLogic.resolveExportSettings(settings).holes)
            }
        }
    }

    // -------------------------------------------------- export decode size

    private fun layoutFor(settings: FilmSettings, image: ImageSize) =
        FilmLayoutEngine.computeLayout(settings.toInput(), image, catalog, marks)

    @Test
    fun exportSourceSizeNeverExceedsTheOriginal() {
        val image = ImageSize(6000, 4000)
        val layout = layoutFor(FilmSettingsRules.defaults, image)
        val (w, h) = StudioStateLogic.exportSourceSize(layout, 1600, 1480, image.width, image.height)
        assertTrue("width $w", w <= image.width)
        assertTrue("height $h", h <= image.height)
        assertTrue(w >= 1 && h >= 1)
    }

    @Test
    fun aTinyOutputNeedsNoMoreThanTheProxyFloor() {
        val image = ImageSize(6000, 4000)
        val layout = layoutFor(FilmSettingsRules.defaults, image)
        val (w, h) = StudioStateLogic.exportSourceSize(layout, 400, 370, image.width, image.height)
        // The proxy floor is 512 / longest side, and images.cjs:90 ceils both
        // sides: ceil(6000 * 512/6000) x ceil(4000 * 512/6000).
        assertEquals(512, w)
        assertEquals(342, h)
    }

    @Test
    fun aLargeOutputAsksForMoreSourcePixels() {
        val image = ImageSize(6000, 4000)
        val layout = layoutFor(FilmSettingsRules.defaults, image)
        val small = StudioStateLogic.exportSourceSize(layout, 800, 740, image.width, image.height)
        val large = StudioStateLogic.exportSourceSize(layout, 6000, 5550, image.width, image.height)
        assertTrue("a bigger output needs more source", large.first > small.first)
        // scale = 0.963546 at 6000 px wide, so the decode is 5782, not the full 6000.
        assertEquals(5782, large.first)
        assertEquals(3855, large.second)
        assertEquals(771, small.first)
        assertEquals(514, small.second)
    }

    @Test
    fun aSmallOriginalIsNeverUpscaled() {
        val image = ImageSize(300, 200)
        val layout = layoutFor(FilmSettingsRules.defaults, image)
        val (w, h) = StudioStateLogic.exportSourceSize(layout, 4000, 3700, image.width, image.height)
        assertEquals(image.width, w)
        assertEquals(image.height, h)
    }

    @Test
    fun exportSourceSizeIsAtLeastOnePixel() {
        val image = ImageSize(1, 1)
        val layout = layoutFor(FilmSettingsRules.defaults, image)
        val (w, h) = StudioStateLogic.exportSourceSize(layout, 10, 10, image.width, image.height)
        assertEquals(1, w)
        assertEquals(1, h)
    }

    @Test
    fun zoomingInAsksForMoreSourcePixels() {
        val image = ImageSize(6000, 4000)
        val plain = layoutFor(FilmSettingsRules.defaults, image)
        val zoomed = layoutFor(FilmSettingsRules.defaults.copy(zoom = 3.0), image)
        val a = StudioStateLogic.exportSourceSize(plain, 2000, 1850, image.width, image.height)
        val b = StudioStateLogic.exportSourceSize(zoomed, 2000, 1850, image.width, image.height)
        assertTrue("zoom must raise the decode size", b.first >= a.first)
    }

    // ------------------------------------------------------- preview sizing

    @Test
    fun previewSizeIs1600NormallyAnd800ForADraft() {
        val image = ImageSize(6000, 4000)
        val layout = layoutFor(FilmSettingsRules.defaults, image)
        val crisp = StudioStateLogic.previewSize(layout, quick = false)
        val draft = StudioStateLogic.previewSize(layout, quick = true)
        assertEquals(1600, maxOf(crisp.first, crisp.second))
        assertEquals(800, maxOf(draft.first, draft.second))
    }

    @Test
    fun aSmallCanvasIsNotUpscaled() {
        val image = ImageSize(6000, 4000)
        val layout = layoutFor(FilmSettingsRules.defaults, image)
        // A preview never exceeds the native output, so a small surface stays small.
        val (w, h) = StudioStateLogic.previewSize(layout, quick = false)
        assertTrue(w <= layout.out.width)
        assertTrue(h <= layout.out.height)
    }

    @Test
    fun croppedFollowsTheDesktopThreshold() {
        assertFalse(StudioStateLogic.isCropped(36.0, 24.0, 6000, 4000, 1.0))
        assertTrue("a zoom past 1.001 is cropped", StudioStateLogic.isCropped(36.0, 24.0, 6000, 4000, 1.01))
        assertTrue("a different ratio is cropped", StudioStateLogic.isCropped(36.0, 24.0, 6000, 6000, 1.0))
        // Within 1.5 % of the gate ratio is not cropped.
        assertFalse(StudioStateLogic.isCropped(36.0, 24.0, 6000, 4000, 1.0005))
    }

    // ------------------------------------------------------ batch numbering

    @Test
    fun batchFrameNumbersAdvanceAndWrapInside99() {
        assertEquals(1, StudioStateLogic.batchFrameNumber(1, 0))
        assertEquals(2, StudioStateLogic.batchFrameNumber(1, 1))
        assertEquals(99, StudioStateLogic.batchFrameNumber(1, 98))
        assertEquals(1, StudioStateLogic.batchFrameNumber(1, 99))
        assertEquals(2, StudioStateLogic.batchFrameNumber(1, 100))
    }

    @Test
    fun batchFrameNumbersStartFromTheCurrentNumber() {
        assertEquals(10, StudioStateLogic.batchFrameNumber(10, 0))
        assertEquals(11, StudioStateLogic.batchFrameNumber(10, 1))
        assertEquals(1, StudioStateLogic.batchFrameNumber(99, 1))
    }

    @Test
    fun aZeroStartIsTreatedAsOne() {
        assertEquals(1, StudioStateLogic.batchFrameNumber(0, 0))
        assertEquals(2, StudioStateLogic.batchFrameNumber(0, 1))
    }

    // -------------------------------------------------------------- recipes

    @Test
    fun aRecipeStoresTheLookWithoutTheComposition() {
        val settings = FilmSettingsRules.defaults.copy(cropX = 0.4, cropY = -0.6, zoom = 2.2, edgeText = "K")
        val stored = StudioStateLogic.recipeSettings(settings)
        assertEquals(0.0, stored.cropX, 0.0)
        assertEquals(0.0, stored.cropY, 0.0)
        assertEquals(1.0, stored.zoom, 0.0)
        assertEquals("K", stored.edgeText)
    }

    @Test
    fun applyingARecipeKeepsThePhotosOwnFrameAndComposition() {
        val recipe = FilmSettingsRules.defaults.copy(stockId = "kodak_tmax_100", cropX = 0.0, cropY = 0.0, zoom = 1.0)
        val own = FilmSettingsRules.defaults.copy(frameSeed = 33, cropX = 0.2, cropY = -0.3, zoom = 1.7)
        val applied = StudioStateLogic.applyRecipeSettings(recipe, own)
        assertEquals("kodak_tmax_100", applied.stockId)
        assertEquals(33, applied.frameSeed)
        assertEquals(0.2, applied.cropX, 0.0)
        assertEquals(-0.3, applied.cropY, 0.0)
        assertEquals(1.7, applied.zoom, 0.0)
    }

    @Test
    fun theDefaultRecipeNameIsCappedAtForty() {
        assertEquals("Portra 400 · 135 全画幅", StudioStateLogic.defaultRecipeName("Portra 400", "135 全画幅"))
        assertEquals(40, StudioStateLogic.defaultRecipeName("x".repeat(60), "y".repeat(60)).length)
    }

    // ------------------------------------------------------ discrete changes

    @Test
    fun resetKeepsTheFrameSeed() {
        val own = FilmSettingsRules.defaults.copy(frameSeed = 55, edgeText = "OLD", zoom = 2.0)
        val reset = StudioStateLogic.resetSettings(FilmSettingsRules.defaults, own)
        assertEquals(55, reset.frameSeed)
        assertEquals("", reset.edgeText)
        assertEquals(1.0, reset.zoom, 0.0)
    }

    @Test
    fun rotateClearsTheCompositionAndWraps() {
        val settings = FilmSettingsRules.defaults.copy(rotation = 3, cropX = 0.3, cropY = 0.4, zoom = 2.0)
        val rotated = StudioStateLogic.rotatedSettings(settings)
        assertEquals(0, rotated.rotation)
        assertEquals(0.0, rotated.cropX, 0.0)
        assertEquals(0.0, rotated.cropY, 0.0)
        assertEquals(1.0, rotated.zoom, 0.0)
        assertEquals(1, StudioStateLogic.rotatedSettings(FilmSettingsRules.defaults).rotation)
    }

    @Test
    fun changingTheFormatClearsTheComposition() {
        val current = FilmSettingsRules.defaults.copy(cropX = 0.5, cropY = -0.5, zoom = 2.0)
        val next = current.copy(format = "120_6x6")
        val result = StudioStateLogic.settingsAfterDiscreteChange(current, next, "120")
        assertEquals(0.0, result.cropX, 0.0)
        assertEquals(0.0, result.cropY, 0.0)
        assertEquals(1.0, result.zoom, 0.0)
    }

    @Test
    fun changingRotationOrOrientationClearsTheComposition() {
        val current = FilmSettingsRules.defaults.copy(cropX = 0.5, zoom = 2.0)
        assertEquals(0.0, StudioStateLogic.settingsAfterDiscreteChange(current, current.copy(rotation = 1), "135").cropX, 0.0)
        assertEquals(
            1.0,
            StudioStateLogic.settingsAfterDiscreteChange(current, current.copy(orientation = "portrait"), "135").zoom,
            0.0,
        )
    }

    @Test
    fun anUnrelatedChangeKeepsTheComposition() {
        val current = FilmSettingsRules.defaults.copy(cropX = 0.5, cropY = -0.25, zoom = 2.0)
        val result = StudioStateLogic.settingsAfterDiscreteChange(current, current.copy(edgeText = "X"), "135")
        assertEquals(0.5, result.cropX, 0.0)
        assertEquals(-0.25, result.cropY, 0.0)
        assertEquals(2.0, result.zoom, 0.0)
    }

    @Test
    fun aCineOrFullWidthFormatForcesTheStripView() {
        val current = FilmSettingsRules.defaults
        assertEquals(
            "strip",
            StudioStateLogic.settingsAfterDiscreteChange(current, current.copy(format = "8_super"), "cine").view,
        )
        assertEquals(
            "strip",
            StudioStateLogic.settingsAfterDiscreteChange(current, current.copy(format = "135_sprocket"), "135").view,
        )
        assertEquals(
            "filed",
            StudioStateLogic.settingsAfterDiscreteChange(current, current.copy(view = "filed"), "120").view,
        )
    }

    // ----------------------------------------------------------- crop draft

    private fun sceneFor(settings: FilmSettings, image: ImageSize) =
        MaterialParams.sceneFor(layoutFor(settings, image), image)

    @Test
    fun enteringCropStartsFromThePhotosComposition() {
        val settings = FilmSettingsRules.defaults.copy(zoom = 1.5, cropX = 0.25, cropY = -0.4)
        val draft = StudioStateLogic.enterCrop("p1", settings)
        assertEquals("p1", draft.photoId)
        assertEquals(1.5, draft.settings.zoom, 0.0)
        assertEquals(0.25, draft.settings.cropX, 0.0)
        assertEquals(-0.4, draft.settings.cropY, 0.0)
        assertTrue(draft.history.isEmpty())
    }

    @Test
    fun cropUndoKeepsFortySteps() {
        var draft = StudioStateLogic.enterCrop("p1", FilmSettingsRules.defaults)
        for (i in 1..60) {
            draft = draft.copy(settings = CropSettings(1.0 + i * 0.01, 0.0, 0.0))
            draft = StudioStateLogic.pushCropUndo(draft)
        }
        assertEquals(40, draft.history.size)
    }

    @Test
    fun cropUndoRestoresThePreviousComposition() {
        // A draft starts with an empty history, so the first remember() has to
        // record the starting composition before a later one can be undone.
        var draft = StudioStateLogic.enterCrop("p1", FilmSettingsRules.defaults.copy(zoom = 1.5))
        draft = StudioStateLogic.pushCropUndo(draft)
        draft = draft.copy(settings = CropSettings(2.0, 0.3, -0.3))
        draft = StudioStateLogic.pushCropUndo(draft)
        val undone = StudioStateLogic.undoCrop(draft)
        assertEquals(2.0, undone.settings.zoom, 0.0)
        assertEquals(1.5, StudioStateLogic.undoCrop(undone).settings.zoom, 0.0)
    }

    @Test
    fun cropUndoOnAnEmptyHistoryIsANoOp() {
        val draft = StudioStateLogic.enterCrop("p1", FilmSettingsRules.defaults)
        assertEquals(draft, StudioStateLogic.undoCrop(draft))
    }

    @Test
    fun resettingTheCropIsUndoable() {
        var draft = StudioStateLogic.enterCrop("p1", FilmSettingsRules.defaults.copy(zoom = 2.0, cropX = 0.5))
        draft = StudioStateLogic.resetCrop(draft)
        assertEquals(1.0, draft.settings.zoom, 0.0)
        assertEquals(0.0, draft.settings.cropX, 0.0)
        assertEquals(1, draft.history.size)
        assertEquals(2.0, StudioStateLogic.undoCrop(draft).settings.zoom, 0.0)
    }

    @Test
    fun committingACropWritesOnlyTheComposition() {
        val settings = FilmSettingsRules.defaults.copy(edgeText = "KEEP", zoom = 1.0)
        val draft = StudioStateLogic.CropDraft("p1", CropSettings(2.0, 0.4, -0.4))
        val committed = StudioStateLogic.commitCrop(settings, draft)
        assertEquals(2.0, committed.zoom, 0.0)
        assertEquals(0.4, committed.cropX, 0.0)
        assertEquals(-0.4, committed.cropY, 0.0)
        assertEquals("KEEP", committed.edgeText)
    }

    @Test
    fun togglingThirdsFlipsTheFlag() {
        val draft = StudioStateLogic.enterCrop("p1", FilmSettingsRules.defaults)
        assertFalse(draft.showThirds)
        assertTrue(draft.copy(showThirds = true).showThirds)
    }

    // -------------------------------------------------------- pan and zoom

    @Test
    fun draftPanMatchesCropMath() {
        val image = ImageSize(6000, 4000)
        val settings = FilmSettingsRules.defaults.copy(zoom = 2.0)
        val scene = sceneFor(settings, image)
        val draft = StudioStateLogic.enterCrop("p1", settings)
        val moved = StudioStateLogic.panCrop(scene, draft, 60.0, -30.0, 42.295011158303936)
        val expected = CropMath.pan(scene, CropSettings(2.0, 0.0, 0.0), 60.0, -30.0, 42.295011158303936)
        assertEquals(expected.cropX, moved.settings.cropX, 0.0)
        assertEquals(expected.cropY, moved.settings.cropY, 0.0)
        // A pan never changes the zoom.
        assertEquals(2.0, moved.settings.zoom, 0.0)
    }

    @Test
    fun draftZoomMatchesCropMath() {
        val image = ImageSize(6000, 4000)
        val settings = FilmSettingsRules.defaults.copy(zoom = 1.5, cropX = 0.15, cropY = -0.2)
        val scene = sceneFor(settings, image)
        val draft = StudioStateLogic.enterCrop("p1", settings)
        val point = listOf(scene.photoCenter[0] + 3.5, scene.photoCenter[1] - 2.25)
        val zoomed = StudioStateLogic.zoomCrop(scene, draft, 1.8, point)
        val expected = CropMath.zoom(scene, CropSettings(1.5, 0.15, -0.2), 1.8, point)
        assertEquals(expected.zoom, zoomed.settings.zoom, 0.0)
        assertEquals(expected.cropX, zoomed.settings.cropX, 0.0)
        assertEquals(expected.cropY, zoomed.settings.cropY, 0.0)
    }

    @Test
    fun draftZoomClampsToTheAllowedRange() {
        val image = ImageSize(6000, 4000)
        val settings = FilmSettingsRules.defaults
        val scene = sceneFor(settings, image)
        val draft = StudioStateLogic.enterCrop("p1", settings)
        assertEquals(3.0, StudioStateLogic.zoomCrop(scene, draft, 9.0, null).settings.zoom, 0.0)
        assertEquals(1.0, StudioStateLogic.zoomCrop(scene, draft, 0.2, null).settings.zoom, 0.0)
    }

    @Test
    fun aDraftGestureNeverTouchesThePhotoSettings() {
        val settings = FilmSettingsRules.defaults.copy(zoom = 1.5, cropX = 0.2, cropY = -0.2)
        val image = ImageSize(6000, 4000)
        val scene = sceneFor(settings, image)
        var draft = StudioStateLogic.enterCrop("p1", settings)
        draft = StudioStateLogic.zoomCrop(scene, draft, 2.5, null)
        draft = StudioStateLogic.panCrop(scene, draft, 100.0, 100.0, 40.0)
        // The photo's own settings are untouched until commitCrop.
        assertEquals(1.5, settings.zoom, 0.0)
        assertNotEquals(draft.settings.zoom, settings.zoom)
    }
}
