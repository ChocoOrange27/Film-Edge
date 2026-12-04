package io.github.chocoorange27.filmedge.core

import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.tan

/**
 * Port of `src/marks.cjs`: FilmLayout.imprints and dateMarks.
 *
 * The `rf` random stream's call order is load-bearing: every `uni`/`normal`
 * draw below happens in the same sequence as the desktop code, including the
 * gain jitter loop at the end.
 */
class Marks(
    private val catalog: Catalog,
    private val glyphs: Glyphs,
    private val measurer: TextWidthMeasurer,
) {

    private fun tx(
        text: String,
        s: Double,
        t: Double,
        cap: Double = 1.22,
        hscale: Double = 1.0,
        trackingMM: Double = 0.06,
        weight: String = "bold",
        scaleAdvances: Boolean = false,
    ): Mark.Text = Mark.Text(
        text = text,
        s = s,
        t = t,
        sizeMM = cap / 0.714,
        hscale = hscale,
        trackingMM = trackingMM,
        weight = weight,
        scaleAdvances = scaleAdvances,
    )

    private fun widthOf(mark: Mark.Text): Double =
        measurer.textWidth(mark.text, mark.options())

    private fun fitText(text: String, slot: Double, size: Double, tracking: Double): String {
        val n = floor(max(1.0, slot / (0.68 * size + tracking))).toInt()
        if (text.length <= n) return text
        val c = text.lastIndexOf(' ', n)
        return text.substring(0, if (c > 0) c else n)
    }

    fun imprints(L: FilmLayout) {
        val o = L.settings
        val stock = L.stock
        val look = if (stock.id == "cinestill_800t") stock.look.copy(k135 = "cinestill") else stock.look
        val cam = o.cameraSeed.toUInt().toULong()
        val frm = o.frameSeed.toUInt().toULong()
        val rf = SplitMix64(SplitMix64.stream((frm xor (cam shl 32)).toLong(), 3, 7))

        val edgeText = if (o.showText) {
            o.edgeText.ifEmpty { stock.edgeWords[if (L.format.group == "120") 1 else 0] }
        } else {
            ""
        }
        val span = 0.75 * L.canvas.width * L.px
        val sMin = L.cs - span
        val sMax = L.cs + span
        val top = ArrayList<Mark>()
        val bot = ArrayList<Mark>()
        val W = L.filmW
        if (L.cine != null) return

        if (L.perforated) {
            val n0 = if (o.frameNumber > 0) o.frameNumber else 1 + (frm % 34uL).toInt()
            val grid0 = L.perfPhase + 0.62
            val fujiNeg = look.k135 == "fujiNeg"
            val ilford = look.k135 == "ilford"
            val dx = if (look.k135 in listOf("kodak", "fujiNeg", "ilford")) (look.dx ?: -1) else -1
            val dxLength = if (fujiNeg) 14.1 else if (ilford) 13.06 else 12.7
            val mod = dxLength / 31
            L.dxNumber = if (dx >= 0) dx else null

            fun dxCode(s: Double, num: Int, half: Boolean, dst: MutableList<Mark>) {
                if (dx < 0) return
                val bits = glyphs.dxBits(dx, max(0, num), half)
                val (clock, data) = glyphs.dxTracks(bits)
                L.dxCodes.add(DxCodeEntry(s, max(0, num), half, bits))
                for ((row, ta, tb) in listOf(
                    Triple(clock, W - 2.17, W - 0.87 + 0.01),
                    Triple(data, W - 0.87, W + 0.10),
                )) {
                    var i = 0
                    while (i < 31) {
                        if (row[i] == 0) {
                            i++
                            continue
                        }
                        var j = i
                        while (j < 31 && row[j] != 0) j++
                        dst.add(Glyphs.rect(s + i * mod, ta, s + j * mod, tb))
                        i = j
                    }
                }
            }

            fun arrow(a0: Double, a1: Double, tc: Double, head: Double, halfH: Double) {
                bot.add(Glyphs.rect(a0, tc - 0.09, a1 - 0.75 * head, tc + 0.09))
                bot.add(Mark.Poly(listOf(a1 - head, tc - halfH, a1, tc, a1 - head, tc + halfH)))
            }

            val mLo = floor((sMin - grid0) / 19).toInt() - 1
            val mHi = ceil((sMax - grid0) / 19).toInt() + 1
            for (m in mLo..mHi) {
                val s = grid0 + 19 * m + if (look.k135 == "kodak" || fujiNeg) 19 else 0
                val half = 2 * n0 + m
                val num = Math.floorDiv(half, 2)
                val aHalf = half % 2 != 0
                when (look.k135) {
                    "kodak" -> {
                        val light = look.lightNumbers
                        val cap = if (light) 1.07 else 1.22
                        val base = if (light) 1.69 else 1.53
                        if (!aHalf) {
                            top.add(
                                tx(
                                    num.toString(), s + 16.9, base, cap,
                                    if (light) 1.0 else 1.25, if (light) 0.04 else 0.25,
                                    if (light) "regular" else "bold",
                                )
                            )
                        } else if (edgeText.isNotEmpty()) {
                            val s0 = s + if (light) 5.1 else 6.4
                            val name = fitText(edgeText, 19 + 16.9 - (s0 - s) - 2, cap / 0.714, 0.06)
                            // The desktop code mutates nameTx.text and pushes a second
                            // run for the words after the first; both are built here
                            // with their final text so nothing is lost to a copy.
                            val nameText: String
                            if (light && name.contains(' ')) {
                                val head = name.substringBefore(' ')
                                nameText = head
                                val rest = name.substringAfter(' ')
                                val headMark = tx(head, s0, base, cap)
                                top.add(tx(rest, s0 + widthOf(headMark) + 1.3, base, cap, 1.0, 0.06, "regular"))
                            } else {
                                nameText = name
                            }
                            val nameTx = tx(nameText, s0, base, cap)
                            top.add(nameTx)
                            if (look.nameBlocks && !light) {
                                var b0 = s0 + widthOf(nameTx) + 0.58
                                for (i in 0 until 2) {
                                    top.add(Glyphs.rect(b0, base - cap, b0 + 1.09, base))
                                    b0 += 1.52
                                }
                            }
                        }
                        dxCode(s, num, aHalf, bot)
                        if (aHalf) {
                            bot.add(
                                tx(
                                    "${num}A", s + 15.3, W - 0.84, 0.90,
                                    if (light) 1.0 else 1.25, if (light) 0.03 else 0.25,
                                    if (light) "regular" else "bold",
                                )
                            )
                            arrow(s + 14.47, s + 18.07, W - 0.28, 0.6, 0.26)
                        } else {
                            bot.add(
                                tx(
                                    num.toString(), s + 16, W - 0.14, 1.40,
                                    if (light) 1.0 else 1.25, if (light) 0.03 else 0.25,
                                    if (light) "regular" else "bold",
                                )
                            )
                        }
                    }
                    "fujiNeg" -> {
                        val n = "$num" + if (aHalf) "A" else ""
                        val ps = 0.090
                        glyphs.dotsText(n, "small", ps = ps, s0 = s + if (aHalf) 16.38 else 15.75, baseT = 1.60, out = top)
                        if (aHalf && edgeText.isNotEmpty()) {
                            val name = glyphs.fitWords(edgeText, 9.8) { t ->
                                glyphs.dotsText(t, "names", ps = 0.1155, d = 0.114, space = 4)
                            }
                            glyphs.dotsText(name, "names", ps = 0.1155, d = 0.114, space = 4, s0 = s + 5.5, baseT = 1.50, out = top)
                        }
                        dxCode(s, num, aHalf, bot)
                        glyphs.dotsText(
                            n, "small", ps = ps,
                            s0 = s + if (aHalf) 16.1 else 15.25,
                            baseT = if (aHalf) W - 0.41 else W - 0.31,
                            out = bot,
                        )
                        if (aHalf) arrow(s + 14.6, s + 15.85, W - 1, 0.55, 0.3)
                    }
                    "fujiSlide" -> {
                        val sn = L.perfPhase + 0.56 + 3.5 + 19 * m
                        if (!aHalf) {
                            glyphs.dotsText(num.toString(), "numbers", s0 = sn, baseT = 1.8, out = top)
                            glyphs.dotsText(num.toString(), "numbers", s0 = sn + 0.1, baseT = W - 0.27, out = bot)
                            if (edgeText.isNotEmpty()) {
                                val name = glyphs.fitWords(edgeText, 21.0) { t -> glyphs.dotsText(t, "names", space = 10) }
                                glyphs.dotsText(name, "names", space = 10, s0 = sn + 16, baseT = 1.77, out = top)
                            }
                        } else {
                            val sa = sn - 19
                            val foot = W - 0.40
                            glyphs.dotsText("36", "tiny", ps = 0.135, s0 = sa + 14.75, baseT = foot, out = bot)
                            glyphs.dotRows(
                                catalog.faces.arrow,
                                s0 = sa + 16.05 + 0.057, t0 = foot - 0.057 - 11 * 0.0984,
                                ps = 0.1155, pt = 0.0984, d = 0.114, out = bot,
                            )
                            glyphs.dotsText("${num}A", "small", s0 = sa + 18.88, baseT = foot, out = bot)
                        }
                    }
                    "ilford" -> {
                        val c = L.perfPhase + 2.85 + 19 * (m + 1)
                        val t0 = top.size
                        val b0 = bot.size
                        dxCode(0.0, num, aHalf, top)
                        if (aHalf) {
                            glyphs.matrixText("${num}A", cap = 1.20, s0 = 14.9, baseT = W - 0.35, out = top)
                            if (edgeText.isNotEmpty()) {
                                val name = glyphs.fitWords(edgeText, 26.0) { t -> glyphs.matrixText(t, cap = 1.5) }
                                glyphs.matrixText(name, cap = 1.5, s0 = 8.7, baseT = 1.85, out = bot)
                            }
                        } else {
                            glyphs.matrixText(num.toString(), cap = 1.6, bold = true, s0 = 14.6, baseT = W - 0.35, out = top)
                        }
                        // Ilford's marks are drawn rotated 180 degrees in the film plane.
                        for (pair in listOf(top to t0, bot to b0)) {
                            val arr = pair.first
                            for (i in pair.second until arr.size) {
                                val mark = arr[i]
                                if (mark is Mark.Poly) {
                                    arr[i] = Mark.Poly(
                                        mark.points.mapIndexed { k, v -> if (k % 2 == 1) W - v else c - v }
                                    )
                                }
                            }
                        }
                    }
                    "cinestill" -> {
                        // Engine-only addition beyond the Swift guide: CineStill's square
                        // name face and stepped arrow, overscan.cpp:2369 (same revision).
                        val f = Math.floorDiv(m, 2)
                        val numbered = m - 2 * f == 0
                        val sN = L.perfPhase + 6.34 + 19 * (2 * f)
                        val n = n0 + f
                        fun mono(text: String, s: Double, t: Double, cap: Double, hs: Double): Mark.Text =
                            tx(text, s, t, cap, hs, 0.0, "bold", true).copy(
                                nativeFont = "Menlo-Bold",
                                nativeSizeMM = cap / 0.729,
                            )
                        if (numbered) {
                            bot.add(mono(n.toString(), sN, W - 0.02, 1.68, 1.28))
                            if (edgeText.isNotEmpty()) {
                                val name = glyphs.fitWords(edgeText, 36.0) { t -> glyphs.matrixText(t, cap = 1.38, xscale = 1.16) }
                                glyphs.matrixText(name, cap = 1.38, xscale = 1.16, s0 = sN - 6.21, baseT = 1.64, out = top)
                            }
                        } else {
                            val sa = sN + 18.59
                            val tc = W - 0.915
                            var a0 = 0.0
                            for ((end, halfH) in listOf(
                                0.37 to 0.455, 0.80 to 0.365, 1.08 to 0.235, 1.50 to 0.094,
                            )) {
                                bot.add(Glyphs.rect(sa + a0, tc - halfH, sa + end + 0.01, tc + halfH))
                                a0 = end
                            }
                            bot.add(mono("${n}A", sa + 1.75, W - 0.50, 1.0, 1.25))
                        }
                    }
                    "cine" -> {
                        if (half % 2 == 0) {
                            val sd = s + 2.06
                            bot.add(Glyphs.rect(sd, W - 0.91, sd + 1.16, W - 0.69))
                            if (Math.floorMod(Math.floorDiv(half, 2), 2) == 0 && edgeText.isNotEmpty()) {
                                val name = glyphs.fitWords(edgeText, 27.4) { t -> glyphs.matrixText(t, cap = 0.88, xscale = 0.93) }
                                glyphs.matrixText(name, cap = 0.88, xscale = 0.93, s0 = sd + 10.1, baseT = W - 0.47, out = bot)
                            }
                        }
                    }
                }
            }
            if (fujiNeg || look.stripes) {
                for (side in listOf(0, 1)) {
                    fun band(d: Double, w: Double): Pair<Double, Double> {
                        val c = if (side == 1) W - d else d
                        return (c - w / 2) to (c + w / 2)
                    }
                    val (g0, g1) = band(2.83, 0.33)
                    L.stripes.add(StripeMark(Glyphs.rect(sMin, g0, sMax, g1).points, "#2d8155"))
                    val (r0, r1) = band(3.73, 0.65)
                    var k = floor((sMin - grid0) / 38).toInt() - 1
                    val kHi = ceil((sMax - grid0) / 38).toInt() + 1
                    while (k <= kHi) {
                        val a = grid0 + k * 38
                        L.stripes.add(StripeMark(Glyphs.rect(a, r0, a + 19, r1).points, "#923b33"))
                        k++
                    }
                }
            }
        } else if (!L.holed) {
            if (look.k120 == "fuji") {
                var maker = ""
                var words = edgeText
                val cut = words.indexOf(' ')
                if (cut >= 0) {
                    maker = words.substring(0, cut)
                    words = words.substring(cut + 1).trim()
                }
                val P = 41.1
                val ps = 0.161
                val pt = 0.148
                val d = 0.15
                val space = 4
                fun measure(t: String): Double =
                    glyphs.dotsText(t, "matrix57", ps = ps, pt = pt, d = d, space = space)
                fun big(t: String, s: Double, b: Double, out: MutableList<Mark>): Double =
                    glyphs.dotsText(t, "matrix57", ps = ps, pt = pt, d = d, space = space, s0 = s, baseT = b, out = out)

                val roll = rf.uni(0.0, 2 * P)
                var n0 = 1 + floor(rf.uni(0.0, 14.0)).toInt()
                val lot = floor(rf.uni(0.0, 1000.0)).toInt() % 1000
                if (o.frameNumber > 0) n0 = o.frameNumber - ceil(roll / P).toInt()
                val tb = if (L.topRecess > 0) max(0.9, L.gateT0 + L.topRecess - 0.85) else 1.60
                var j = floor((sMin + roll) / P).toInt() - 1
                val jHi = ceil((sMax + roll) / P).toInt() + 1
                while (j <= jHi) {
                    val sn = -roll + j * P
                    val num = n0 + j
                    val before = if (num % 2 == 0) maker else lot.toString().padStart(3, '0')
                    if (before.isNotEmpty()) big(before, sn - 3.7 - measure(before), tb, top)
                    if (num < 1) {
                        j++
                        continue
                    }
                    val wn = big(num.toString(), sn, tb, top)
                    val a = sn + wn + 1.45
                    glyphs.dotRows(
                        catalog.faces.tack,
                        s0 = a + 0.075, t0 = tb - 0.075 - 6 * 0.148,
                        ps = 0.161, pt = 0.148, d = 0.15, out = top,
                    )
                    if (words.isNotEmpty()) {
                        val s0 = a + 4.95
                        val slot = if (look.code != null) 12.0 else P - 3.7 - 4.5 - (s0 - sn) - 1
                        var name = words
                        while (name.isNotEmpty() && measure(name) > slot) name = name.dropLast(1)
                        big(name, s0, tb, top)
                        // The code mark calls dotsText directly, so it keeps the
                        // default dot pitch and diameter rather than this roll's.
                        if (look.code != null) {
                            glyphs.dotsText(look.code, "matrix57", s0 = s0 + 13.2, baseT = tb, out = top)
                        }
                    }
                    j++
                }
            } else {
                val period = 49.5
                val cap = 1.13
                val lightTail = stock.id.contains("portra")
                val roll = rf.uni(0.0, period)
                val n0 = 12 + floor(rf.uni(0.0, 40.0)).toInt()
                val tTop = if (L.topRecess > 0) max(0.9, L.gateT0 + L.topRecess - 0.85) else 1.60
                val tBot = W - 0.54
                var j = floor((sMin + roll) / period).toInt() - 1
                val jHi = ceil((sMax + roll) / period).toInt() + 1
                while (j <= jHi) {
                    val s = -roll + j * period
                    val num = tx((n0 + j).toString(), s, tTop, cap, 1.3, 0.04, "bold", true)
                    top.add(num)
                    if (edgeText.isNotEmpty()) {
                        val all = fitText(edgeText, period - 10.8 - 3, cap / 0.714, 0.30)
                        val cut = all.indexOf(' ')
                        val headText = if (cut < 0) all else all.substring(0, cut)
                        val tailText = if (cut < 0) "" else all.substring(cut + 1).trim()
                        val head = tx(headText, 0.0, tTop, cap, 1.3, 0.0, "bold", true)
                        val tail = tx(
                            tailText, 0.0, tTop, cap, 1.05,
                            if (lightTail) 0.08 else 0.03, if (lightTail) "medium" else "bold", true,
                        )
                        val gap = if (tail.text.isNotEmpty()) 2.5 else 0.0
                        val wn = widthOf(num)
                        val wh = widthOf(head)
                        val wt = if (tail.text.isNotEmpty()) widthOf(tail) else 0.0
                        val headS = s + wn + 0.5 * (period - wn - wh - gap - wt)
                        top.add(head.copy(s = headS))
                        if (tail.text.isNotEmpty()) top.add(tail.copy(s = headS + wh + gap))
                    }
                    j++
                }
                val markPeriod = 29
                val mroll = rf.uni(0.0, markPeriod.toDouble())
                var kFirst = ceil(mroll / markPeriod).toInt()
                if (Math.floorMod(kFirst, 2) != 0) kFirst++
                var k = floor((sMin + mroll) / markPeriod).toInt() - 1
                val kHi = ceil((sMax + mroll) / markPeriod).toInt() + 1
                while (k <= kHi) {
                    val s = -mroll + k * markPeriod
                    val mh = 1.12
                    bot.add(Mark.Poly(listOf(s, tBot - mh, s + 1.83 * mh, tBot - 0.5 * mh, s, tBot)))
                    if (Math.floorMod(k, 2) == 0) {
                        // Only even k reaches here, and kFirst is even too, so both
                        // divisions are exact and match Math.trunc.
                        val digit = if (o.frameNumber > 0) {
                            o.frameNumber + (k - kFirst) / 2
                        } else {
                            1 + Math.floorMod(k / 2, 9)
                        }
                        if (digit >= 1) bot.add(tx(digit.toString(), s + 2.8, tBot, 1.15, 1.3, 0.04, "bold", true))
                    }
                    k++
                }
            }
        }
        L.edge = top + bot
        // Manufacturer imprint variance, exactly the upstream frame-7 stream.
        for (mark in L.edge) {
            mark.gain = if (mark is Mark.Circle) {
                max(0.8, min(1.0, 0.92 + 0.03 * rf.normal()))
            } else {
                max(0.6, min(1.0, 0.80 + 0.2 * rf.uni() + 0.05 * rf.normal()))
            }
        }
        for (stripe in L.stripes) {
            stripe.gain = max(0.6, min(1.0, 0.80 + 0.2 * rf.uni() + 0.05 * rf.normal()))
        }
    }

    fun dateMarks(L: FilmLayout): List<Mark> {
        val o = L.settings
        val format = L.format.id
        if (format !in listOf("135", "135_half", "120_645")) return emptyList()
        val text = o.dateText
        if (text.isEmpty()) return emptyList()
        val marks = ArrayList<Mark>()
        val style = o.dateStyle
        val k = o.dateSize
        val gw = L.gateAlong
        val gh = L.gateAcross
        val gt = L.gateT0
        fun width(t: String, h: Double): Double =
            if (style == "lcd") glyphs.sevenWidth(t, h) else glyphs.dateDots(t, h)

        fun draw(t: String, h: Double, place: (Double, Double) -> Pair<Double, Double>) {
            if (style == "lcd") {
                for (points in glyphs.sevenSegment(t, h)) {
                    val mapped = ArrayList<Double>(points.size)
                    for (i in points.indices step 2) {
                        val (ps, pt) = place(points[i], points[i + 1])
                        mapped.add(ps)
                        mapped.add(pt)
                    }
                    marks.add(Mark.Poly(mapped))
                }
            } else {
                glyphs.dateDots(t, h) { x, y, p ->
                    if (style == "dots") {
                        val (ps, pt) = place(x, y)
                        marks.add(Mark.Circle(ps, pt, 0.36 * p))
                    } else {
                        val hp = 0.51 * p
                        val pts = ArrayList<Double>(8)
                        for ((px, py) in listOf(
                            x - hp to y - hp, x + hp to y - hp, x + hp to y + hp, x - hp to y + hp,
                        )) {
                            val (ps, pt) = place(px, py)
                            pts.add(ps)
                            pts.add(pt)
                        }
                        marks.add(Mark.Poly(pts))
                    }
                }
            }
        }

        if (format == "120_645") {
            val h = 0.55 * k
            val base = gt + gh + 0.30 + h
            val s0 = 0.92 * gw - width(text, h)
            draw(text, h) { x, y -> (s0 + x) to (base - y) }
            return marks
        }
        if (o.datePlacement == "between" || style == "data") {
            val gap = max(0.6, L.canvas.width * L.px - gw) * 0.5
            val h = (if (style == "data") 0.50 else 0.55) * k
            val w = width(text, h)
            val sC = -0.5 * gap
            val tC = gt + 0.5 * gh + 0.5 * w
            draw(text, h) { x, y -> (sC + 0.5 * h - y) to (tC - x) }
        } else {
            val h = (if (style == "dots") 0.95 else 1.3) * k
            val w = width(text, h)
            val right = o.dateCorner.endsWith("r")
            val bottom = o.dateCorner.startsWith("b")
            val over = (if (style == "lcd") h * tan(8 * Math.PI / 180) else 0.0) + 0.1
            val s0 = min(max(if (right) gw - 3 - w else 3.0, 0.1), max(0.1, gw - w - over))
            val base = min(
                max(if (bottom) gt + gh - 2.4 else gt + 2.4 + h, min(gt + h + 0.1, gt + gh - 0.1)),
                gt + gh - 0.1,
            )
            draw(text, h) { x, y -> (s0 + x) to (base - y) }
        }
        return marks
    }
}

/** The [TextOptions] a [Mark.Text] measures with. */
fun Mark.Text.options(): TextOptions =
    TextOptions(sizeMM, trackingMM, hscale, weight, nativeFont)
