package io.github.chocoorange27.filmedge.core

import java.io.File

/** Measures a text run in millimetres, exactly as `src/type.cjs` does. */
interface TextWidthMeasurer {
    fun textWidth(text: String, options: TextOptions): Double
}

/**
 * A measurer that picks the face `src/type.cjs` would load, from a set keyed
 * by file name.
 */
class FontSetMeasurer(private val fonts: Map<String, OtfTextWidthMeasurer>) : TextWidthMeasurer {
    override fun textWidth(text: String, options: TextOptions): Double =
        fonts.getValue(OtfTextWidthMeasurer.fileNameFor(options)).textWidth(text, options)
}

data class TextOptions(
    val sizeMM: Double,
    val trackingMM: Double = 0.0,
    val hscale: Double = 1.0,
    val weight: String = "bold",
    val nativeFont: String? = null,
)

/**
 * A pure Kotlin OpenType reader for the three bundled Nimbus faces.
 *
 * `src/type.cjs` measures with opentype.js, which reads advances from `hmtx`,
 * maps characters through one `cmap` subtable, and takes kerning from the
 * `kern` feature's GPOS lookups, falling back to a legacy `kern` table only
 * when the font has no GPOS at all. This reader reproduces those steps from
 * the raw bytes -- including the subtable and lookup scan order -- so the two
 * agree bit for bit without a JNI round trip.
 */
class OtfTextWidthMeasurer private constructor(private val font: OtfFont) : TextWidthMeasurer {

    override fun textWidth(text: String, options: TextOptions): Double {
        val sizeMM = options.sizeMM
        // advanceWidth and unitsPerEm are both Int, so each division has to be
        // widened before it happens: 556 / 1000 is 0 in integer arithmetic.
        val unitsPerEm = font.unitsPerEm.toDouble()
        var x = 0.0
        for (i in text.indices) {
            val g = font.charToGlyph(text[i])
            x += font.advanceWidth(g).toDouble() / unitsPerEm * sizeMM
            if (i < text.length - 1) {
                val next = font.charToGlyph(text[i + 1])
                x += options.trackingMM + font.kerning(g, next).toDouble() / unitsPerEm * sizeMM
            }
        }
        return x * options.hscale
    }

    /** The `hmtx` advance of one character, in font units. Exposed for tests. */
    fun advanceOf(c: Char): Int = font.advanceWidth(font.charToGlyph(c))

    /** The kerning of one pair, in font units. Exposed for tests. */
    fun kerningOf(left: Char, right: Char): Int =
        font.kerning(font.charToGlyph(left), font.charToGlyph(right))

    companion object {
        const val REGULAR = "NimbusSans-Regular.otf"
        const val BOLD = "NimbusSans-Bold.otf"
        const val MONO_BOLD = "NimbusMonoPS-Bold.otf"

        val ALL_FILES = listOf(REGULAR, BOLD, MONO_BOLD)

        /** The face `src/type.cjs` `font()` picks for an imprint. */
        fun fileNameFor(options: TextOptions): String = when {
            options.nativeFont == "Menlo-Bold" -> MONO_BOLD
            options.weight == "regular" -> REGULAR
            else -> BOLD
        }

        fun fromBytes(bytes: ByteArray): OtfTextWidthMeasurer =
            OtfTextWidthMeasurer(OtfFont.parse(bytes))

        fun fromFile(file: File): OtfTextWidthMeasurer = fromBytes(file.readBytes())

        /** Loads the three faces from a directory, keyed by file name. */
        fun loadDirectory(directory: File): Map<String, OtfTextWidthMeasurer> =
            ALL_FILES.associateWith { fromFile(File(directory, it)) }
    }
}

/** Big-endian reads over the font bytes. */
internal class ByteReader(val bytes: ByteArray) {
    fun u16(offset: Int): Int =
        ((bytes[offset].toInt() and 0xFF) shl 8) or (bytes[offset + 1].toInt() and 0xFF)

    fun s16(offset: Int): Int = u16(offset).toShort().toInt()

    fun u32(offset: Int): Int =
        ((bytes[offset].toInt() and 0xFF) shl 24) or
            ((bytes[offset + 1].toInt() and 0xFF) shl 16) or
            ((bytes[offset + 2].toInt() and 0xFF) shl 8) or
            (bytes[offset + 3].toInt() and 0xFF)

    fun tag(offset: Int): String = String(bytes, offset, 4, Charsets.US_ASCII)

    /** The xAdvance field of a ValueRecord, or 0 when the format omits it. */
    fun xAdvance(offset: Int, valueFormat: Int): Int {
        if (valueFormat and 4 == 0) return 0
        var cursor = offset
        if (valueFormat and 1 != 0) cursor += 2
        if (valueFormat and 2 != 0) cursor += 2
        return s16(cursor)
    }

    companion object {
        fun valueRecordSize(format: Int): Int {
            var size = 0
            for (bit in 0..7) if (format and (1 shl bit) != 0) size += 2
            return size
        }
    }
}

/**
 * The slice of an OpenType file the measurer needs: `head`, `hhea`, `maxp`,
 * `hmtx`, `cmap`, and either `GPOS` or `kern`.
 */
internal class OtfFont(
    val unitsPerEm: Int,
    private val numGlyphs: Int,
    private val numberOfHMetrics: Int,
    private val hmtxOffset: Int,
    private val cmap: Map<Int, Int>,
    private val hasGpos: Boolean,
    private val pairLookups: List<List<PairPosSubtable>>,
    private val kernPairs: Map<Long, Int>,
    private val reader: ByteReader,
) {
    fun charToGlyph(c: Char): Int {
        val index = cmap[c.code] ?: 0
        return if (index in 0 until numGlyphs) index else 0
    }

    fun advanceWidth(glyph: Int): Int {
        // Past numberOfHMetrics the last metric repeats, as parseHmtxTableAll does.
        val index = if (glyph < numberOfHMetrics) glyph else numberOfHMetrics - 1
        if (index < 0) return 0
        return reader.u16(hmtxOffset + index * 4)
    }

    fun kerning(left: Int, right: Int): Int {
        if (hasGpos) {
            // opentype.js keeps the (possibly empty) lookup list and answers 0
            // from it, so a GPOS font never consults a legacy kern table.
            for (lookup in pairLookups) {
                for (subtable in lookup) {
                    val covIndex = subtable.coverage.index(left)
                    if (covIndex < 0) continue
                    when (subtable.format) {
                        1 -> {
                            val pairSet = subtable.pairSets[covIndex]
                            for (pair in pairSet) {
                                if (pair.second == right) return pair.xAdvance
                            }
                        }
                        2 -> {
                            val class1 = subtable.classDef1.glyphClass(left)
                            val class2 = subtable.classDef2.glyphClass(right)
                            return subtable.classXAdvance(class1, class2)
                        }
                    }
                }
            }
            return 0
        }
        return kernPairs[(left.toLong() shl 32) or right.toLong()] ?: 0
    }

    internal data class PairValue(val second: Int, val xAdvance: Int)

    internal class Coverage(
        private val format: Int,
        private val glyphs: IntArray,
        private val ranges: IntArray,
    ) {
        /** Format 1 binary searches a sorted glyph list; format 2 scans ranges. */
        fun index(glyph: Int): Int {
            if (format == 1) {
                var low = 0
                var high = glyphs.size - 1
                while (low <= high) {
                    val mid = (low + high) ushr 1
                    val value = glyphs[mid]
                    if (value == glyph) return mid
                    if (value < glyph) low = mid + 1 else high = mid - 1
                }
                return -1
            }
            for (i in ranges.indices step 3) {
                if (glyph in ranges[i]..ranges[i + 1]) return ranges[i + 2] + glyph - ranges[i]
            }
            return -1
        }
    }

    internal class ClassDef(
        private val format: Int,
        private val startGlyph: Int,
        private val classes: IntArray,
        private val ranges: IntArray,
    ) {
        fun glyphClass(glyph: Int): Int {
            if (format == 1) {
                return if (glyph >= startGlyph && glyph < startGlyph + classes.size) {
                    classes[glyph - startGlyph]
                } else {
                    0
                }
            }
            for (i in ranges.indices step 3) {
                if (glyph in ranges[i]..ranges[i + 1]) return ranges[i + 2]
            }
            return 0
        }
    }

    internal class PairPosSubtable(
        val format: Int,
        val coverage: Coverage,
        val pairSets: List<List<PairValue>>,
        val classDef1: ClassDef,
        val classDef2: ClassDef,
        private val class1Count: Int,
        private val class2Count: Int,
        private val classRecords: Int,
        private val valueFormat1: Int,
        private val valueFormat2: Int,
        private val reader: ByteReader,
    ) {
        fun classXAdvance(class1: Int, class2: Int): Int {
            if (class1 >= class1Count || class2 >= class2Count) return 0
            val recordSize = ByteReader.valueRecordSize(valueFormat1) +
                ByteReader.valueRecordSize(valueFormat2)
            val record = classRecords + (class1 * class2Count + class2) * recordSize
            return reader.xAdvance(record, valueFormat1)
        }
    }

    companion object {
        private data class TableRecord(val offset: Int, val length: Int)

        fun parse(bytes: ByteArray): OtfFont {
            val reader = ByteReader(bytes)
            val numTables = reader.u16(4)
            val tables = HashMap<String, TableRecord>()
            for (i in 0 until numTables) {
                val record = 12 + i * 16
                tables[reader.tag(record)] = TableRecord(reader.u32(record + 8), reader.u32(record + 12))
            }
            val head = requireNotNull(tables["head"]) { "missing head table" }
            val hhea = requireNotNull(tables["hhea"]) { "missing hhea table" }
            val maxp = requireNotNull(tables["maxp"]) { "missing maxp table" }
            val hmtx = requireNotNull(tables["hmtx"]) { "missing hmtx table" }
            val cmap = requireNotNull(tables["cmap"]) { "missing cmap table" }

            val gpos = tables["GPOS"]
            val pairLookups = if (gpos != null) parseKernLookups(reader, gpos.offset) else emptyList()
            val kernPairs = if (gpos == null) {
                tables["kern"]?.let { parseKernTable(reader, it.offset) } ?: emptyMap()
            } else {
                emptyMap()
            }

            return OtfFont(
                unitsPerEm = reader.u16(head.offset + 18),
                numGlyphs = reader.u16(maxp.offset + 4),
                numberOfHMetrics = reader.u16(hhea.offset + 34),
                hmtxOffset = hmtx.offset,
                cmap = parseCmap(reader, cmap.offset),
                hasGpos = gpos != null,
                pairLookups = pairLookups,
                kernPairs = kernPairs,
                reader = reader,
            )
        }

        /**
         * opentype.js scans the `cmap` subtables from the last record backwards
         * and keeps the first acceptable one it meets (platform 3 encodings
         * 0/1/10, platform 0 encodings 0/1/2/3/4/6, or platform 1 encoding 0),
         * breaking early only once a format 14 table has also been seen.
         */
        private fun parseCmap(reader: ByteReader, start: Int): Map<Int, Int> {
            val numTables = reader.u16(start + 2)
            val platform3 = setOf(0, 1, 10)
            val platform0 = setOf(0, 1, 2, 3, 4, 6)
            var offset = -1
            var sawFormat14 = false
            for (i in numTables - 1 downTo 0) {
                val record = start + 4 + i * 8
                val platformId = reader.u16(record)
                val encodingId = reader.u16(record + 2)
                val acceptable = (platformId == 3 && encodingId in platform3) ||
                    (platformId == 0 && encodingId in platform0) ||
                    (platformId == 1 && encodingId == 0)
                if (acceptable) {
                    if (offset > 0) continue
                    offset = reader.u32(record + 4)
                    if (sawFormat14) break
                } else if (platformId == 0 && encodingId == 5) {
                    val candidate = reader.u32(record + 4)
                    if (reader.u16(start + candidate) == 14) {
                        sawFormat14 = true
                        if (offset > 0) break
                    }
                }
            }
            require(offset >= 0) { "No valid cmap sub-tables found." }
            return when (val format = reader.u16(start + offset)) {
                4 -> parseCmapFormat4(reader, start + offset)
                12, 13 -> parseCmapFormat12or13(reader, start + offset, format)
                else -> throw IllegalArgumentException("Unsupported cmap format $format")
            }
        }

        private fun parseCmapFormat4(reader: ByteReader, table: Int): Map<Int, Int> {
            val segCount = reader.u16(table + 6) shr 1
            val endCount = table + 14
            val startCount = table + 16 + segCount * 2
            val idDelta = table + 16 + segCount * 4
            val idRangeOffset = table + 16 + segCount * 6
            val map = HashMap<Int, Int>()
            // opentype.js drops the final sentinel segment.
            for (i in 0 until segCount - 1) {
                val end = reader.u16(endCount + i * 2)
                val first = reader.u16(startCount + i * 2)
                val delta = reader.s16(idDelta + i * 2)
                val rangeOffset = reader.u16(idRangeOffset + i * 2)
                for (c in first..end) {
                    val glyph = if (rangeOffset != 0) {
                        val address = idRangeOffset + i * 2 + rangeOffset + (c - first) * 2
                        val raw = reader.u16(address)
                        if (raw != 0) (raw + delta) and 0xFFFF else 0
                    } else {
                        (c + delta) and 0xFFFF
                    }
                    map[c] = glyph
                }
            }
            return map
        }

        private fun parseCmapFormat12or13(reader: ByteReader, table: Int, format: Int): Map<Int, Int> {
            val groupCount = reader.u32(table + 12)
            val map = HashMap<Int, Int>()
            for (i in 0 until groupCount) {
                val record = table + 16 + i * 12
                val startChar = reader.u32(record)
                val endChar = reader.u32(record + 4)
                var startGlyph = reader.u32(record + 8)
                for (c in startChar..endChar) {
                    map[c] = startGlyph
                    if (format == 12) startGlyph++
                }
            }
            return map
        }

        /** The `kern` feature's type 2 lookups for the default script. */
        private fun parseKernLookups(reader: ByteReader, gpos: Int): List<List<PairPosSubtable>> {
            val scriptList = gpos + reader.u16(gpos + 4)
            val featureList = gpos + reader.u16(gpos + 6)
            val lookupList = gpos + reader.u16(gpos + 8)

            // opentype.js resolves the feature through the default script's
            // default language system, taking the first featureIndex whose tag
            // matches, and keeps only lookup type 2.
            val scriptTag = defaultScriptTag(reader, scriptList) ?: return emptyList()
            val scriptOffset = scriptRecordOffset(reader, scriptList, scriptTag)
            if (scriptOffset < 0) return emptyList()
            val scriptTable = scriptList + scriptOffset
            val langSysOffset = reader.u16(scriptTable)
            if (langSysOffset == 0) return emptyList()
            val langSys = scriptTable + langSysOffset
            val featureCount = reader.u16(langSys + 4)
            val featureRecordCount = reader.u16(featureList)
            var lookupIndexes: List<Int>? = null
            for (i in 0 until featureCount) {
                val featureIndex = reader.u16(langSys + 6 + i * 2)
                if (featureIndex >= featureRecordCount) continue
                val record = featureList + 2 + featureIndex * 6
                if (reader.tag(record) != "kern") continue
                val featureTable = featureList + reader.u16(record + 4)
                val count = reader.u16(featureTable + 2)
                lookupIndexes = (0 until count).map { reader.u16(featureTable + 4 + it * 2) }
                break
            }
            val indexes = lookupIndexes ?: return emptyList()

            val lookupCount = reader.u16(lookupList)
            val result = ArrayList<List<PairPosSubtable>>()
            for (lookupIndex in indexes) {
                if (lookupIndex >= lookupCount) continue
                val lookup = lookupList + reader.u16(lookupList + 2 + lookupIndex * 2)
                if (reader.u16(lookup) != 2) continue
                val subtableCount = reader.u16(lookup + 4)
                val subtables = ArrayList<PairPosSubtable>(subtableCount)
                for (s in 0 until subtableCount) {
                    subtables.add(parsePairPos(reader, lookup + reader.u16(lookup + 6 + s * 2)))
                }
                result.add(subtables)
            }
            return result
        }

        private fun parsePairPos(reader: ByteReader, subtable: Int): PairPosSubtable {
            // PairPosFormat1/2: posFormat(0) coverageOffset(2) valueFormat1(4)
            // valueFormat2(6), then the format-specific fields from offset 8.
            val format = reader.u16(subtable)
            require(format == 1 || format == 2) { "GPOS lookup type 2 format must be 1 or 2, found $format" }
            val coverage = parseCoverage(reader, subtable + reader.u16(subtable + 2))
            val valueFormat1 = reader.u16(subtable + 4)
            val valueFormat2 = reader.u16(subtable + 6)
            val emptyClassDef = ClassDef(1, 0, IntArray(0), IntArray(0))
            return if (format == 1) {
                val pairSetCount = reader.u16(subtable + 8)
                val recordSize = 2 + ByteReader.valueRecordSize(valueFormat1) +
                    ByteReader.valueRecordSize(valueFormat2)
                val pairSets = ArrayList<List<PairValue>>(pairSetCount)
                for (i in 0 until pairSetCount) {
                    val pairSet = subtable + reader.u16(subtable + 10 + i * 2)
                    val pairCount = reader.u16(pairSet)
                    val pairs = ArrayList<PairValue>(pairCount)
                    for (p in 0 until pairCount) {
                        val record = pairSet + 2 + p * recordSize
                        pairs.add(
                            PairValue(
                                second = reader.u16(record),
                                xAdvance = reader.xAdvance(record + 2, valueFormat1),
                            )
                        )
                    }
                    pairSets.add(pairs)
                }
                PairPosSubtable(
                    format = 1,
                    coverage = coverage,
                    pairSets = pairSets,
                    classDef1 = emptyClassDef,
                    classDef2 = emptyClassDef,
                    class1Count = 0,
                    class2Count = 0,
                    classRecords = 0,
                    valueFormat1 = valueFormat1,
                    valueFormat2 = valueFormat2,
                    reader = reader,
                )
            } else {
                PairPosSubtable(
                    format = 2,
                    coverage = coverage,
                    pairSets = emptyList(),
                    classDef1 = parseClassDef(reader, subtable + reader.u16(subtable + 8)),
                    classDef2 = parseClassDef(reader, subtable + reader.u16(subtable + 10)),
                    class1Count = reader.u16(subtable + 12),
                    class2Count = reader.u16(subtable + 14),
                    classRecords = subtable + 16,
                    valueFormat1 = valueFormat1,
                    valueFormat2 = valueFormat2,
                    reader = reader,
                )
            }
        }

        private fun parseCoverage(reader: ByteReader, offset: Int): Coverage =
            when (val format = reader.u16(offset)) {
                1 -> {
                    val count = reader.u16(offset + 2)
                    Coverage(1, IntArray(count) { reader.u16(offset + 4 + it * 2) }, IntArray(0))
                }
                2 -> {
                    val count = reader.u16(offset + 2)
                    val ranges = IntArray(count * 3)
                    for (i in 0 until count) {
                        val record = offset + 4 + i * 6
                        ranges[i * 3] = reader.u16(record)
                        ranges[i * 3 + 1] = reader.u16(record + 2)
                        ranges[i * 3 + 2] = reader.u16(record + 4)
                    }
                    Coverage(2, IntArray(0), ranges)
                }
                else -> throw IllegalArgumentException("Coverage format must be 1 or 2, found $format")
            }

        private fun parseClassDef(reader: ByteReader, offset: Int): ClassDef =
            when (val format = reader.u16(offset)) {
                1 -> {
                    val startGlyph = reader.u16(offset + 2)
                    val count = reader.u16(offset + 4)
                    ClassDef(1, startGlyph, IntArray(count) { reader.u16(offset + 6 + it * 2) }, IntArray(0))
                }
                2 -> {
                    val count = reader.u16(offset + 2)
                    val ranges = IntArray(count * 3)
                    for (i in 0 until count) {
                        val record = offset + 4 + i * 6
                        ranges[i * 3] = reader.u16(record)
                        ranges[i * 3 + 1] = reader.u16(record + 2)
                        ranges[i * 3 + 2] = reader.u16(record + 4)
                    }
                    ClassDef(2, 0, IntArray(0), ranges)
                }
                else -> ClassDef(format, 0, IntArray(0), IntArray(0))
            }

        /** "DFLT" when present, otherwise "latn", otherwise none. */
        private fun defaultScriptTag(reader: ByteReader, scriptList: Int): String? {
            val count = reader.u16(scriptList)
            var hasLatn = false
            for (i in 0 until count) {
                val name = reader.tag(scriptList + 2 + i * 6)
                if (name == "DFLT") return name
                if (name == "latn") hasLatn = true
            }
            return if (hasLatn) "latn" else null
        }

        private fun scriptRecordOffset(reader: ByteReader, scriptList: Int, wanted: String): Int {
            val count = reader.u16(scriptList)
            for (i in 0 until count) {
                val record = scriptList + 2 + i * 6
                if (reader.tag(record) == wanted) return reader.u16(record + 4)
            }
            return -1
        }

        /** The legacy `kern` table, used only by fonts without GPOS. */
        private fun parseKernTable(reader: ByteReader, start: Int): Map<Long, Int> {
            val pairs = HashMap<Long, Int>()
            val version = reader.u16(start)
            var cursor = start + 2
            if (version == 0) {
                cursor += 2 // nTables
                require(reader.u16(cursor) == 0) { "Unsupported kern sub-table version." }
                cursor += 2 // subtable version
                cursor += 2 // length
                cursor += 2 // coverage
                cursor += 2 // reserved
                val nPairs = reader.u16(cursor)
                cursor += 2
                cursor += 6 // searchRange, entrySelector, rangeShift
                for (i in 0 until nPairs) {
                    pairs[(reader.u16(cursor).toLong() shl 32) or reader.u16(cursor + 2).toLong()] =
                        reader.s16(cursor + 4)
                    cursor += 6
                }
            } else if (version == 1) {
                val nTables = reader.u32(cursor)
                cursor += 4
                if (nTables > 0) {
                    cursor += 4 // length
                    val coverage = reader.u16(cursor)
                    cursor += 2
                    cursor += 2 // tupleIndex
                    if ((coverage and 0xFF) == 0) {
                        val nPairs = reader.u16(cursor)
                        cursor += 2 + 6
                        for (i in 0 until nPairs) {
                            pairs[(reader.u16(cursor).toLong() shl 32) or reader.u16(cursor + 2).toLong()] =
                                reader.s16(cursor + 4)
                            cursor += 6
                        }
                    }
                }
            }
            return pairs
        }
    }
}
