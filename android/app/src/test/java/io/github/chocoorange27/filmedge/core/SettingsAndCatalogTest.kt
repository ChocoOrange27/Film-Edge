package io.github.chocoorange27.filmedge.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.BeforeClass
import org.junit.Test

/** Settings normalisation and catalog integrity. */
class SettingsAndCatalogTest {
    companion object {
        private lateinit var catalog: Catalog

        @JvmStatic
        @BeforeClass
        fun load() {
            catalog = Catalog.parse(TestResources.readCatalog())
        }
    }

    private fun normalize(input: FilmSettingsInput? = null) =
        FilmSettingsRules.normalize(input, catalog)

    // ------------------------------------------------------------------ catalog

    @Test
    fun catalogHoldsSixteenFormatsAndTwentyNineStocks() {
        assertEquals(16, catalog.formats.size)
        assertEquals(29, catalog.stocks.size)
    }

    @Test
    fun everyFormatAndStockIsWellFormed() {
        val formatIds = catalog.formats.map { it.id }
        assertEquals(formatIds.distinct().size, formatIds.size)
        for (format in catalog.formats) {
            assertTrue("${format.id} film", format.film > 0)
            assertTrue("${format.id} across", format.across > 0)
            assertTrue("${format.id} along", format.along > 0)
            assertTrue("${format.id} families", format.families.isNotEmpty())
            assertTrue("${format.id} group", format.group in listOf("135", "120", "cine"))
        }
        val stockIds = catalog.stocks.map { it.id }
        assertEquals(stockIds.distinct().size, stockIds.size)
        for (stock in catalog.stocks) {
            assertEquals("${stock.id} ink135", 3, stock.look.ink135.size)
            assertEquals("${stock.id} ink120", 3, stock.look.ink120.size)
            assertEquals("${stock.id} edgeWords", 2, stock.edgeWords.size)
            assertTrue("${stock.id} k135", stock.look.k135.isNotEmpty())
            assertTrue("${stock.id} k120", stock.look.k120.isNotEmpty())
        }
    }

    @Test
    fun everyFormatProducesALayout() {
        val fonts = OtfTextWidthMeasurer.loadDirectory(TestResources.fontDirectory())
        val marks = Marks(catalog, Glyphs(catalog.faces), FontSetMeasurer(fonts))
        for (format in catalog.formats) {
            for (rotation in 0..3) {
                val L = FilmLayoutEngine.computeLayout(
                    FilmSettingsInput(format = format.id, rotation = rotation.toDouble()),
                    ImageSize(6000, 4000),
                    catalog,
                    marks,
                )
                assertTrue("${format.id}/$rotation width", L.out.width > 0)
                assertTrue("${format.id}/$rotation height", L.out.height > 0)
                // The film-to-canvas affine is a pure rotation, never a reflection.
                val det = L.matrix[0] * L.matrix[3] - L.matrix[1] * L.matrix[2]
                assertEquals("${format.id}/$rotation determinant", 1.0, det, 1e-9)
                if (format.group == "cine") {
                    assertTrue("${format.id} holed", L.holed)
                    assertTrue("${format.id} no edge", L.edge.isEmpty())
                    assertTrue("${format.id} no date", L.date.isEmpty())
                }
            }
        }
    }

    @Test
    fun everyStockProducesAMaterial() {
        val fonts = OtfTextWidthMeasurer.loadDirectory(TestResources.fontDirectory())
        val marks = Marks(catalog, Glyphs(catalog.faces), FontSetMeasurer(fonts))
        for (stock in catalog.stocks) {
            val L = FilmLayoutEngine.computeLayout(
                FilmSettingsInput(stockId = stock.id),
                ImageSize(6000, 4000),
                catalog,
                marks,
            )
            val colour = FilmMaterial.filmMaterial(L)
            assertEquals("${stock.id} rebate", 3, colour.rebate.size)
            assertEquals("${stock.id} ink", 3, colour.ink.size)
            assertEquals("${stock.id} fog", 3, colour.fog.size)
            assertEquals("${stock.id} wall", 3, colour.wall.size)
        }
    }

    // ----------------------------------------------------------------- defaults

    @Test
    fun anEmptyInputYieldsTheDesktopDefaults() {
        val s = normalize()
        assertEquals(FilmSettingsRules.defaults, s)
    }

    @Test
    fun defaultsMatchTheDesktopConstants() {
        val d = FilmSettingsRules.defaults
        assertEquals("kodak_portra_400", d.stockId)
        assertEquals("135", d.format)
        assertEquals("strip", d.view)
        assertEquals("auto", d.gate)
        assertEquals("white", d.holes)
        assertEquals(42, d.cameraSeed)
        assertEquals(1, d.frameSeed)
        assertEquals(1, d.frameNumber)
        assertEquals(0, d.rotation)
        assertEquals("auto", d.orientation)
        assertEquals("auto", d.perforation)
        assertEquals("", d.edgeText)
        assertTrue(d.showText)
        assertEquals(1.0, d.edgeBrightness, 0.0)
        assertEquals(1.0, d.fog, 0.0)
        assertEquals(0.0, d.leaks, 0.0)
        assertEquals(0.0, d.cropX, 0.0)
        assertEquals(0.0, d.cropY, 0.0)
        assertEquals(1.0, d.zoom, 0.0)
        assertFalse(d.dateEnabled)
        assertEquals("lcd", d.dateStyle)
        assertEquals("'26 11 16", d.dateText)
        assertEquals("frame", d.datePlacement)
        assertEquals("br", d.dateCorner)
        assertEquals(1.0, d.dateSize, 0.0)
        assertEquals(1.0, d.dateBrightness, 0.0)
        assertEquals("jpeg", d.exportFormat)
        assertEquals(95, d.quality)
        assertEquals(0, d.longEdge)
        assertTrue(d.autoNumber)
        assertEquals("_film-edge", d.exportSuffix)
    }

    // ------------------------------------------------------------------ clamping

    @Test
    fun numericFieldsAreClampedToTheirLimits() {
        val s = normalize(
            FilmSettingsInput(
                cameraSeed = 9.0e18,
                frameSeed = -5.0,
                frameNumber = 10000.0,
                rotation = 9.0,
                edgeBrightness = 0.01,
                fog = 99.0,
                leaks = -1.0,
                cropX = -7.0,
                cropY = 7.0,
                zoom = 0.0,
                dateSize = 0.0,
                dateBrightness = 99.0,
                quality = 1.0,
                longEdge = 1.0e9,
            )
        )
        assertEquals(2147483647, s.cameraSeed)
        assertEquals(0, s.frameSeed)
        assertEquals(99, s.frameNumber)
        assertEquals(3, s.rotation)
        assertEquals(0.2, s.edgeBrightness, 0.0)
        assertEquals(4.0, s.fog, 0.0)
        assertEquals(0.0, s.leaks, 0.0)
        assertEquals(-1.0, s.cropX, 0.0)
        assertEquals(1.0, s.cropY, 0.0)
        assertEquals(1.0, s.zoom, 0.0)
        assertEquals(0.4, s.dateSize, 0.0)
        assertEquals(3.0, s.dateBrightness, 0.0)
        assertEquals(40, s.quality)
        assertEquals(30000, s.longEdge)
    }

    @Test
    fun nonFiniteNumbersFallBackToTheDefault() {
        val s = normalize(
            FilmSettingsInput(cameraSeed = Double.POSITIVE_INFINITY, zoom = Double.NaN, fog = Double.NEGATIVE_INFINITY)
        )
        assertEquals(42, s.cameraSeed)
        assertEquals(1.0, s.zoom, 0.0)
        assertEquals(1.0, s.fog, 0.0)
    }

    @Test
    fun roundingFollowsMathRoundHalfUp() {
        // Math.round rounds .5 towards +infinity, unlike Kotlin's roundToInt.
        assertEquals(3, normalize(FilmSettingsInput(rotation = 2.5)).rotation)
        assertEquals(1, normalize(FilmSettingsInput(rotation = 0.5)).rotation)
        assertEquals(43, normalize(FilmSettingsInput(cameraSeed = 42.5)).cameraSeed)
        assertEquals(42, normalize(FilmSettingsInput(cameraSeed = 42.4)).cameraSeed)
    }

    // ----------------------------------------------------------------- validation

    @Test
    fun anUnknownStockOrFormatFallsBackToTheDefault() {
        val s = normalize(FilmSettingsInput(stockId = "not_a_stock", format = "not_a_format"))
        assertEquals("kodak_portra_400", s.stockId)
        assertEquals("135", s.format)
    }

    @Test
    fun anUnknownOptionKeepsTheDefault() {
        val s = normalize(
            FilmSettingsInput(
                view = "bad", gate = "bad", holes = "bad", orientation = "bad",
                perforation = "bad", dateStyle = "bad", datePlacement = "bad",
                dateCorner = "bad", exportFormat = "bad",
            )
        )
        assertEquals("strip", s.view)
        assertEquals("auto", s.gate)
        assertEquals("white", s.holes)
        assertEquals("auto", s.orientation)
        assertEquals("auto", s.perforation)
        assertEquals("lcd", s.dateStyle)
        assertEquals("frame", s.datePlacement)
        assertEquals("br", s.dateCorner)
        assertEquals("jpeg", s.exportFormat)
    }

    @Test
    fun everyOfferedOptionIsAccepted() {
        for (option in FilmSettingsRules.options["view"]!!) {
            assertEquals(option, normalize(FilmSettingsInput(view = option)).view)
        }
        for (option in FilmSettingsRules.options["gate"]!!) {
            assertEquals(option, normalize(FilmSettingsInput(gate = option)).gate)
        }
        for (option in FilmSettingsRules.options["holes"]!!) {
            assertEquals(option, normalize(FilmSettingsInput(holes = option)).holes)
        }
        for (option in FilmSettingsRules.options["orientation"]!!) {
            assertEquals(option, normalize(FilmSettingsInput(orientation = option)).orientation)
        }
        for (option in FilmSettingsRules.options["perforation"]!!) {
            assertEquals(option, normalize(FilmSettingsInput(perforation = option)).perforation)
        }
        for (option in FilmSettingsRules.options["dateStyle"]!!) {
            assertEquals(option, normalize(FilmSettingsInput(dateStyle = option)).dateStyle)
        }
        for (option in FilmSettingsRules.options["datePlacement"]!!) {
            assertEquals(option, normalize(FilmSettingsInput(datePlacement = option)).datePlacement)
        }
        for (option in FilmSettingsRules.options["dateCorner"]!!) {
            assertEquals(option, normalize(FilmSettingsInput(dateCorner = option)).dateCorner)
        }
        for (option in FilmSettingsRules.options["exportFormat"]!!) {
            assertEquals(option, normalize(FilmSettingsInput(exportFormat = option)).exportFormat)
        }
    }

    @Test
    fun aBooleanOnlyAcceptsTrue() {
        assertTrue(normalize(FilmSettingsInput(showText = true)).showText)
        assertFalse(normalize(FilmSettingsInput(showText = "yes")).showText)
        assertFalse(normalize(FilmSettingsInput(showText = false)).showText)
        assertFalse(normalize(FilmSettingsInput(dateEnabled = false)).dateEnabled)
        assertTrue(normalize(FilmSettingsInput(dateEnabled = true)).dateEnabled)
        assertFalse(normalize(FilmSettingsInput(autoNumber = false)).autoNumber)
    }

    // ------------------------------------------------------------ text cleaning

    @Test
    fun edgeTextIsUppercasedAndTruncated() {
        assertEquals("MY ROLL", normalize(FilmSettingsInput(edgeText = "my roll")).edgeText)
        assertEquals("<SCRIPT>你好</SCRIPT>", normalize(FilmSettingsInput(edgeText = "<script>你好</script>")).edgeText)
        assertEquals(80, normalize(FilmSettingsInput(edgeText = "x".repeat(200))).edgeText.length)
    }

    @Test
    fun dateTextKeepsOnlyPrintableAscii() {
        assertEquals("'26 11 16", normalize(FilmSettingsInput(dateText = "'26 11 16")).dateText)
        assertEquals("abc", normalize(FilmSettingsInput(dateText = "a你好b\tc")).dateText.replace(" ", ""))
        assertEquals(48, normalize(FilmSettingsInput(dateText = "y".repeat(200))).dateText.length)
    }

    @Test
    fun exportSuffixDropsPathCharacters() {
        // The desktop regex removes < > : " / \ | ? * and control characters,
        // which leaves the dots of a traversal attempt behind.
        assertEquals("....photobad", normalize(FilmSettingsInput(exportSuffix = "../../photo:bad")).exportSuffix)
        assertEquals("_film-edge", normalize(FilmSettingsInput(exportSuffix = "///")).exportSuffix)
        assertEquals("_film-edge", normalize(FilmSettingsInput(exportSuffix = "")).exportSuffix)
        assertEquals(40, normalize(FilmSettingsInput(exportSuffix = "z".repeat(100))).exportSuffix.length)
    }

    // ------------------------------------------------------------- interactions

    @Test
    fun inputIsNeverMutated() {
        val input = FilmSettingsInput(format = "120_6x6", cameraSeed = 1.0, edgeText = "x")
        val before = input.copy()
        normalize(input)
        assertEquals(before, input)
    }

    @Test
    fun jpegWithTransparentHolesIsNotRewrittenByNormalize() {
        // images.cjs rewrites this in exportImage, not in settings().
        val s = normalize(FilmSettingsInput(exportFormat = "jpeg", holes = "transparent"))
        assertEquals("jpeg", s.exportFormat)
        assertEquals("transparent", s.holes)
    }

    @Test
    fun catalogLookupsResolveById() {
        assertNotNull(catalog.format("135"))
        assertNotNull(catalog.stock("cinestill_800t"))
        assertNull(catalog.format("nope"))
        assertNull(catalog.stock("nope"))
        assertEquals(16, FilmLayoutEngine.CINE.size + 11)
    }

    @Test
    fun surfaceBlockDividesEdgeBrightnessByMarkGainAndSerializesPayload() {
        val fonts = OtfTextWidthMeasurer.loadDirectory(TestResources.fontDirectory())
        val marks = Marks(catalog, Glyphs(catalog.faces), FontSetMeasurer(fonts))
        val image = ImageSize(6000, 4000)
        val layout = FilmLayoutEngine.computeLayout(
            FilmSettingsInput(
                stockId = "fujifilm_pro_400h",
                format = "135",
                edgeBrightness = 1.8,
                leaks = 1.5,
                longEdge = 2048.0,
            ),
            image,
            catalog,
            marks,
        )
        val exportDim = MaterialParams.exportSize(layout)
        assertEquals(2048, maxOf(exportDim.width, exportDim.height))
        val req = MaterialParams.nativeRenderRequest(
            L = layout,
            image = image,
            width = exportDim.width,
            height = exportDim.height,
            opaquePhoto = true,
            fullWidth = 2048,
            fullHeight = 1365,
            premultiplyAlpha = true,
        )
        assertEquals(20, req.surface.size)
        assertEquals(1.8 / FilmMaterial.MARK_GAIN, req.surface[1], 1e-12)
        assertEquals(1.5, req.surface[16], 1e-12)
        assertEquals(1.0, req.surface[19], 1e-12)
        val payload = MaterialParams.toPayloadJson(layout, req)
        assertTrue(payload.contains("\"params\""))
        assertTrue(payload.contains("\"surface\""))
        assertTrue(payload.contains("\"edge\""))
        assertTrue(payload.contains("\"blurMM\""))
    }
}
