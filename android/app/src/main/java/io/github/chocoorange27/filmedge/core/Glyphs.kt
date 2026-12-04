package io.github.chocoorange27.filmedge.core

import kotlin.math.tan

/** A film-edge mark. Mirrors the objects `src/glyphs.cjs` and `src/marks.cjs` emit. */
sealed class Mark {
    /** `gain` is the manufacturer imprint variance, assigned after the marks are built. */
    var gain: Double = 1.0

    data class Poly(val points: List<Double>) : Mark()

    data class Circle(val s: Double, val t: Double, val r: Double) : Mark()

    data class Text(
        val text: String,
        val s: Double,
        val t: Double,
        val sizeMM: Double,
        val hscale: Double = 1.0,
        val trackingMM: Double = 0.06,
        val weight: String = "bold",
        val scaleAdvances: Boolean = false,
        val nativeFont: String? = null,
        val nativeSizeMM: Double? = null,
    ) : Mark()

    fun withGain(value: Double): Mark {
        gain = value
        return this
    }
}

/** A colour band drawn along the film; `color` is a `#rrggbb` literal. */
data class StripeMark(val points: List<Double>, val color: String) {
    var gain: Double = 1.0
}

/** One DX code entry: the 23 bits plus where it was stamped. */
data class DxCodeEntry(val s: Double, val frame: Int, val half: Boolean, val bits: List<Int>)

/**
 * Port of `src/glyphs.cjs`: Face5x7, DotFaces, DXBars and SevenSegmentFace
 * from SpektraLab. See third_party/SpektraLab and NOTICE.md. GPL-3.0-or-later.
 */
class Glyphs(private val faces: Faces) {

    private fun glyph(ch: Char): List<Int>? =
        faces.matrix57[ch.toString()] ?: faces.matrix57[ch.uppercaseChar().toString()]

    /** Emits `rect` polygons into [out] and returns the advance in millimetres. */
    fun matrixText(
        text: String,
        cap: Double = 1.5,
        xscale: Double = 1.0,
        bold: Boolean = false,
        s0: Double = 0.0,
        baseT: Double = 0.0,
        out: MutableList<Mark>? = null,
    ): Double {
        val p = cap / 7
        val cw = p * xscale
        val ov = 0.02 * p
        val ncol = if (bold) 6 else 5
        var x = 0.0
        for (ch in text) {
            val g = if (ch == '0') listOf(14, 17, 17, 17, 17, 17, 14) else glyph(ch)
            if (ch == ' ' || g == null) {
                x += 4 * cw
                continue
            }
            if (out != null) {
                for (row in 0 until 7) {
                    val bits = if (bold) (g[row] shl 1) or g[row] else g[row]
                    val top = if (bold) 0x20 else 0x10
                    var c = 0
                    while (c < ncol) {
                        if (bits and (top shr c) == 0) {
                            c++
                            continue
                        }
                        var e = c
                        while (e < ncol && bits and (top shr e) != 0) e++
                        // rect(s0, t0, s1, t1) emits [s0, t0, s1, t0, s1, t1, s0, t1],
                        // so index 6 repeats the first argument, not the third.
                        out.add(
                            Mark.Poly(
                                listOf(
                                    s0 + x + c * cw - ov,
                                    baseT - (7 - row) * p - ov,
                                    s0 + x + e * cw + ov,
                                    baseT - (7 - row) * p - ov,
                                    s0 + x + e * cw + ov,
                                    baseT - (6 - row) * p + ov,
                                    s0 + x + c * cw - ov,
                                    baseT - (6 - row) * p + ov,
                                )
                            )
                        )
                        c = e
                    }
                }
            }
            x += (ncol + 1) * cw
        }
        return maxOf(0.0, x - cw)
    }

    fun dotRows(rows: List<String>, s0: Double, t0: Double, ps: Double, pt: Double, d: Double, out: MutableList<Mark>) {
        rows.forEachIndexed { r, row ->
            row.forEachIndexed { c, cell ->
                if (cell == '#') out.add(Mark.Circle(s = s0 + c * ps, t = t0 + r * pt, r = d / 2))
            }
        }
    }

    fun dotsText(
        text: String,
        face: String = "names",
        ps: Double = 0.1155,
        pt: Double = 0.0984,
        d: Double = 0.114,
        space: Int = 4,
        s0: Double = 0.0,
        baseT: Double = 0.0,
        out: MutableList<Mark>? = null,
    ): Double {
        val (ncol, nrow, advance) = FACE[face]!!
        var x = 0.0
        var i = 0
        while (i < text.length) {
            if (text[i] == ' ') {
                x += space * ps
                i++
                continue
            }
            val ch = text[i]
            i++
            val roman3 = text.substring(i - 1, minOf(i + 2, text.length)) == "III" &&
                (i + 2 == text.length || text[i + 2] == ' ') && i > 1 && text[i - 2] != ' ' && text[i - 2] != 'I'
            val roman2 = text.substring(i - 1, minOf(i + 1, text.length)) == "II" &&
                (i + 1 == text.length || text[i + 1] == ' ') && i > 1 && text[i - 2] == ' '
            val rows: List<String>? = when {
                (face == "names" || face == "matrix57") && roman3 -> {
                    val rows = if (face == "names") faces.namesRoman3 else List(7) { "#.#.#" }
                    i += 2
                    rows
                }
                face == "names" && roman2 -> {
                    val rows = faces.namesRoman2
                    i += 1
                    rows
                }
                face == "matrix57" -> {
                    val bits = if (ch.uppercaseChar() == 'D') {
                        listOf(30, 17, 17, 17, 17, 17, 30)
                    } else {
                        glyph(ch)
                    }
                    bits?.map { b ->
                        (0 until 5).joinToString("") { j -> if (b and (16 shr j) != 0) "#" else "." }
                    }
                }
                face == "tiny" -> faces.tinyTable.getOrNull(ch.digitToIntOrNull() ?: -1)
                else -> facesNamesOrNull(face, ch)
            }
            if (rows != null && out != null) {
                dotRows(rows, s0 + x + d / 2, baseT - d / 2 - (nrow - 1) * pt, ps, pt, d, out)
            }
            x += advance * ps
        }
        return maxOf(0.0, x - (advance - ncol + 1) * ps + d)
    }

    private fun facesNamesOrNull(face: String, ch: Char): List<String>? =
        when (face) {
            "names" -> faces.names[ch.uppercaseChar().toString()]
            "numbers" -> faces.numbers[ch.uppercaseChar().toString()]
            "small" -> faces.small[ch.uppercaseChar().toString()]
            else -> null
        }

    fun fitWords(text: String, width: Double, measure: (String) -> Double): String {
        var s = text
        while (s.isNotEmpty() && measure(s) > width) {
            val cut = s.lastIndexOf(' ')
            s = if (cut > 0) s.substring(0, cut) else s.dropLast(1)
        }
        return s
    }

    fun dxBits(dx: Int, frame: Int, half: Boolean): List<Int> {
        val bits = IntArray(23)
        val p1 = (dx shr 4) and 127
        val p2 = dx and 15
        val f = frame.coerceIn(0, 63)
        for (i in 0 until 7) bits[1 + i] = (p1 shr (6 - i)) and 1
        for (i in 0 until 4) bits[9 + i] = (p2 shr (3 - i)) and 1
        for (i in 0 until 6) bits[13 + i] = (f shr (5 - i)) and 1
        bits[19] = if (half) 1 else 0
        bits[21] = bits.slice(0 until 21).sum() % 2
        return bits.toList()
    }

    fun dxTracks(bits: List<Int>): Pair<IntArray, IntArray> {
        val clock = IntArray(31) { i -> if (i < 5 || i >= 28) 1 else (i - 5) % 2 }
        val data = IntArray(31) { i ->
            when {
                i < 5 -> if (i % 2 == 0) 1 else 0
                i >= 28 -> if ((i - 28) % 2 == 0) 1 else 0
                else -> bits[i - 5]
            }
        }
        return clock to data
    }

    fun sevenSegment(text: String, h: Double, skew: Double = tan(8 * Math.PI / 180)): List<List<Double>> {
        val segments = listOf(
            "abcdef", "bc", "abged", "abgcd", "fgbc", "afgcd", "afgedc", "abc", "abcdefg", "abcdfg",
        )
        val w = 0.52 * h
        val th = 0.14 * h
        var x = 0.0
        val polys = ArrayList<List<Double>>()
        fun add(x0: Double, y0: Double, ww: Double, hh: Double) {
            polys.add(
                listOf(
                    x0 + skew * y0, y0,
                    x0 + ww + skew * y0, y0,
                    x0 + ww + skew * (y0 + hh), y0 + hh,
                    x0 + skew * (y0 + hh), y0 + hh,
                )
            )
        }
        for (ch in text) {
            when {
                ch == ' ' -> { x += 0.45 * h; continue }
                ch == '\'' -> { add(x, 0.72 * h, th, 0.28 * h); x += 0.35 * h; continue }
                !ch.isDigit() -> { x += 0.45 * h; continue }
            }
            val gap = 0.6 * th
            for (seg in segments[ch.digitToInt()]) {
                when (seg) {
                    'a' -> add(x + gap, h - th, w - 2 * gap, th)
                    'g' -> add(x + gap, 0.5 * h - 0.5 * th, w - 2 * gap, th)
                    'd' -> add(x + gap, 0.0, w - 2 * gap, th)
                    'f' -> add(x, 0.5 * h + 0.3 * th, th, 0.5 * h - 0.9 * th)
                    'b' -> add(x + w - th, 0.5 * h + 0.3 * th, th, 0.5 * h - 0.9 * th)
                    'e' -> add(x, 0.6 * th, th, 0.5 * h - 0.9 * th)
                    'c' -> add(x + w - th, 0.6 * th, th, 0.5 * h - 0.9 * th)
                }
            }
            x += w + 0.28 * h
        }
        return polys
    }

    fun sevenWidth(text: String, h: Double): Double {
        var x = 0.0
        for (c in text) x += when (c) {
            ' ' -> 0.45 * h
            '\'' -> 0.35 * h
            else -> 0.80 * h
        }
        return maxOf(0.0, x - 0.28 * h)
    }

    fun dateDots(text: String, h: Double, emit: ((Double, Double, Double) -> Unit)? = null): Double {
        val p = h / 7
        var x = 0.0
        for (ch in text) {
            val g = glyph(ch)
            if (ch == ' ' || g == null) {
                x += 4 * p
                continue
            }
            for (row in 0 until 7) {
                for (col in 0 until 5) {
                    if (g[row] and (16 shr col) != 0) emit?.invoke(x + (col + 0.5) * p, (6 - row + 0.5) * p, p)
                }
            }
            x += 6 * p
        }
        return maxOf(0.0, x - p)
    }

    companion object {
        /** `[ncol, nrow, advance]` per dot face. */
        private val FACE: Map<String, Triple<Int, Int, Int>> = mapOf(
            "names" to Triple(7, 9, 9),
            "numbers" to Triple(12, 16, 14),
            "small" to Triple(8, 12, 10),
            "tiny" to Triple(3, 5, 4),
            "matrix57" to Triple(5, 7, 6),
        )

        fun rect(s0: Double, t0: Double, s1: Double, t1: Double): Mark.Poly =
            Mark.Poly(listOf(s0, t0, s1, t0, s1, t1, s0, t1))
    }
}
