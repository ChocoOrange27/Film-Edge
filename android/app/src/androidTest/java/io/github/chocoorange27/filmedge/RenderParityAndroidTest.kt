package io.github.chocoorange27.filmedge

import android.graphics.Bitmap
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.chocoorange27.filmedge.core.Catalog
import io.github.chocoorange27.filmedge.core.FilmLayout
import io.github.chocoorange27.filmedge.core.FilmLayoutEngine
import io.github.chocoorange27.filmedge.core.FilmSettingsInput
import io.github.chocoorange27.filmedge.core.FilmSettingsRules
import io.github.chocoorange27.filmedge.core.Glyphs
import io.github.chocoorange27.filmedge.core.Marks
import io.github.chocoorange27.filmedge.core.toInput
import io.github.chocoorange27.filmedge.data.AssetExtractor
import io.github.chocoorange27.filmedge.data.PhotoImporter
import io.github.chocoorange27.filmedge.ui.StudioStateLogic
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * End-to-end parity between the Vulkan compositor and the CPU fallback, plus
 * the transparency rules the export formats promise.
 *
 * Each case renders the bundled `demo-street.jpg` twice through the real
 * [NativeRenderer] -- once on the device's GPU and once with `forceCpu` -- and
 * compares the two. A device without a usable Vulkan compute queue only
 * verifies the CPU path and the hole rules.
 */
@RunWith(AndroidJUnit4::class)
class RenderParityAndroidTest {

    private lateinit var catalog: Catalog
    private lateinit var marks: Marks
    private lateinit var importer: PhotoImporter
    private lateinit var renderer: NativeRenderer
    private var backend: String = ""

    @Before
    fun setUp() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        catalog = AssetExtractor.loadCatalog(context)
        marks = Marks(catalog, Glyphs(catalog.faces), AssetExtractor.loadFontMeasurer(context))
        importer = PhotoImporter(context)
        renderer = NativeRenderer(context.assets, context.filesDir)
        val init = renderer.init()
        assertTrue("init failed: ${init.error}", init.usable)
        backend = init.backend
    }

    /** The six combinations the plan calls out. */
    private val cases = listOf(
        "portra-400-135" to FilmSettingsInput(format = "135", stockId = "kodak_portra_400"),
        "cinestill-800t-120" to FilmSettingsInput(format = "120_6x6", stockId = "cinestill_800t"),
        "velvia-100-6x6" to FilmSettingsInput(format = "120_6x6", stockId = "fujifilm_velvia_100"),
        "hp5-plus-half-date" to FilmSettingsInput(
            format = "135_half",
            stockId = "ilford_hp5_plus_400",
            dateEnabled = true,
        ),
        "super-8-neighbours" to FilmSettingsInput(format = "8_super", stockId = "kodak_vision3_50d"),
        "leaks" to FilmSettingsInput(format = "135", stockId = "kodak_portra_400", leaks = 2.5),
    )

    private data class Rendered(val bitmap: Bitmap, val layout: FilmLayout, val backend: String)

    private fun render(input: FilmSettingsInput, forceCpu: Boolean): Rendered {
        val record = kotlinx.coroutines.runBlocking { importer.loadDemoPhoto() }
        val layout = FilmLayoutEngine.computeLayout(input, record.imageSize, catalog, marks)
        val (width, height) = StudioStateLogic.previewSize(layout, quick = false)
        val source = kotlinx.coroutines.runBlocking { importer.getPreviewSource(record) }
        val out = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val result = renderer.render(
            layout = layout,
            source = source.bitmap,
            output = out,
            image = record.imageSize,
            opaquePhoto = !record.hasAlpha,
            forceCpu = forceCpu,
        )
        assertTrue("render failed: ${result.error}", result.ok)
        return Rendered(out, layout, result.backend)
    }

    /** Mean absolute difference per channel, in 0..255 units. */
    private fun meanDifference(a: Bitmap, b: Bitmap): Double {
        assertEquals("width", a.width, b.width)
        assertEquals("height", a.height, b.height)
        val rowA = IntArray(a.width)
        val rowB = IntArray(b.width)
        var total = 0L
        for (y in 0 until a.height) {
            a.getPixels(rowA, 0, a.width, 0, y, a.width, 1)
            b.getPixels(rowB, 0, b.width, 0, y, b.width, 1)
            for (x in 0 until a.width) {
                val pa = rowA[x]
                val pb = rowB[x]
                total += abs(((pa shr 16) and 0xFF) - ((pb shr 16) and 0xFF)).toLong()
                total += abs(((pa shr 8) and 0xFF) - ((pb shr 8) and 0xFF)).toLong()
                total += abs((pa and 0xFF) - (pb and 0xFF)).toLong()
            }
        }
        return total.toDouble() / (a.width.toLong() * a.height * 3L).toDouble()
    }

    @Test
    fun vulkanAndCpuAgreeOnEveryPlannedCase() {
        if (!backend.contains("vulkan")) {
            // Nothing to compare on a device without a Vulkan compute queue; the
            // CPU path is still exercised so a broken fallback fails here.
            for ((name, input) in cases) {
                val cpu = render(input, forceCpu = true)
                try {
                    assertTrue("$name produced no pixels", cpu.bitmap.width > 0 && cpu.bitmap.height > 0)
                } finally {
                    cpu.bitmap.recycle()
                }
            }
            return
        }
        for ((name, input) in cases) {
            val gpu = render(input, forceCpu = false)
            val cpu = render(input, forceCpu = true)
            try {
                assertEquals("$name must render on the GPU", "spektralab-vulkan", gpu.backend)
                assertEquals("$name must render on the CPU", "spektralab-cpu", cpu.backend)
                val difference = meanDifference(gpu.bitmap, cpu.bitmap)
                assertTrue("$name differs by $difference / 255", difference < 1.0)
            } finally {
                gpu.bitmap.recycle()
                cpu.bitmap.recycle()
            }
        }
    }

    @Test
    fun theCpuFallbackMatchesItselfBitForBit() {
        for ((name, input) in cases) {
            val first = render(input, forceCpu = true)
            val second = render(input, forceCpu = true)
            try {
                assertEquals("$name CPU render is not deterministic", 0.0, meanDifference(first.bitmap, second.bitmap), 0.0)
            } finally {
                first.bitmap.recycle()
                second.bitmap.recycle()
            }
        }
    }

    @Test
    fun transparentHolesAreClearAndJpegFallsBackToWarmWhite() {
        // PNG keeps the hole transparent; the hole's centre must be fully clear.
        val transparent = render(
            FilmSettingsInput(format = "135", stockId = "kodak_portra_400", holes = "transparent"),
            forceCpu = true,
        )
        val (hx, hy) = holeCentrePixel(transparent.layout, transparent.bitmap)
        try {
            val alpha = (transparent.bitmap.getPixel(hx, hy) ushr 24) and 0xFF
            assertEquals("PNG hole alpha at ($hx,$hy)", 0, alpha)
        } finally {
            transparent.bitmap.recycle()
        }

        // The same photo exported as JPEG coerces transparent holes to warm white.
        val jpegSettings = StudioStateLogic.resolveExportSettings(
            FilmSettingsRules.normalize(
                FilmSettingsInput(
                    format = "135",
                    stockId = "kodak_portra_400",
                    holes = "transparent",
                    exportFormat = "jpeg",
                ),
                catalog,
            ),
        )
        assertEquals("white", jpegSettings.holes)
        val white = render(jpegSettings.toInput(), forceCpu = true)
        try {
            val pixel = white.bitmap.getPixel(hx, hy)
            val alpha = (pixel ushr 24) and 0xFF
            val r = (pixel shr 16) and 0xFF
            val g = (pixel shr 8) and 0xFF
            val b = pixel and 0xFF
            assertEquals("JPEG hole must be opaque", 255, alpha)
            // #f6f4f0, with a small tolerance for film base light-table variation.
            assertTrue("JPEG hole red $r", abs(r - 0xF6) <= 16)
            assertTrue("JPEG hole green $g", abs(g - 0xF4) <= 16)
            assertTrue("JPEG hole blue $b", abs(b - 0xF0) <= 16)
        } finally {
            white.bitmap.recycle()
        }
    }

    /** Transforms the centre of an interior perforation from film mm to canvas pixels. */
    private fun holeCentrePixel(layout: FilmLayout, bitmap: Bitmap): Pair<Int, Int> {
        val m = layout.matrix
        for (h in layout.holes) {
            val s = h.s + h.w / 2.0
            val t = h.t + h.h / 2.0
            val xMm = m[0] * s + m[2] * t + m[4]
            val yMm = m[1] * s + m[3] * t + m[5]
            val px = ((xMm / layout.widthMM) * bitmap.width).roundToInt()
            val py = ((yMm / layout.heightMM) * bitmap.height).roundToInt()
            if (px in 2 until (bitmap.width - 2) && py in 2 until (bitmap.height - 2)) {
                return px to py
            }
        }
        throw AssertionError("expected at least one perforation inside canvas bounds")
    }
}
