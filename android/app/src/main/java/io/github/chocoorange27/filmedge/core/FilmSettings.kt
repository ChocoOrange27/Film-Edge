package io.github.chocoorange27.filmedge.core

import kotlinx.serialization.Serializable
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/**
 * The normalised settings record, matching `src/settings.cjs`.
 *
 * Every field is non-null after [normalize]; the JavaScript version keeps
 * `undefined` fields out of the object, which the fixture's
 * `normalizedSettings` never shows because every default is present.
 */
@Serializable
data class FilmSettings(
    val stockId: String,
    val format: String,
    val view: String,
    val gate: String,
    val holes: String,
    val cameraSeed: Int,
    val frameSeed: Int,
    val frameNumber: Int,
    val rotation: Int,
    val orientation: String,
    val perforation: String,
    val edgeText: String,
    val showText: Boolean,
    val edgeBrightness: Double,
    val fog: Double,
    val leaks: Double,
    val cropX: Double,
    val cropY: Double,
    val zoom: Double,
    val dateEnabled: Boolean,
    val dateStyle: String,
    val dateText: String,
    val datePlacement: String,
    val dateCorner: String,
    val dateSize: Double,
    val dateBrightness: Double,
    val exportFormat: String,
    val quality: Int,
    val longEdge: Int,
    val autoNumber: Boolean,
    val exportSuffix: String,
)

/**
 * The permissive input form. A field left null is not supplied, which is how
 * `settings(input)` treats `undefined`; a supplied value is coerced, clamped or
 * rejected exactly as the desktop version does.
 */
data class FilmSettingsInput(
    val stockId: String? = null,
    val format: String? = null,
    val view: String? = null,
    val gate: String? = null,
    val holes: String? = null,
    val cameraSeed: Double? = null,
    val frameSeed: Double? = null,
    val frameNumber: Double? = null,
    val rotation: Double? = null,
    val orientation: String? = null,
    val perforation: String? = null,
    val edgeText: String? = null,
    val showText: Any? = null,
    val edgeBrightness: Double? = null,
    val fog: Double? = null,
    val leaks: Double? = null,
    val cropX: Double? = null,
    val cropY: Double? = null,
    val zoom: Double? = null,
    val dateEnabled: Any? = null,
    val dateStyle: String? = null,
    val dateText: String? = null,
    val datePlacement: String? = null,
    val dateCorner: String? = null,
    val dateSize: Double? = null,
    val dateBrightness: Double? = null,
    val exportFormat: String? = null,
    val quality: Double? = null,
    val longEdge: Double? = null,
    val autoNumber: Any? = null,
    val exportSuffix: String? = null,
)

object FilmSettingsRules {
    val defaults = FilmSettings(
        stockId = "kodak_portra_400",
        format = "135",
        view = "strip",
        gate = "auto",
        holes = "white",
        cameraSeed = 42,
        frameSeed = 1,
        frameNumber = 1,
        rotation = 0,
        orientation = "auto",
        perforation = "auto",
        edgeText = "",
        showText = true,
        edgeBrightness = 1.0,
        fog = 1.0,
        leaks = 0.0,
        cropX = 0.0,
        cropY = 0.0,
        zoom = 1.0,
        dateEnabled = false,
        dateStyle = "lcd",
        dateText = "'26 11 16",
        datePlacement = "frame",
        dateCorner = "br",
        dateSize = 1.0,
        dateBrightness = 1.0,
        exportFormat = "jpeg",
        quality = 95,
        longEdge = 0,
        autoNumber = true,
        exportSuffix = "_film-edge",
    )

    val limits: Map<String, Pair<Double, Double>> = mapOf(
        "cameraSeed" to (0.0 to 2147483647.0),
        "frameSeed" to (0.0 to 2147483647.0),
        "frameNumber" to (0.0 to 99.0),
        "rotation" to (0.0 to 3.0),
        "edgeBrightness" to (0.2 to 3.0),
        "fog" to (0.0 to 4.0),
        "leaks" to (0.0 to 4.0),
        "cropX" to (-1.0 to 1.0),
        "cropY" to (-1.0 to 1.0),
        "zoom" to (1.0 to 3.0),
        "dateSize" to (0.4 to 3.0),
        "dateBrightness" to (0.2 to 3.0),
        "quality" to (40.0 to 100.0),
        "longEdge" to (0.0 to 30000.0),
    )

    val options: Map<String, List<String>> = mapOf(
        "view" to listOf("strip", "filed"),
        "gate" to listOf("auto", "square", "rounded", "eared", "kicked", "shouldered"),
        "holes" to listOf("white", "black", "transparent"),
        "orientation" to listOf("auto", "landscape", "portrait"),
        "perforation" to listOf("auto", "none", "ks65"),
        "dateStyle" to listOf("lcd", "dots", "data"),
        "datePlacement" to listOf("frame", "between"),
        "dateCorner" to listOf("br", "bl", "tr", "tl"),
        "exportFormat" to listOf("jpeg", "png", "tiff"),
    )

    private val suffixIllegal = Regex("[<>:\"/\\\\|?*\\u0000-\\u001f]")
    private val nonPrintable = Regex("[^\\u0020-\\u007e]")

    private fun clamp(key: String, value: Double?): Double? {
        val range = limits[key] ?: return value
        if (value == null || !value.isFinite()) return null
        return min(range.second, max(range.first, value))
    }

    private fun pick(key: String, value: String?): String? =
        if (value != null && options[key]?.contains(value) == true) value else null

    /** `Math.round` rounds half towards +infinity, unlike Kotlin's roundToInt. */
    private fun jsRound(value: Double): Int = floor(value + 0.5).toInt()

    fun normalize(input: FilmSettingsInput?, catalog: Catalog): FilmSettings {
        val d = defaults
        val stockId = input?.stockId ?: d.stockId
        val format = input?.format ?: d.format
        return FilmSettings(
            stockId = if (catalog.stocks.any { it.id == stockId }) stockId else d.stockId,
            format = if (catalog.formats.any { it.id == format }) format else d.format,
            view = pick("view", input?.view) ?: d.view,
            gate = pick("gate", input?.gate) ?: d.gate,
            holes = pick("holes", input?.holes) ?: d.holes,
            cameraSeed = jsRound(clamp("cameraSeed", input?.cameraSeed) ?: d.cameraSeed.toDouble()),
            frameSeed = jsRound(clamp("frameSeed", input?.frameSeed) ?: d.frameSeed.toDouble()),
            frameNumber = jsRound(clamp("frameNumber", input?.frameNumber) ?: d.frameNumber.toDouble()),
            rotation = jsRound(clamp("rotation", input?.rotation) ?: d.rotation.toDouble()),
            orientation = pick("orientation", input?.orientation) ?: d.orientation,
            perforation = pick("perforation", input?.perforation) ?: d.perforation,
            edgeText = (input?.edgeText ?: d.edgeText).take(80).uppercase(),
            showText = booleanOf(input?.showText, d.showText),
            edgeBrightness = clamp("edgeBrightness", input?.edgeBrightness) ?: d.edgeBrightness,
            fog = clamp("fog", input?.fog) ?: d.fog,
            leaks = clamp("leaks", input?.leaks) ?: d.leaks,
            cropX = clamp("cropX", input?.cropX) ?: d.cropX,
            cropY = clamp("cropY", input?.cropY) ?: d.cropY,
            zoom = clamp("zoom", input?.zoom) ?: d.zoom,
            dateEnabled = booleanOf(input?.dateEnabled, d.dateEnabled),
            dateStyle = pick("dateStyle", input?.dateStyle) ?: d.dateStyle,
            dateText = (input?.dateText ?: d.dateText)
                .take(100)
                .replace(nonPrintable, "")
                .take(48),
            datePlacement = pick("datePlacement", input?.datePlacement) ?: d.datePlacement,
            dateCorner = pick("dateCorner", input?.dateCorner) ?: d.dateCorner,
            dateSize = clamp("dateSize", input?.dateSize) ?: d.dateSize,
            dateBrightness = clamp("dateBrightness", input?.dateBrightness) ?: d.dateBrightness,
            exportFormat = pick("exportFormat", input?.exportFormat) ?: d.exportFormat,
            quality = jsRound(clamp("quality", input?.quality) ?: d.quality.toDouble()),
            longEdge = jsRound(clamp("longEdge", input?.longEdge) ?: d.longEdge.toDouble()),
            autoNumber = booleanOf(input?.autoNumber, d.autoNumber),
            exportSuffix = (input?.exportSuffix ?: d.exportSuffix)
                .take(100)
                .replace(suffixIllegal, "")
                .take(40)
                .ifEmpty { d.exportSuffix },
        )
    }

    /**
     * Mirrors `src/settings.cjs`: `undefined` (null) keeps the default; any
     * supplied value evaluates `value === true`.
     */
    private fun booleanOf(value: Any?, fallback: Boolean): Boolean =
        if (value == null) fallback else value == true
}

fun FilmSettings.toInput(): FilmSettingsInput = FilmSettingsInput(
    stockId = stockId,
    format = format,
    view = view,
    gate = gate,
    holes = holes,
    cameraSeed = cameraSeed.toDouble(),
    frameSeed = frameSeed.toDouble(),
    frameNumber = frameNumber.toDouble(),
    rotation = rotation.toDouble(),
    orientation = orientation,
    perforation = perforation,
    edgeText = edgeText,
    showText = showText,
    edgeBrightness = edgeBrightness,
    fog = fog,
    leaks = leaks,
    cropX = cropX,
    cropY = cropY,
    zoom = zoom,
    dateEnabled = dateEnabled,
    dateStyle = dateStyle,
    dateText = dateText,
    datePlacement = datePlacement,
    dateCorner = dateCorner,
    dateSize = dateSize,
    dateBrightness = dateBrightness,
    exportFormat = exportFormat,
    quality = quality.toDouble(),
    longEdge = longEdge.toDouble(),
    autoNumber = autoNumber,
    exportSuffix = exportSuffix,
)
