package io.github.chocoorange27.filmedge.core

import kotlin.math.PI
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/** A cine format's perforation table entry. */
data class CineSpec(
    val pitch: Double,
    val along: Double,
    val across: Double,
    val edge: Double,
    val radius: Double,
    val shape: Int,
    val rows: Int,
    val perfs: Int,
    val aspectA: Int,
    val aspectB: Int,
    val guided: Double,
    val mech: Double,
    val tTol: Double,
    val reg: Double,
    val advErr: Double,
    val neighbours: Boolean,
    val atLine: Boolean,
)

data class PerfSpec(
    val pitch: Double,
    val along: Double,
    val across: Double,
    val edge: Double,
    val radius: Double,
)

data class Quad(
    val points: List<Double>,
    val round: Double,
    val sign: Int,
)

data class CanvasSize(val width: Int, val height: Int)

data class Hole(val s: Double, val t: Double, val w: Double, val h: Double)

data class ImageSize(val width: Int, val height: Int)

/**
 * The result of `layout(input, image)`, mirroring `src/layout.cjs` field for
 * field. The mutable properties are the ones `imprints`, `dateMarks` and
 * `gateShape` assign after construction.
 */
class FilmLayout(
    val settings: FilmSettings,
    val format: FilmFormat,
    val stock: FilmStock,
    val cine: CineSpec?,
    val px: Double,
    val turn: Int,
    val gateAlong: Double,
    val gateAcross: Double,
    val gateS0: Double,
) {
    var gateT0: Double = 0.0
    var filmW: Double = 0.0
    var gateR: DoubleArray = DoubleArray(4)
    var gateFamily: String = ""
    var topRecess: Double = 0.0
    val perforated: Boolean = format.perforated
    var holed: Boolean = format.perforated
    var perfPhase: Double = 0.0
    var perfDT: Double = 0.0
    var perfShape: Int = 0
    var perfRows: Int = 0
    var neighbourPrev: Double = 0.0
    var neighbourNext: Double = 0.0
    var perf: PerfSpec = PerfSpec(4.75, 1.98, 2.8, 2.0, 0.5)
    var wobbleA: DoubleArray = DoubleArray(12)
    var wobblePhase: DoubleArray = DoubleArray(12)
    var penumbra: Double = 0.0
    var quads: List<Quad> = emptyList()
    var roughAmp: Double = 0.0
    var roughPeriod: Double = 0.0
    var roughSeed: Double = 0.0
    var canvas: CanvasSize = CanvasSize(0, 0)
    var out: CanvasSize = CanvasSize(0, 0)
    var sLo: Double = 0.0
    var sHi: Double = 0.0
    var tLo: Double = 0.0
    var tHi: Double = 0.0
    var cu: Double = 0.0
    var cv: Double = 0.0
    var cs: Double = 0.0
    var ct: Double = 0.0
    var scanRot: Double = 0.0
    var matrix: DoubleArray = DoubleArray(6)
    var widthMM: Double = 0.0
    var heightMM: Double = 0.0
    var fogAmp: Double = 0.0
    var fogWidth: Double = 0.0
    var fogSeed: Double = 0.0
    var fogPeriod: Double = 0.0
    var flareAmp: Double = 0.0
    var flareWidth: Double = 0.0
    var perfSeed: Double = 0.0
    var wallTilt: DoubleArray = DoubleArray(2)
    var wallGlow: Double = 0.0
    var wallScatter: Double = 0.0
    var holes: MutableList<Hole> = ArrayList()
    var dxNumber: Int? = null
    var dxCodes: MutableList<DxCodeEntry> = ArrayList()
    var edge: List<Mark> = emptyList()
    var stripes: MutableList<StripeMark> = ArrayList()
    var date: List<Mark> = emptyList()
}

object FilmLayoutEngine {
    private fun clamp(v: Double, a: Double, b: Double): Double = min(b, max(a, v))

    /** `Math.round`: half rounds towards +infinity. */
    private fun jsRound(value: Double): Int = floor(value + 0.5).toInt()

    val CINE: Map<String, CineSpec> = mapOf(
        "8_super" to CineSpec(
            pitch = 4.234, along = 1.143, across = 0.914, edge = 0.51, radius = 0.13,
            shape = 0, rows = 1, perfs = 1, aspectA = 3, aspectB = 2, guided = 1.47,
            mech = 0.25, tTol = 0.025, reg = 0.08, advErr = 0.02, neighbours = true, atLine = false,
        ),
        "16_super" to CineSpec(
            pitch = 7.605, along = 1.270, across = 1.829, edge = 0.902, radius = 0.25,
            shape = 0, rows = 2, perfs = 1, aspectA = 16, aspectB = 9, guided = 2.825,
            mech = 0.35, tTol = 0.04, reg = 0.04, advErr = 0.015, neighbours = true, atLine = true,
        ),
        "35_4perf" to CineSpec(
            pitch = 4.740, along = 1.854, across = 2.794, edge = 2.01, radius = 0.127,
            shape = 1, rows = 0, perfs = 4, aspectA = 3, aspectB = 2, guided = 0.0,
            mech = 0.5, tTol = 0.05, reg = 0.03, advErr = 0.01, neighbours = false, atLine = false,
        ),
        "65_5perf" to CineSpec(
            pitch = 4.75, along = 1.981, across = 2.794, edge = 2.97, radius = 0.51,
            shape = 0, rows = 0, perfs = 5, aspectA = 20, aspectB = 9, guided = 0.0,
            mech = 0.5, tTol = 0.05, reg = 0.03, advErr = 0.01, neighbours = false, atLine = false,
        ),
        "65_15perf" to CineSpec(
            pitch = 4.75, along = 1.981, across = 2.794, edge = 2.97, radius = 0.51,
            shape = 0, rows = 0, perfs = 15, aspectA = 4, aspectB = 3, guided = 0.0,
            mech = 0.5, tTol = 0.05, reg = 0.03, advErr = 0.01, neighbours = false, atLine = false,
        ),
    )

    private class GateBuilder(private val L: FilmLayout, private val rc: SplitMix64) {
        private val quads = ArrayList<Quad>()
        private val gateR = DoubleArray(4)

        private fun quad(points: List<Double>, round: Double, sign: Int) {
            if (quads.size < 8) quads.add(Quad(points, round, sign))
        }

        private fun radii(lo: Double, hi: Double) {
            for (i in 0 until 4) gateR[i] = rc.uni(lo, hi)
        }

        private fun sideCut(top: Boolean, ea: Double, eb: Double, depth: Double, slope: Double, round: Double) {
            val te = if (top) L.gateT0 else L.gateT0 + L.gateAcross
            val out = if (top) -1.0 else 1.0
            val dIn = depth - round
            val k = slope / max(depth, 0.001)
            val s0 = L.gateS0
            val gw = L.gateAlong
            quad(
                listOf(
                    s0 + ea - k + round, te + out,
                    s0 + gw - eb + k - round, te + out,
                    s0 + gw - eb - slope + round, te - out * dIn,
                    s0 + ea + slope - round, te - out * dIn,
                ),
                round, -1,
            )
        }

        private fun bandCut(top: Boolean, ea: Double, eb: Double, d0: Double, d1: Double, a0: Double, a1: Double) {
            val te = if (top) L.gateT0 else L.gateT0 + L.gateAcross
            val out = if (top) -1.0 else 1.0
            val s0 = L.gateS0
            val gw = L.gateAlong
            quad(
                listOf(
                    s0 + ea + a0, te - out * d0,
                    s0 + gw - eb - a0, te - out * d0,
                    s0 + gw - eb - a1, te - out * d1,
                    s0 + ea + a1, te - out * d1,
                ),
                0.02, -1,
            )
        }

        fun build(family: String) {
            if (family == "shouldered") {
                L.gateT0 = rc.uni(1.10, 1.35) + (L.gateT0 - 0.5 * (L.filmW - L.gateAcross))
            }
            val s0 = L.gateS0
            val t0 = L.gateT0
            val gw = L.gateAlong
            val gh = L.gateAcross
            L.gateFamily = family
            when (family) {
                "rounded" -> {
                    val r = rc.uni(0.42, 0.62)
                    for (i in 0 until 4) gateR[i] = max(0.2, r + rc.uni(-0.08, 0.08))
                }
                "eared" -> {
                    radii(0.02, 0.08)
                    for (top in listOf(true, false)) {
                        val te = if (top) t0 else t0 + gh
                        val out = if (top) -1.0 else 1.0
                        val depth = rc.uni(0.48, 0.65)
                        val ea = rc.uni(0.0, 0.05)
                        val eb = rc.uni(0.0, 0.05)
                        val la = rc.uni(1.5, 2.2)
                        val lb = rc.uni(1.5, 2.2)
                        quad(
                            listOf(
                                s0 + ea + la, te + out,
                                s0 + gw - eb - lb, te + out,
                                s0 + gw - eb - lb, te - out * depth,
                                s0 + ea + la, te - out * depth,
                            ),
                            0.0, -1,
                        )
                        val ra = (la * la + depth * depth) / (2 * depth)
                        val rb = (lb * lb + depth * depth) / (2 * depth)
                        quad(listOf(s0 + ea + la, te + out * (ra - depth), ra, ra), 0.0, -2)
                        quad(listOf(s0 + gw - eb - lb, te + out * (rb - depth), rb, rb), 0.0, -2)
                    }
                }
                "shouldered" -> {
                    radii(0.04, 0.12)
                    gateR[0] = rc.uni(0.28, 0.5)
                    gateR[1] = rc.uni(0.28, 0.5)
                    val ea = rc.uni(3.1, 3.8)
                    val eb = rc.uni(3.1, 3.8)
                    val depth = rc.uni(1.35, 1.6)
                    val steep = rc.uni(0.35, 0.45)
                    val knee = rc.uni(0.3, 0.4)
                    val leg = rc.uni(2.0, 2.6)
                    sideCut(true, ea, eb, knee * depth, steep, 0.03)
                    bandCut(true, ea, eb, knee * depth - 0.05, depth, steep - 0.03, steep + leg)
                    L.topRecess = depth
                }
                "kicked" -> {
                    radii(0.02, 0.10)
                    val first = floor(rc.uni(0.0, 4.0)).toInt() % 4
                    for (j in 0 until 2) {
                        val c = (first + 2 * j + if (rc.uni() < 0.3) 1 else 0) % 4
                        val right = c == 1 || c == 2
                        val bottom = c == 2 || c == 3
                        val sc = if (right) s0 + gw else s0
                        val tc = if (bottom) t0 + gh else t0
                        val len = rc.uni(0.6, 1.0)
                        val kick = rc.uni(0.14, 0.26)
                        val dir = if (right) -1.0 else 1.0
                        val out = if (bottom) 1.0 else -1.0
                        quad(
                            listOf(
                                sc + dir * len, tc - out * 0.05,
                                sc, tc - out * 0.05,
                                sc, tc + out * kick,
                            ),
                            0.01, 1,
                        )
                    }
                }
                else -> radii(if (L.perforated) 0.10 else 0.06, if (L.perforated) 0.38 else 0.32)
            }
            val nicks = floor(rc.uni(0.0, 2.6)).toInt()
            for (i in 0 until nicks) {
                val side = floor(rc.uni(0.0, 4.0)).toInt() % 4
                val sz = rc.uni(0.04, 0.12)
                val pos = rc.uni(0.08, 0.92)
                val sign = if (rc.uni() < 0.5) 1 else -1
                if (side == 0 || side == 2) {
                    val te = if (side == 0) t0 else t0 + gh
                    val out = (if (side == 0) -1.0 else 1.0) * sign
                    val sc = s0 + pos * gw
                    val ax = sc + rc.uni(-0.5, 0.5) * sz
                    quad(listOf(sc - sz, te, sc + sz, te, ax, te + out * sz), 0.005, sign)
                } else {
                    val se = if (side == 3) s0 else s0 + gw
                    val out = (if (side == 3) -1.0 else 1.0) * sign
                    val tc = t0 + pos * gh
                    val bx = tc + rc.uni(-0.5, 0.5) * sz
                    quad(listOf(se, tc - sz, se, tc + sz, se + out * sz, bx), 0.005, sign)
                }
            }
            // These draws follow the original C++ gate_shape, and use the gate's own
            // stream. The previous guide retained neither the machined edge nor seed.
            L.roughAmp = rc.uni(0.003, 0.009)
            L.roughPeriod = rc.uni(0.08, 0.20)
            L.roughSeed = (rc.next() and 0xffffffuL).toDouble()
            L.quads = quads
            L.gateR = gateR
        }
    }

    /** Port of `gateShape`. */
    fun gateShape(L: FilmLayout, family: String, rc: SplitMix64) {
        GateBuilder(L, rc).build(family)
    }

    fun filmToCanvas(L: FilmLayout): DoubleArray {
        val c = cos(L.scanRot)
        val sn = sin(L.scanRot)
        var m = doubleArrayOf(
            c, -sn, sn, c,
            L.cu - c * L.cs - sn * L.ct,
            L.cv + sn * L.cs - c * L.ct,
        )
        var w = L.canvas.width * L.px
        var h = L.canvas.height * L.px
        for (i in 0 until L.turn) {
            m = doubleArrayOf(-m[1], m[0], -m[3], m[2], h - m[5], m[4])
            val swap = w
            w = h
            h = swap
        }
        return m
    }

    fun computeLayout(
        input: FilmSettingsInput?,
        image: ImageSize,
        catalog: Catalog,
        marks: Marks,
    ): FilmLayout {
        val o = FilmSettingsRules.normalize(input, catalog)
        val fmt = catalog.formats.first { it.id == o.format }
        val stock = catalog.stocks.first { it.id == o.stockId }
        val cine = CINE[fmt.id]
        val small = if (cine != null) min(1.0, 2 * cine.mech) else 1.0
        val photoLandscape = if (o.orientation == "auto") {
            image.width >= image.height
        } else {
            o.orientation == "landscape"
        }
        val base = if (photoLandscape != (fmt.along >= fmt.across)) 1 else 0
        val turn = (base + o.rotation) % 4
        val orientedW = if (turn % 2 == 1) fmt.across else fmt.along
        val orientedH = if (turn % 2 == 1) fmt.along else fmt.across
        val density = min(
            max(1.0, image.width.toDouble()) / orientedW,
            max(1.0, image.height.toDouble()) / orientedH,
        )
        val frameW = max(1, jsRound(fmt.along * density))
        val frameH = max(1, jsRound(fmt.across * density))
        val px = max(fmt.along, fmt.across) * 1000 / max(frameW, frameH) / 1000
        val cam = o.cameraSeed.toUInt().toULong()
        val frm = o.frameSeed.toUInt().toULong()
        val frameStream = (frm xor (cam shl 32)).toLong()
        val rc = SplitMix64(SplitMix64.stream(cam.toLong(), 2, 1))
        val rf = SplitMix64(SplitMix64.stream(frameStream, 3, 1))

        val L = FilmLayout(
            settings = o,
            format = fmt,
            stock = stock,
            cine = cine,
            px = px,
            turn = turn,
            gateAlong = frameW * px,
            gateAcross = frameH * px,
            gateS0 = 0.0,
        )

        if (cine != null) {
            rc.uni()
            L.filmW = fmt.film
            val tOff = rc.uni(-cine.tTol, cine.tTol) + rf.normal() * 0.025 * small
            val guided = when {
                cine.guided <= 0 -> 0.5 * (L.filmW - L.gateAcross)
                cine.rows == 2 -> L.filmW - cine.guided - L.gateAcross
                else -> cine.guided
            }
            L.gateT0 = guided + tOff
        } else {
            L.filmW = fmt.film + (if (fmt.perforated) 0.0 else rc.uni(-0.15, 0.15))
            L.gateT0 = 0.5 * (L.filmW - L.gateAcross) +
                (if (fmt.perforated) rc.uni(-0.10, 0.10) else rc.uni(-0.45, 0.45)) +
                rf.normal() * 0.025
        }
        for (i in 0 until 12) {
            L.wobbleA[i] = rc.normal() * 0.012 / (i % 3 + 1) * (cine?.mech ?: 1.0)
            L.wobblePhase[i] = rc.uni(0.0, 2 * PI)
        }
        L.penumbra = rc.uni(0.18, 0.4) * (cine?.mech ?: 1.0) / (2 * 5.6)
        val rg = SplitMix64(SplitMix64.stream(cam.toLong(), 2, 2))
        val family = if (o.gate == "auto") {
            fmt.families[floor(rg.uni(0.0, fmt.families.size.toDouble())).toInt() % fmt.families.size]
        } else {
            o.gate
        }
        gateShape(L, family, rg)
        if (cine != null) {
            L.gateR = L.gateR.map { it * cine.mech }.toDoubleArray()
            L.roughAmp *= cine.mech
            if (cine.mech < 0.5) L.quads = emptyList()
        }
        if (fmt.perforated) {
            L.perfPhase = clamp(-3.3 + rc.uni(-0.7, 0.7) + rf.normal() * 0.08, -4.1, -2.6)
            if (fmt.id == "135_sprocket") {
                L.perfPhase = -SplitMix64(SplitMix64.stream(frameStream, 3, 26)).uni(0.0, 4.75)
            }
        }
        if (cine != null) {
            val rk = SplitMix64(SplitMix64.stream(cam.toLong(), 2, 29))
            val rn = SplitMix64(SplitMix64.stream(frameStream, 3, 30))
            L.holed = true
            L.perf = PerfSpec(cine.pitch, cine.along, cine.across, cine.edge, cine.radius)
            L.perfShape = cine.shape
            L.perfRows = cine.rows
            val reg = rk.uni(-cine.reg, cine.reg)
            val jitter = rn.normal() * cine.advErr
            L.perfPhase = 0.5 * L.gateAlong - 0.5 * cine.along +
                (if (cine.atLine || cine.perfs % 2 == 0) 0.5 * cine.pitch else 0.0) + reg + jitter
            val prev = cine.perfs * cine.pitch + rn.normal() * cine.advErr
            val next = cine.perfs * cine.pitch + rn.normal() * cine.advErr
            if (cine.neighbours) {
                L.neighbourPrev = prev
                L.neighbourNext = next
            }
        }
        val keyhole = fmt.group == "120" &&
            (o.perforation == "ks65" || (o.perforation == "auto" && stock.use == "cine"))
        if (keyhole) {
            L.holed = true
            L.perf = PerfSpec(4.75, 1.981, 2.794, 0.985, 0.51)
            L.perfDT = SplitMix64(SplitMix64.stream(cam.toLong(), 2, 23)).uni(-0.25, 0.25)
            L.perfPhase = -SplitMix64(SplitMix64.stream(frameStream, 3, 24)).uni(0.0, 4.75)
        }
        var marginAlong: Double
        if (o.view == "strip" || fmt.id == "135_sprocket" || cine != null) {
            marginAlong = if (fmt.perforated) {
                if (fmt.along < 20) rc.uni(0.4, 0.5) else rc.uni(0.75, 0.95)
            } else {
                rc.uni(1.3, 2.1) + rf.uni(-0.25, 0.25)
            }
            L.tLo = 0.0
            L.tHi = L.filmW
        } else {
            marginAlong = 0.9 + rf.uni(-0.1, 0.1)
            L.tLo = L.gateT0 - 1.1
            L.tHi = L.gateT0 + L.gateAcross + 1.1
        }
        if (cine != null) {
            val canvasAlong = if (!cine.neighbours) {
                cine.perfs * cine.pitch
            } else if (fmt.across > fmt.along) {
                L.filmW * cine.aspectB / cine.aspectA
            } else {
                L.filmW * cine.aspectA / cine.aspectB
            }
            marginAlong = max(0.0, 0.5 * (canvasAlong - L.gateAlong))
        }
        val mPx = jsRound(marginAlong / px)
        val alongPx = frameW + 2 * mPx
        val acrossPx = jsRound((L.tHi - L.tLo) / px)
        val sOrigin = -mPx * px
        val tOrigin = L.gateT0 - jsRound((L.gateT0 - L.tLo) / px) * px
        L.canvas = CanvasSize(alongPx, acrossPx)
        L.out = if (turn % 2 == 1) CanvasSize(acrossPx, alongPx) else L.canvas
        val tiltLim = min(0.35, asin(min(1.0, 0.27 / (0.5 * alongPx * px))) * 180 / PI)
        L.scanRot = clamp(rf.normal() * 0.14, -tiltLim, tiltLim) * PI / 180
        val ds = rf.normal() * 0.08 * small
        val dt = rf.normal() * 0.06 * small
        L.cu = 0.5 * alongPx * px
        L.cv = 0.5 * acrossPx * px
        L.cs = sOrigin + 0.5 * alongPx * px + ds
        L.ct = tOrigin + 0.5 * acrossPx * px + dt
        L.sLo = sOrigin
        L.sHi = sOrigin + alongPx * px
        L.matrix = filmToCanvas(L)
        L.widthMM = L.out.width * px
        L.heightMM = L.out.height * px
        L.fogAmp = if (o.fog > 0) o.fog * 0.184 * Math.pow(2.0, 0.3 + rc.uni(-0.4, 0.4)) else 0.0
        L.fogWidth = if (fmt.perforated) rc.uni(0.8, 1.8) else rc.uni(1.2, 2.6)
        if (cine != null) L.fogWidth = (0.8 + (L.fogWidth - 1.2) / 1.4) * small
        L.flareAmp = rc.uni(0.10, 0.35)
        L.flareWidth = rc.uni(0.03, 0.08)
        L.fogSeed = (rf.next() and 0xffffffuL).toDouble()
        L.fogPeriod = rc.uni(5.0, 11.0)
        val rl = SplitMix64(SplitMix64.stream(frameStream, 3, 3))
        L.perfSeed = (rl.next() and 0xffffffuL).toDouble()
        val wallAngle = rl.uni(0.0, 2 * PI)
        L.wallTilt = doubleArrayOf(cos(wallAngle), sin(wallAngle))
        L.wallGlow = if (o.holes == "white") rl.uni(0.02, 0.06) else rl.uni(0.01, 0.03)
        L.wallScatter = rl.uni(0.02, 0.035)
        L.holes = ArrayList()
        if (L.holed) {
            var k = floor((L.sLo - 6 - L.perfPhase) / L.perf.pitch).toInt()
            while (L.perfPhase + k * L.perf.pitch < L.sHi + 6) {
                val s = L.perfPhase + k * L.perf.pitch
                for ((row, t) in listOf(
                    1 to (L.perf.edge + L.perfDT),
                    2 to (L.filmW - L.perf.edge - L.perf.across + L.perfDT),
                )) {
                    if (L.perfRows == 0 || L.perfRows == row) {
                        L.holes.add(Hole(s, t, L.perf.along, L.perf.across))
                    }
                }
                k++
            }
        }
        marks.imprints(L)
        if (o.dateEnabled) L.date = marks.dateMarks(L)
        return L
    }
}
