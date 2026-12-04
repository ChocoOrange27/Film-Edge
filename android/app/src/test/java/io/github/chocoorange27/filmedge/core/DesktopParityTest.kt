package io.github.chocoorange27.filmedge.core

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.double
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.BeforeClass
import org.junit.Test
import java.io.File

/**
 * Replays the desktop baseline in `desktop-parity-fixtures.json` against the
 * Kotlin core and compares every exported value.
 */
class DesktopParityTest {
    companion object {
        private const val TOLERANCE = 1e-9

        private lateinit var fixtures: JsonObject
        private lateinit var catalog: Catalog
        private lateinit var marks: Marks
        private lateinit var fonts: Map<String, OtfTextWidthMeasurer>
        private lateinit var cases: List<JsonObject>
        private lateinit var cropCases: List<JsonObject>

        @JvmStatic
        @BeforeClass
        fun load() {
            fixtures = Json.parseToJsonElement(
                TestResources.read("desktop-parity-fixtures.json")
            ).jsonObject
            catalog = Catalog.parse(TestResources.readCatalog())
            val glyphs = Glyphs(catalog.faces)
            fonts = OtfTextWidthMeasurer.loadDirectory(TestResources.fontDirectory())
            marks = Marks(catalog, glyphs, FontsMeasurer(fonts))
            cases = fixtures.getValue("cases").jsonArray.map { it.jsonObject }
            cropCases = fixtures.getValue("cropCases").jsonArray.map { it.jsonObject }
        }
    }

    /** Routes each imprint to the face `src/type.cjs` would load. */
    private class FontsMeasurer(private val fonts: Map<String, OtfTextWidthMeasurer>) : TextWidthMeasurer {
        override fun textWidth(text: String, options: TextOptions): Double =
            fonts.getValue(OtfTextWidthMeasurer.fileNameFor(options)).textWidth(text, options)
    }

    private fun fail(message: String): Nothing = throw AssertionError(message)

    private fun near(actual: Double, expected: Double, context: String) {
        val delta = Math.abs(actual - expected)
        if (!(delta <= TOLERANCE)) fail("$context: $actual != $expected (delta $delta)")
    }

    private fun nearList(actual: List<Double>, expected: JsonArray, context: String) {
        if (actual.size != expected.size) {
            fail("$context: length ${actual.size} != ${expected.size}")
        }
        actual.forEachIndexed { i, v -> near(v, expected[i].jsonPrimitive.double, "$context[$i]") }
    }

    private fun nearArray(actual: DoubleArray, expected: JsonArray, context: String) {
        if (actual.size != expected.size) {
            fail("$context: length ${actual.size} != ${expected.size}")
        }
        actual.forEachIndexed { i, v -> near(v, expected[i].jsonPrimitive.double, "$context[$i]") }
    }

    // ---------------------------------------------------------------- splitMix64

    @Test
    fun splitMix64MatchesEverySeed() {
        val block = fixtures.getValue("splitMix64").jsonObject
        val seeds = block.getValue("seeds").jsonArray
        assertEquals(4, seeds.size)
        for (seedEntry in seeds) {
            val obj = seedEntry.jsonObject
            val seed = obj.getValue("seed").jsonPrimitive.int.toLong()
            val next = SplitMix64(seed)
            obj.getValue("next").jsonArray.forEachIndexed { i, expected ->
                assertEquals("$seed next[$i]", expected.jsonPrimitive.content, next.next().toString())
            }
            val uni = SplitMix64(seed)
            obj.getValue("uni").jsonArray.forEachIndexed { i, expected ->
                near(uni.uni(), expected.jsonPrimitive.double, "seed $seed uni[$i]")
            }
            val uniRange = SplitMix64(seed)
            obj.getValue("uniRange").jsonArray.forEachIndexed { i, expected ->
                near(uniRange.uni(-1.5, 2.5), expected.jsonPrimitive.double, "seed $seed uniRange[$i]")
            }
            val normal = SplitMix64(seed)
            obj.getValue("normal").jsonArray.forEachIndexed { i, expected ->
                near(normal.normal(), expected.jsonPrimitive.double, "seed $seed normal[$i]")
            }
        }
    }

    @Test
    fun splitMix64StreamsMatch() {
        val streams = fixtures.getValue("splitMix64").jsonObject.getValue("streams").jsonArray
        assertEquals(4, streams.size)
        for (entry in streams) {
            val obj = entry.jsonObject
            val seed = obj.getValue("seed").jsonPrimitive.int.toLong()
            val level = obj.getValue("level").jsonPrimitive.int.toLong()
            val purpose = obj.getValue("purpose").jsonPrimitive.int.toLong()
            assertEquals(
                "stream($seed,$level,$purpose)",
                obj.getValue("value").jsonPrimitive.content,
                SplitMix64.stream(seed, level, purpose).toULong().toString(),
            )
        }
    }

    /**
     * The desktop baseline exercises every imprint, but a width regression
     * would otherwise surface only as an offset in one layout field. These rows
     * were produced by opentype.js through the exact `textWidth` of
     * `src/type.cjs`, and pin the reader at the strictest tolerance in the
     * suite: the widths, the per-glyph advances and the pair kerning.
     */
    private data class WidthRow(
        val text: String,
        val file: String,
        val sizeMM: Double,
        val trackingMM: Double,
        val hscale: Double,
        val width: Double,
        val advances: IntArray,
        val kerns: IntArray,
    )

    private val widthRows = listOf(
        WidthRow("0", OtfTextWidthMeasurer.BOLD, 1.708683473389356, 0.25, 1.25, 1.1875350140056025, intArrayOf(556), intArrayOf()),
        WidthRow("KODAK", OtfTextWidthMeasurer.BOLD, 1.5826330532212884, 0.0, 1.3, 7.3491148459383755, intArrayOf(722, 778, 722, 722, 722), intArrayOf(-55, 0, -39, 0)),
        WidthRow("PORTRA 400", OtfTextWidthMeasurer.BOLD, 1.5826330532212884, 0.08, 1.05, 10.984161764705883, intArrayOf(667, 778, 722, 611, 722, 722, 278, 556, 556, 556), intArrayOf(-4, 0, -2, -9, 2, 0, 0, 0, 0)),
        WidthRow("29", OtfTextWidthMeasurer.BOLD, 1.5826330532212884, 0.04, 1.3, 2.339854341736695, intArrayOf(556, 556), intArrayOf(0)),
        WidthRow("100TMX", OtfTextWidthMeasurer.BOLD, 1.5826330532212884, 0.03, 1.05, 6.433985294117647, intArrayOf(556, 556, 556, 611, 833, 667), intArrayOf(0, 0, 0, -2, 0)),
        WidthRow("KODAK PORTRA 400", OtfTextWidthMeasurer.BOLD, 1.708683473389356, 0.06, 1.0, 17.9953781512605, intArrayOf(722, 778, 722, 722, 722, 278, 667, 778, 722, 611, 722, 722, 278, 556, 556, 556), intArrayOf(-55, 0, -39, 0, 0, 0, -4, 0, -2, -9, 2, 0, 0, 0, 0)),
        WidthRow("KODAK EKTAR 100", OtfTextWidthMeasurer.BOLD, 1.708683473389356, 0.06, 1.0, 16.498375350140055, intArrayOf(722, 778, 722, 722, 722, 278, 667, 722, 611, 722, 722, 278, 556, 556, 556), intArrayOf(-55, 0, -39, 0, 0, 0, 0, 12, -88, 0, 0, 0, 0, 0)),
        WidthRow("KODAK GB 200-7", OtfTextWidthMeasurer.BOLD, 1.708683473389356, 0.06, 1.0, 14.76557422969188, intArrayOf(722, 778, 722, 722, 722, 278, 778, 722, 278, 556, 556, 556, 333, 556), intArrayOf(-55, 0, -39, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0)),
        WidthRow("0", OtfTextWidthMeasurer.REGULAR, 1.4985994397759106, 0.04, 1.0, 0.8332212885154063, intArrayOf(556), intArrayOf()),
        WidthRow("200", OtfTextWidthMeasurer.REGULAR, 1.4985994397759106, 0.06, 1.0, 2.6196638655462188, intArrayOf(556, 556, 556), intArrayOf(0, 0)),
        WidthRow("0", OtfTextWidthMeasurer.MONO_BOLD, 2.3529411764705883, 0.0, 1.28, 1.8070588235294118, intArrayOf(600), intArrayOf()),
        WidthRow("0A", OtfTextWidthMeasurer.MONO_BOLD, 1.400560224089636, 0.0, 1.25, 2.100840336134454, intArrayOf(600, 600), intArrayOf(0)),
    )

    @Test
    fun textWidthMatchesOpentypeJsForEveryImprint() {
        assertTrue("width rows are empty", widthRows.isNotEmpty())
        for (row in widthRows) {
            val measurer = fonts.getValue(row.file)
            val options = TextOptions(
                sizeMM = row.sizeMM,
                trackingMM = row.trackingMM,
                hscale = row.hscale,
                weight = if (row.file == OtfTextWidthMeasurer.REGULAR) "regular" else "bold",
                nativeFont = if (row.file == OtfTextWidthMeasurer.MONO_BOLD) "Menlo-Bold" else null,
            )
            val actual = measurer.textWidth(row.text, options)
            val delta = Math.abs(actual - row.width)
            if (delta > 1e-12) {
                fail("${row.file} \"${row.text}\": $actual != ${row.width} (delta $delta)")
            }
            // The per-glyph advances and pair kerning are checked too, so a
            // compensating error in the sum cannot pass.
            val wantAdvances = row.advances.toList()
            val wantKerns = row.kerns.toList()
            assertEquals(
                "${row.file} \"${row.text}\" advances",
                wantAdvances,
                row.text.map { measurer.advanceOf(it) },
            )
            assertEquals(
                "${row.file} \"${row.text}\" kerns",
                wantKerns,
                (0 until row.text.length - 1).map { measurer.kerningOf(row.text[it], row.text[it + 1]) },
            )
        }
    }

    /** The three faces the imprints use, each resolving to the right file. */
    @Test
    fun eachImprintStyleLoadsTheFaceTheDesktopUses() {
        assertEquals(OtfTextWidthMeasurer.BOLD, OtfTextWidthMeasurer.fileNameFor(TextOptions(1.0)))
        assertEquals(OtfTextWidthMeasurer.BOLD, OtfTextWidthMeasurer.fileNameFor(TextOptions(1.0, weight = "medium")))
        assertEquals(OtfTextWidthMeasurer.REGULAR, OtfTextWidthMeasurer.fileNameFor(TextOptions(1.0, weight = "regular")))
        assertEquals(
            OtfTextWidthMeasurer.MONO_BOLD,
            OtfTextWidthMeasurer.fileNameFor(TextOptions(1.0, nativeFont = "Menlo-Bold")),
        )
        // A native font wins over the weight, as in src/type.cjs font().
        assertEquals(
            OtfTextWidthMeasurer.MONO_BOLD,
            OtfTextWidthMeasurer.fileNameFor(TextOptions(1.0, weight = "regular", nativeFont = "Menlo-Bold")),
        )
        assertEquals(OtfTextWidthMeasurer.ALL_FILES.size, fonts.size)
        // NimbusMonoPS-Bold has no GPOS and no kern table, so every pair is 0.
        val mono = fonts.getValue(OtfTextWidthMeasurer.MONO_BOLD)
        for (a in "0KO DA") {
            for (b in "0KO DA") {
                assertEquals("mono $a$b", 0, mono.kerningOf(a, b))
            }
        }
    }

    // -------------------------------------------------------------------- cases

    @Test
    fun everyCaseMatchesTheDesktopBaseline() {
        assertEquals(108, cases.size)
        var checked = 0
        for (case in cases) {
            val name = case.getValue("name").jsonPrimitive.content
            val input = case.getValue("input").jsonObject
            val image = case.getValue("image").jsonObject
            val imageSize = ImageSize(
                image.getValue("width").jsonPrimitive.int,
                image.getValue("height").jsonPrimitive.int,
            )
            val settingsInput = settingsInputOf(input)
            val L = FilmLayoutEngine.computeLayout(settingsInput, imageSize, catalog, marks)
            val renderWidth = case.getValue("renderWidth").jsonPrimitive.int
            val renderHeight = case.getValue("renderHeight").jsonPrimitive.int

            compareSettings(name, L.settings, case.getValue("normalizedSettings").jsonObject)
            compareLayout(name, L, case.getValue("layout").jsonObject)

            val expectedMaterial = case.getValue("material").jsonObject
            val colour = FilmMaterial.filmMaterial(L)
            nearList(colour.rebate, expectedMaterial.getValue("rebate").jsonArray, "$name material.rebate")
            nearList(colour.ink, expectedMaterial.getValue("ink").jsonArray, "$name material.ink")
            nearList(colour.fog, expectedMaterial.getValue("fog").jsonArray, "$name material.fog")
            nearList(colour.wall, expectedMaterial.getValue("wall").jsonArray, "$name material.wall")
            near(
                FilmMaterial.imprintBlurMM(L),
                expectedMaterial.getValue("imprintBlurMM").jsonPrimitive.double,
                "$name material.imprintBlurMM",
            )
            val expectedStripes = expectedMaterial.getValue("stripeExposures").jsonArray
            assertEquals("$name stripeExposures size", expectedStripes.size, L.stripes.size)
            L.stripes.forEachIndexed { i, stripe ->
                val expected = expectedStripes[i].jsonObject
                assertEquals("$name stripe[$i] color", expected.getValue("color").jsonPrimitive.content, stripe.color)
                nearList(
                    FilmMaterial.stripeExposure(colour.rebate, stripe.color),
                    expected.getValue("exposure").jsonArray,
                    "$name stripe[$i] exposure",
                )
            }

            nearArray(
                MaterialParams.materialParams(L, renderWidth, renderHeight, colour),
                case.getValue("params").jsonArray,
                "$name params",
            )

            val expectedRect = case.getValue("pictureRect").jsonObject
            val rect = MaterialParams.pictureRect(L, imageSize)
            near(rect.uprightW, expectedRect.getValue("uprightW").jsonPrimitive.double, "$name rect.uprightW")
            near(rect.uprightH, expectedRect.getValue("uprightH").jsonPrimitive.double, "$name rect.uprightH")
            near(rect.ix, expectedRect.getValue("ix").jsonPrimitive.double, "$name rect.ix")
            near(rect.iy, expectedRect.getValue("iy").jsonPrimitive.double, "$name rect.iy")
            near(rect.iw, expectedRect.getValue("iw").jsonPrimitive.double, "$name rect.iw")
            near(rect.ih, expectedRect.getValue("ih").jsonPrimitive.double, "$name rect.ih")

            nearList(
                MaterialParams.scatterTransform(L, imageSize),
                case.getValue("scatterTransform").jsonArray,
                "$name scatterTransform",
            )

            val expectedScene = case.getValue("scene").jsonObject
            val scene = MaterialParams.sceneFor(L, imageSize)
            assertEquals("$name scene.sourceWidth", expectedScene.getValue("sourceWidth").jsonPrimitive.int, scene.sourceWidth)
            assertEquals("$name scene.sourceHeight", expectedScene.getValue("sourceHeight").jsonPrimitive.int, scene.sourceHeight)
            near(scene.gateWidth, expectedScene.getValue("gateWidth").jsonPrimitive.double, "$name scene.gateWidth")
            near(scene.gateHeight, expectedScene.getValue("gateHeight").jsonPrimitive.double, "$name scene.gateHeight")
            near(scene.widthMM, expectedScene.getValue("widthMM").jsonPrimitive.double, "$name scene.widthMM")
            near(scene.heightMM, expectedScene.getValue("heightMM").jsonPrimitive.double, "$name scene.heightMM")
            assertEquals("$name scene.nativeWidth", expectedScene.getValue("nativeWidth").jsonPrimitive.int, scene.nativeWidth)
            assertEquals("$name scene.nativeHeight", expectedScene.getValue("nativeHeight").jsonPrimitive.int, scene.nativeHeight)
            nearList(scene.photoLinear, expectedScene.getValue("photoLinear").jsonArray, "$name scene.photoLinear")
            nearList(scene.photoCenter, expectedScene.getValue("photoCenter").jsonArray, "$name scene.photoCenter")
            checked++
        }
        assertEquals(108, checked)
    }

    // ---------------------------------------------------------------- cropCases

    @Test
    fun everyCropCaseMatchesTheDesktopBaseline() {
        assertEquals(12, cropCases.size)
        for (case in cropCases) {
            val name = case.getValue("name").jsonPrimitive.content
            val plan = sceneOf(case.getValue("plan").jsonObject, "$name plan")
            val pixelsPerMM = case.getValue("pixelsPerMM").jsonPrimitive.double

            val box = case.getValue("box").jsonObject
            val boxSettings = cropSettingsOf(box.getValue("settings").jsonObject)
            val expectedBox = box.getValue("expected").jsonObject
            val actualBox = CropMath.box(plan, boxSettings)
            near(actualBox.x, expectedBox.getValue("x").jsonPrimitive.double, "$name box.x")
            near(actualBox.y, expectedBox.getValue("y").jsonPrimitive.double, "$name box.y")
            near(actualBox.width, expectedBox.getValue("width").jsonPrimitive.double, "$name box.width")
            near(actualBox.height, expectedBox.getValue("height").jsonPrimitive.double, "$name box.height")
            near(actualBox.rangeX, expectedBox.getValue("rangeX").jsonPrimitive.double, "$name box.rangeX")
            near(actualBox.rangeY, expectedBox.getValue("rangeY").jsonPrimitive.double, "$name box.rangeY")

            val pan = case.getValue("pan").jsonObject
            val panStart = cropSettingsOf(pan.getValue("start").jsonObject)
            val panResult = CropMath.pan(
                plan, panStart,
                pan.getValue("dx").jsonPrimitive.double,
                pan.getValue("dy").jsonPrimitive.double,
                pixelsPerMM,
            )
            val expectedPan = pan.getValue("expected").jsonObject
            near(panResult.cropX, expectedPan.getValue("cropX").jsonPrimitive.double, "$name pan.cropX")
            near(panResult.cropY, expectedPan.getValue("cropY").jsonPrimitive.double, "$name pan.cropY")

            val zoomCenter = case.getValue("zoomCenter").jsonObject
            val centerResult = CropMath.zoom(
                plan,
                cropSettingsOf(zoomCenter.getValue("settings").jsonObject),
                zoomCenter.getValue("value").jsonPrimitive.double,
            )
            val expectedCenter = zoomCenter.getValue("expected").jsonObject
            near(centerResult.zoom, expectedCenter.getValue("zoom").jsonPrimitive.double, "$name zoomCenter.zoom")
            near(centerResult.cropX, expectedCenter.getValue("cropX").jsonPrimitive.double, "$name zoomCenter.cropX")
            near(centerResult.cropY, expectedCenter.getValue("cropY").jsonPrimitive.double, "$name zoomCenter.cropY")

            val zoomFocus = case.getValue("zoomFocus").jsonObject
            val point = zoomFocus.getValue("point").jsonArray.map { it.jsonPrimitive.double }
            val focusResult = CropMath.zoom(
                plan,
                cropSettingsOf(zoomFocus.getValue("settings").jsonObject),
                zoomFocus.getValue("value").jsonPrimitive.double,
                point,
            )
            val expectedFocus = zoomFocus.getValue("expected").jsonObject
            near(focusResult.zoom, expectedFocus.getValue("zoom").jsonPrimitive.double, "$name zoomFocus.zoom")
            near(focusResult.cropX, expectedFocus.getValue("cropX").jsonPrimitive.double, "$name zoomFocus.cropX")
            near(focusResult.cropY, expectedFocus.getValue("cropY").jsonPrimitive.double, "$name zoomFocus.cropY")

            val retained = case.getValue("retained").jsonObject
            near(
                CropMath.retained(plan, cropSettingsOf(retained.getValue("settings").jsonObject)),
                retained.getValue("expected").jsonPrimitive.double,
                "$name retained",
            )
        }
    }

    // -------------------------------------------------------------- comparators

    private fun compareSettings(name: String, actual: FilmSettings, expected: JsonObject) {
        assertEquals("$name stockId", expected.getValue("stockId").jsonPrimitive.content, actual.stockId)
        assertEquals("$name format", expected.getValue("format").jsonPrimitive.content, actual.format)
        assertEquals("$name view", expected.getValue("view").jsonPrimitive.content, actual.view)
        assertEquals("$name gate", expected.getValue("gate").jsonPrimitive.content, actual.gate)
        assertEquals("$name holes", expected.getValue("holes").jsonPrimitive.content, actual.holes)
        assertEquals("$name cameraSeed", expected.getValue("cameraSeed").jsonPrimitive.int, actual.cameraSeed)
        assertEquals("$name frameSeed", expected.getValue("frameSeed").jsonPrimitive.int, actual.frameSeed)
        assertEquals("$name frameNumber", expected.getValue("frameNumber").jsonPrimitive.int, actual.frameNumber)
        assertEquals("$name rotation", expected.getValue("rotation").jsonPrimitive.int, actual.rotation)
        assertEquals("$name orientation", expected.getValue("orientation").jsonPrimitive.content, actual.orientation)
        assertEquals("$name perforation", expected.getValue("perforation").jsonPrimitive.content, actual.perforation)
        assertEquals("$name edgeText", expected.getValue("edgeText").jsonPrimitive.content, actual.edgeText)
        assertEquals("$name showText", expected.getValue("showText").jsonPrimitive.boolean, actual.showText)
        near(actual.edgeBrightness, expected.getValue("edgeBrightness").jsonPrimitive.double, "$name edgeBrightness")
        near(actual.fog, expected.getValue("fog").jsonPrimitive.double, "$name fog")
        near(actual.leaks, expected.getValue("leaks").jsonPrimitive.double, "$name leaks")
        near(actual.cropX, expected.getValue("cropX").jsonPrimitive.double, "$name cropX")
        near(actual.cropY, expected.getValue("cropY").jsonPrimitive.double, "$name cropY")
        near(actual.zoom, expected.getValue("zoom").jsonPrimitive.double, "$name zoom")
        assertEquals("$name dateEnabled", expected.getValue("dateEnabled").jsonPrimitive.boolean, actual.dateEnabled)
        assertEquals("$name dateStyle", expected.getValue("dateStyle").jsonPrimitive.content, actual.dateStyle)
        assertEquals("$name dateText", expected.getValue("dateText").jsonPrimitive.content, actual.dateText)
        assertEquals("$name datePlacement", expected.getValue("datePlacement").jsonPrimitive.content, actual.datePlacement)
        assertEquals("$name dateCorner", expected.getValue("dateCorner").jsonPrimitive.content, actual.dateCorner)
        near(actual.dateSize, expected.getValue("dateSize").jsonPrimitive.double, "$name dateSize")
        near(actual.dateBrightness, expected.getValue("dateBrightness").jsonPrimitive.double, "$name dateBrightness")
        assertEquals("$name exportFormat", expected.getValue("exportFormat").jsonPrimitive.content, actual.exportFormat)
        assertEquals("$name quality", expected.getValue("quality").jsonPrimitive.int, actual.quality)
        assertEquals("$name longEdge", expected.getValue("longEdge").jsonPrimitive.int, actual.longEdge)
        assertEquals("$name autoNumber", expected.getValue("autoNumber").jsonPrimitive.boolean, actual.autoNumber)
        assertEquals("$name exportSuffix", expected.getValue("exportSuffix").jsonPrimitive.content, actual.exportSuffix)
    }

    private fun compareLayout(name: String, L: FilmLayout, expected: JsonObject) {
        fun num(key: String, actual: Double) =
            near(actual, expected.getValue(key).jsonPrimitive.double, "$name layout.$key")
        fun int(key: String, actual: Int) =
            assertEquals("$name layout.$key", expected.getValue(key).jsonPrimitive.int, actual)
        fun bool(key: String, actual: Boolean) =
            assertEquals("$name layout.$key", expected.getValue(key).jsonPrimitive.boolean, actual)
        fun str(key: String, actual: String) =
            assertEquals("$name layout.$key", expected.getValue(key).jsonPrimitive.content, actual)

        num("px", L.px)
        int("turn", L.turn)
        num("filmW", L.filmW)
        num("gateAlong", L.gateAlong)
        num("gateAcross", L.gateAcross)
        num("gateS0", L.gateS0)
        num("gateT0", L.gateT0)
        nearArray(L.gateR, expected.getValue("gateR").jsonArray, "$name layout.gateR")
        str("gateFamily", L.gateFamily)
        num("topRecess", L.topRecess)
        bool("perforated", L.perforated)
        bool("holed", L.holed)
        val perf = expected.getValue("perf").jsonObject
        near(L.perf.pitch, perf.getValue("pitch").jsonPrimitive.double, "$name layout.perf.pitch")
        near(L.perf.along, perf.getValue("along").jsonPrimitive.double, "$name layout.perf.along")
        near(L.perf.across, perf.getValue("across").jsonPrimitive.double, "$name layout.perf.across")
        near(L.perf.edge, perf.getValue("edge").jsonPrimitive.double, "$name layout.perf.edge")
        near(L.perf.radius, perf.getValue("radius").jsonPrimitive.double, "$name layout.perf.radius")
        num("perfPhase", L.perfPhase)
        num("perfDT", L.perfDT)
        int("perfShape", L.perfShape)
        int("perfRows", L.perfRows)
        num("neighbourPrev", L.neighbourPrev)
        num("neighbourNext", L.neighbourNext)
        nearArray(L.wobbleA, expected.getValue("wobbleA").jsonArray, "$name layout.wobbleA")
        nearArray(L.wobblePhase, expected.getValue("wobblePhase").jsonArray, "$name layout.wobblePhase")
        num("penumbra", L.penumbra)

        val expectedQuads = expected.getValue("quads").jsonArray
        assertEquals("$name layout.quads size", expectedQuads.size, L.quads.size)
        L.quads.forEachIndexed { i, quad ->
            val e = expectedQuads[i].jsonObject
            nearList(quad.points, e.getValue("points").jsonArray, "$name layout.quads[$i].points")
            near(quad.round, e.getValue("round").jsonPrimitive.double, "$name layout.quads[$i].round")
            assertEquals("$name layout.quads[$i].sign", e.getValue("sign").jsonPrimitive.int, quad.sign)
        }

        num("roughAmp", L.roughAmp)
        num("roughPeriod", L.roughPeriod)
        num("roughSeed", L.roughSeed)
        val canvas = expected.getValue("canvas").jsonObject
        assertEquals("$name layout.canvas.width", canvas.getValue("width").jsonPrimitive.int, L.canvas.width)
        assertEquals("$name layout.canvas.height", canvas.getValue("height").jsonPrimitive.int, L.canvas.height)
        val out = expected.getValue("out").jsonObject
        assertEquals("$name layout.out.width", out.getValue("width").jsonPrimitive.int, L.out.width)
        assertEquals("$name layout.out.height", out.getValue("height").jsonPrimitive.int, L.out.height)
        num("sLo", L.sLo)
        num("sHi", L.sHi)
        num("tLo", L.tLo)
        num("tHi", L.tHi)
        num("cu", L.cu)
        num("cv", L.cv)
        num("cs", L.cs)
        num("ct", L.ct)
        num("scanRot", L.scanRot)
        nearArray(L.matrix, expected.getValue("matrix").jsonArray, "$name layout.matrix")
        num("widthMM", L.widthMM)
        num("heightMM", L.heightMM)
        num("fogAmp", L.fogAmp)
        num("fogWidth", L.fogWidth)
        num("fogSeed", L.fogSeed)
        num("fogPeriod", L.fogPeriod)
        num("flareAmp", L.flareAmp)
        num("flareWidth", L.flareWidth)
        num("perfSeed", L.perfSeed)
        nearArray(L.wallTilt, expected.getValue("wallTilt").jsonArray, "$name layout.wallTilt")
        num("wallGlow", L.wallGlow)
        num("wallScatter", L.wallScatter)

        val expectedHoles = expected.getValue("holes").jsonArray
        assertEquals("$name layout.holes size", expectedHoles.size, L.holes.size)
        L.holes.forEachIndexed { i, hole ->
            val e = expectedHoles[i].jsonObject
            near(hole.s, e.getValue("s").jsonPrimitive.double, "$name layout.holes[$i].s")
            near(hole.t, e.getValue("t").jsonPrimitive.double, "$name layout.holes[$i].t")
            near(hole.w, e.getValue("w").jsonPrimitive.double, "$name layout.holes[$i].w")
            near(hole.h, e.getValue("h").jsonPrimitive.double, "$name layout.holes[$i].h")
        }

        // dxNumber is null on every non-perforated format, and JsonNull is itself
        // a JsonPrimitive, so the content is what distinguishes the two.
        val expectedDxNumber = expected.getValue("dxNumber")
        if (expectedDxNumber is JsonNull) {
            assertTrue("$name layout.dxNumber expected null, got ${L.dxNumber}", L.dxNumber == null)
        } else {
            assertEquals("$name layout.dxNumber", expectedDxNumber.jsonPrimitive.int, L.dxNumber)
        }
        val expectedDxCodes = expected.getValue("dxCodes").jsonArray
        assertEquals("$name layout.dxCodes size", expectedDxCodes.size, L.dxCodes.size)
        L.dxCodes.forEachIndexed { i, code ->
            val e = expectedDxCodes[i].jsonObject
            near(code.s, e.getValue("s").jsonPrimitive.double, "$name layout.dxCodes[$i].s")
            assertEquals("$name layout.dxCodes[$i].frame", e.getValue("frame").jsonPrimitive.int, code.frame)
            assertEquals("$name layout.dxCodes[$i].half", e.getValue("half").jsonPrimitive.boolean, code.half)
            val bits = e.getValue("bits").jsonArray.map { it.jsonPrimitive.int }
            assertEquals("$name layout.dxCodes[$i].bits", bits, code.bits)
        }

        compareMarks("$name layout.edge", L.edge, expected.getValue("edge").jsonArray)
        compareStripeMarks("$name layout.stripes", L.stripes, expected.getValue("stripes").jsonArray)
        compareMarks("$name layout.date", L.date, expected.getValue("date").jsonArray)
    }

    private fun compareMarks(context: String, actual: List<Mark>, expected: JsonArray) {
        if (actual.size != expected.size) fail("$context: size ${actual.size} != ${expected.size}")
        actual.forEachIndexed { i, mark ->
            val e = expected[i].jsonObject
            val where = "$context[$i]"
            assertEquals("$where type", e.getValue("type").jsonPrimitive.content, typeOf(mark))
            when (mark) {
                is Mark.Poly -> nearList(mark.points, e.getValue("points").jsonArray, "$where.points")
                is Mark.Circle -> {
                    near(mark.s, e.getValue("s").jsonPrimitive.double, "$where.s")
                    near(mark.t, e.getValue("t").jsonPrimitive.double, "$where.t")
                    near(mark.r, e.getValue("r").jsonPrimitive.double, "$where.r")
                }
                is Mark.Text -> {
                    assertEquals("$where.text", e.getValue("text").jsonPrimitive.content, mark.text)
                    near(mark.s, e.getValue("s").jsonPrimitive.double, "$where.s")
                    near(mark.t, e.getValue("t").jsonPrimitive.double, "$where.t")
                    near(mark.sizeMM, e.getValue("sizeMM").jsonPrimitive.double, "$where.sizeMM")
                    near(mark.hscale, e.getValue("hscale").jsonPrimitive.double, "$where.hscale")
                    near(mark.trackingMM, e.getValue("trackingMM").jsonPrimitive.double, "$where.trackingMM")
                    assertEquals("$where.weight", e.getValue("weight").jsonPrimitive.content, mark.weight)
                    assertEquals(
                        "$where.scaleAdvances",
                        e.getValue("scaleAdvances").jsonPrimitive.boolean,
                        mark.scaleAdvances,
                    )
                    val nativeFont = e["nativeFont"]
                    if (nativeFont != null) {
                        assertEquals("$where.nativeFont", nativeFont.jsonPrimitive.content, mark.nativeFont)
                        near(
                            mark.nativeSizeMM ?: fail("$where.nativeSizeMM missing"),
                            e.getValue("nativeSizeMM").jsonPrimitive.double,
                            "$where.nativeSizeMM",
                        )
                    } else {
                        assertTrue("$where.nativeFont expected null", mark.nativeFont == null)
                    }
                }
            }
            // gain is exported on every edge and stripe mark, never on date marks.
            e["gain"]?.let { near(mark.gain, it.jsonPrimitive.double, "$where.gain") }
        }
    }

    private fun compareStripeMarks(context: String, actual: List<StripeMark>, expected: JsonArray) {
        if (actual.size != expected.size) fail("$context: size ${actual.size} != ${expected.size}")
        actual.forEachIndexed { i, stripe ->
            val e = expected[i].jsonObject
            val where = "$context[$i]"
            assertEquals("$where.color", e.getValue("color").jsonPrimitive.content, stripe.color)
            nearList(stripe.points, e.getValue("points").jsonArray, "$where.points")
            near(stripe.gain, e.getValue("gain").jsonPrimitive.double, "$where.gain")
        }
    }

    private fun typeOf(mark: Mark): String = when (mark) {
        is Mark.Poly -> "poly"
        is Mark.Circle -> "circle"
        is Mark.Text -> "text"
    }

    private fun cropSettingsOf(obj: JsonObject): CropSettings = CropSettings(
        zoom = obj.getValue("zoom").jsonPrimitive.double,
        cropX = obj.getValue("cropX").jsonPrimitive.double,
        cropY = obj.getValue("cropY").jsonPrimitive.double,
    )

    private fun sceneOf(obj: JsonObject, context: String): Scene = Scene(
        sourceWidth = obj.getValue("sourceWidth").jsonPrimitive.int,
        sourceHeight = obj.getValue("sourceHeight").jsonPrimitive.int,
        gateWidth = obj.getValue("gateWidth").jsonPrimitive.double,
        gateHeight = obj.getValue("gateHeight").jsonPrimitive.double,
        widthMM = obj.getValue("widthMM").jsonPrimitive.double,
        heightMM = obj.getValue("heightMM").jsonPrimitive.double,
        nativeWidth = obj.getValue("nativeWidth").jsonPrimitive.int,
        nativeHeight = obj.getValue("nativeHeight").jsonPrimitive.int,
        photoLinear = obj.getValue("photoLinear").jsonArray.map { it.jsonPrimitive.double },
        photoCenter = obj.getValue("photoCenter").jsonArray.map { it.jsonPrimitive.double },
    )

    private fun settingsInputOf(obj: JsonObject): FilmSettingsInput {
        fun str(key: String): String? = obj[key]?.jsonPrimitive?.content
        fun num(key: String): Double? = obj[key]?.jsonPrimitive?.double
        fun bool(key: String): Boolean? = obj[key]?.jsonPrimitive?.boolean
        return FilmSettingsInput(
            stockId = str("stockId"),
            format = str("format"),
            view = str("view"),
            gate = str("gate"),
            holes = str("holes"),
            cameraSeed = num("cameraSeed"),
            frameSeed = num("frameSeed"),
            frameNumber = num("frameNumber"),
            rotation = num("rotation"),
            orientation = str("orientation"),
            perforation = str("perforation"),
            edgeText = str("edgeText"),
            showText = bool("showText"),
            edgeBrightness = num("edgeBrightness"),
            fog = num("fog"),
            leaks = num("leaks"),
            cropX = num("cropX"),
            cropY = num("cropY"),
            zoom = num("zoom"),
            dateEnabled = bool("dateEnabled"),
            dateStyle = str("dateStyle"),
            dateText = str("dateText"),
            datePlacement = str("datePlacement"),
            dateCorner = str("dateCorner"),
            dateSize = num("dateSize"),
            dateBrightness = num("dateBrightness"),
            exportFormat = str("exportFormat"),
            quality = num("quality"),
            longEdge = num("longEdge"),
            autoNumber = bool("autoNumber"),
            exportSuffix = str("exportSuffix"),
        )
    }
}

/** Reads the test resources without touching Android APIs. */
object TestResources {
    private fun repoRoot(): File {
        var dir: File? = File("").absoluteFile
        while (dir != null) {
            if (File(dir, "android/app/src/test/resources").isDirectory) return dir
            dir = dir.parentFile
        }
        throw AssertionError("could not locate the repository root from ${File("").absolutePath}")
    }

    fun read(name: String): String =
        File(repoRoot(), "android/app/src/test/resources/$name").readText()

    /** The catalog lives in the desktop sources and is synced into assets at build time. */
    fun readCatalog(): String = File(repoRoot(), "src/upstream-data.json").readText()
    fun fontDirectory(): File = File(repoRoot(), "assets/fonts/spektra")
}
