package io.github.chocoorange27.filmedge.core

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

/**
 * Port of `src/material-params.cjs` plus the render payload pieces from
 * `src/render.cjs` and `src/images.cjs`.
 *
 * The parameter block is the original overscan.metal OsP ABI (313 floats).
 * Film Edge compiles that unmodified shader and calls its gate_sdf, penumbra,
 * perf_sdf and film_alpha functions from an added output kernel.
 */
object MaterialParams {
    const val COUNT = 313

    fun materialParams(L: FilmLayout, width: Int, height: Int, colour: MaterialColors): DoubleArray {
        val P = DoubleArray(COUNT)
        val m = L.matrix
        val det = m[0] * m[3] - m[1] * m[2]
        val inverse = doubleArrayOf(
            m[3] / det,
            -m[1] / det,
            -m[2] / det,
            m[0] / det,
            (m[2] * m[5] - m[3] * m[4]) / det,
            (m[1] * m[4] - m[0] * m[5]) / det,
        )
        val px = L.widthMM / width
        val py = L.heightMM / height
        P[0] = width.toDouble()
        P[1] = height.toDouble()
        P[2] = px
        P[5] = inverse[0]
        P[6] = inverse[2] * py / px
        P[7] = inverse[1]
        P[8] = inverse[3] * py / px
        P[9] = inverse[4]
        P[10] = inverse[5]
        P[14] = 0.0
        P[15] = L.gateT0
        P[16] = L.gateAlong
        P[17] = L.gateAcross
        P[19] = L.penumbra
        for (i in 0 until 12) {
            P[20 + i] = L.wobbleA[i]
            P[32 + i] = L.wobblePhase[i]
        }
        P[44] = L.filmW
        P[45] = L.fogAmp
        P[46] = L.fogWidth
        P[47] = L.fogSeed
        P[48] = L.fogPeriod
        colour.fog.forEachIndexed { i, v -> P[49 + i] = v }
        P[83] = if (L.holed) 1.0 else 0.0
        P[84] = L.perf.pitch
        P[85] = L.perf.along
        P[86] = L.perf.across
        P[87] = L.perf.edge
        P[88] = L.perf.radius
        P[89] = L.perfPhase
        P[93] = L.flareAmp
        P[94] = L.flareWidth
        L.gateR.forEachIndexed { i, v -> P[95 + i] = v }
        P[99] = L.quads.size.toDouble()
        L.quads.forEachIndexed { i, q ->
            val points = q.points.toMutableList()
            if (points.size == 6) {
                points.add(points[4])
                points.add(points[5])
            }
            while (points.size < 8) points.add(0.0)
            for (j in 0 until 8) P[100 + i * 10 + j] = points[j]
            P[108 + i * 10] = q.round
            P[109 + i * 10] = q.sign.toDouble()
        }
        P[180] = L.roughAmp
        P[181] = L.roughPeriod
        P[182] = L.roughSeed
        P[183] = if (L.settings.holes == "white") 1.0 else 0.0
        listOf(246.0, 244.0, 240.0).forEachIndexed { i, v ->
            P[184 + i] = if (L.settings.holes == "white") FilmMaterial.toLinear(v / 255) else 0.0
        }
        P[187] = L.perfSeed
        P[190] = 0.125
        P[191] = L.wallTilt[0]
        P[192] = L.wallTilt[1]
        colour.wall.forEachIndexed { i, v -> P[194 + i] = v }
        P[197] = L.wallGlow
        P[198] = L.wallScatter
        P[199] = 2.0
        P[283] = L.perfDT
        P[304] = L.perfShape.toDouble()
        P[305] = L.perfRows.toDouble()
        if (L.cine != null) {
            val ranges = mapOf(
                "8_super" to Triple(0.08, 0.18, 0.5),
                "16_super" to Triple(0.18, 0.32, 0.75),
                "35_4perf" to Triple(0.05, 0.20, 1.0),
                "65_5perf" to Triple(0.3, 0.6, 1.0),
                "65_15perf" to Triple(0.3, 0.6, 1.0),
            )
            val (lo, hi, jit) = ranges.getValue(L.format.id)
            P[306] = lo
            P[307] = hi
            P[308] = jit
        }
        P[309] = L.neighbourPrev
        P[310] = L.neighbourNext
        return P
    }

    /** Port of `render.cjs` `pictureRect`. */
    fun pictureRect(L: FilmLayout, image: ImageSize): PictureRect {
        val o = L.settings
        val uprightW = if (L.turn % 2 == 1) L.gateAcross else L.gateAlong
        val uprightH = if (L.turn % 2 == 1) L.gateAlong else L.gateAcross
        val cover = max(uprightW / image.width, uprightH / image.height) * o.zoom
        val iw = image.width * cover
        val ih = image.height * cover
        val ix = -iw / 2 + o.cropX * max(0.0, iw - uprightW) / 2
        val iy = -ih / 2 + o.cropY * max(0.0, ih - uprightH) / 2
        return PictureRect(uprightW, uprightH, ix, iy, iw, ih)
    }

    /** Port of `render.cjs` `sceneFor`. */
    fun sceneFor(L: FilmLayout, image: ImageSize): Scene {
        val a = L.matrix
        val q = -L.turn * PI / 2
        val c = cos(q)
        val s = sin(q)
        val cx = L.gateAlong / 2
        val cy = L.gateT0 + L.gateAcross / 2
        return Scene(
            sourceWidth = image.width,
            sourceHeight = image.height,
            gateWidth = if (L.turn % 2 == 1) L.gateAcross else L.gateAlong,
            gateHeight = if (L.turn % 2 == 1) L.gateAlong else L.gateAcross,
            widthMM = L.widthMM,
            heightMM = L.heightMM,
            nativeWidth = L.out.width,
            nativeHeight = L.out.height,
            photoLinear = listOf(
                a[0] * c + a[2] * s,
                a[1] * c + a[3] * s,
                -a[0] * s + a[2] * c,
                -a[1] * s + a[3] * c,
            ),
            photoCenter = listOf(
                a[0] * cx + a[2] * cy + a[4],
                a[1] * cx + a[3] * cy + a[5],
            ),
        )
    }

    /** Port of `images.cjs` `placeScatterPhoto`, as the 6-element affine. */
    fun scatterTransform(L: FilmLayout, image: ImageSize): List<Double> {
        val rect = pictureRect(L, image)
        val angle = L.turn * PI / 2
        val c = cos(angle)
        val s = sin(angle)
        val cx = L.gateAlong / 2
        val cy = L.gateT0 + L.gateAcross / 2
        return listOf(
            c / rect.iw,
            -s / rect.iw,
            (-c * cx + s * cy - rect.ix) / rect.iw,
            s / rect.ih,
            c / rect.ih,
            (-s * cx - c * cy - rect.iy) / rect.ih,
        )
    }

    /** Port of `images.cjs` `exportSize`. */
    fun exportSize(L: FilmLayout): CanvasSize {
        val longEdge = L.settings.longEdge.toDouble()
        val scale = if (longEdge > 0) minOf(1.0, longEdge / max(L.out.width, L.out.height)) else 1.0
        return CanvasSize(
            max(1, kotlin.math.floor(L.out.width * scale + 0.5).toInt()),
            max(1, kotlin.math.floor(L.out.height * scale + 0.5).toInt()),
        )
    }

    /**
     * The 20-float surface block the Android compositor reads alongside the
     * 313-float parameter block.
     *
     * `t0..t5` are the scatter photo affine in the `S[8..13]` slots
     * `sample_export` reads, so the block is ordered to match the shader.
     */
    fun surfaceBlock(
        L: FilmLayout,
        image: ImageSize,
        colour: MaterialColors,
        opaquePhoto: Boolean,
        fullWidth: Int,
        fullHeight: Int,
        premultiplyAlpha: Boolean,
    ): DoubleArray {
        val o = L.settings
        val transform = scatterTransform(L, image)
        return doubleArrayOf(
            if (o.holes == "transparent") 1.0 else 0.0,
            o.edgeBrightness / FilmMaterial.MARK_GAIN,
            o.dateBrightness,
            colour.rebate[0],
            colour.rebate[1],
            colour.rebate[2],
            FilmMaterial.PRINT_POWER,
            if (opaquePhoto) 1.0 else 0.0,
            transform[0],
            transform[1],
            transform[2],
            transform[3],
            transform[4],
            transform[5],
            fullWidth.toDouble(),
            fullHeight.toDouble(),
            o.leaks,
            L.sLo,
            L.sHi,
            if (premultiplyAlpha) 1.0 else 0.0,
        )
    }

    /** Everything the native renderer needs for one frame. */
    fun nativeRenderRequest(
        L: FilmLayout,
        image: ImageSize,
        width: Int,
        height: Int,
        opaquePhoto: Boolean,
        fullWidth: Int,
        fullHeight: Int,
        premultiplyAlpha: Boolean,
    ): NativeRenderRequest {
        val colour = FilmMaterial.filmMaterial(L)
        return NativeRenderRequest(
            width = width,
            height = height,
            params = materialParams(L, width, height, colour),
            surface = surfaceBlock(L, image, colour, opaquePhoto, fullWidth, fullHeight, premultiplyAlpha),
            scene = sceneFor(L, image),
            pictureRect = pictureRect(L, image),
            material = colour,
        )
    }

    /**
     * Serializes a frame's material request to the exact JSON schema consumed by
     * AndroidRenderer.cpp (matching native/windows/FilmEdgeRenderer.cpp plus the
     * 20-float surface block).
     */
    fun toPayloadJson(L: FilmLayout, request: NativeRenderRequest): String {
        val obj = buildJsonObject {
            put("width", request.width)
            put("height", request.height)
            put("widthMM", L.widthMM)
            put("heightMM", L.heightMM)
            put("blurMM", FilmMaterial.imprintBlurMM(L))
            put("matrix", doubleArrayJson(L.matrix))
            put("params", doubleArrayJson(request.params))
            put("surface", doubleArrayJson(request.surface))
            put(
                "edge",
                buildJsonArray {
                    for (mark in L.edge) {
                        add(markToJson(mark, request.material.ink))
                    }
                    for (stripe in L.stripes) {
                        val rgb = FilmMaterial.stripeExposure(request.material.rebate, stripe.color)
                        add(
                            buildJsonObject {
                                put("type", "poly")
                                put("points", doubleListJson(stripe.points))
                                put("gain", stripe.gain)
                                put("rgb", doubleListJson(rgb))
                            }
                        )
                    }
                },
            )
            put(
                "date",
                buildJsonArray {
                    for (mark in L.date) {
                        add(markToJson(mark, null))
                    }
                },
            )
        }
        return obj.toString()
    }

    private fun doubleArrayJson(values: DoubleArray): JsonArray = buildJsonArray {
        for (v in values) add(v)
    }

    private fun doubleListJson(values: List<Double>): JsonArray = buildJsonArray {
        for (v in values) add(v)
    }

    private fun markToJson(mark: Mark, rgb: List<Double>?): JsonObject = buildJsonObject {
        when (mark) {
            is Mark.Poly -> {
                put("type", "poly")
                put("points", doubleListJson(mark.points))
                put("gain", mark.gain)
            }
            is Mark.Circle -> {
                put("type", "circle")
                put("s", mark.s)
                put("t", mark.t)
                put("r", mark.r)
                put("gain", mark.gain)
            }
            is Mark.Text -> {
                put("type", "text")
                put("text", mark.text)
                put("s", mark.s)
                put("t", mark.t)
                put("sizeMM", mark.sizeMM)
                put("hscale", mark.hscale)
                put("trackingMM", mark.trackingMM)
                put("weight", mark.weight)
                put("scaleAdvances", mark.scaleAdvances)
                if (mark.nativeFont != null) put("nativeFont", mark.nativeFont)
                if (mark.nativeSizeMM != null) put("nativeSizeMM", mark.nativeSizeMM)
                put("gain", mark.gain)
            }
        }
        if (rgb != null) put("rgb", doubleListJson(rgb))
    }
}

data class PictureRect(
    val uprightW: Double,
    val uprightH: Double,
    val ix: Double,
    val iy: Double,
    val iw: Double,
    val ih: Double,
)

data class Scene(
    val sourceWidth: Int,
    val sourceHeight: Int,
    val gateWidth: Double,
    val gateHeight: Double,
    val widthMM: Double,
    val heightMM: Double,
    val nativeWidth: Int,
    val nativeHeight: Int,
    val photoLinear: List<Double>,
    val photoCenter: List<Double>,
)

data class NativeRenderRequest(
    val width: Int,
    val height: Int,
    val params: DoubleArray,
    val surface: DoubleArray,
    val scene: Scene,
    val pictureRect: PictureRect,
    val material: MaterialColors,
)
