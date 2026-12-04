package io.github.chocoorange27.filmedge.core

import kotlin.math.expm1
import kotlin.math.ln1p
import kotlin.math.pow

/**
 * SpektraLab's developed rebate and edge hues, measured from real strips.
 * The print response maps additive exposures to linear scan RGB.
 *
 * Port of `src/film-material.cjs`.
 */
object FilmMaterial {
    const val PRINT_POWER = 1.45
    const val MARK_GAIN = 0.9

    fun toLinear(v: Double): Double =
        if (v <= 0.04045) v / 12.92 else ((v + 0.055) / 1.055).pow(2.4)

    fun toSrgb(v: Double): Double =
        if (v <= 0.0031308) 12.92 * v else 1.055 * v.pow(1.0 / 2.4) - 0.055

    /** `rgb(r g b)` with each channel rounded, matching `cssRgb`. */
    fun cssRgb(linear: List<Double>): String =
        "rgb(" + linear.joinToString(" ") { Math.round(255 * toSrgb(it)).toString() } + ")"

    fun imprintBlurMM(layout: FilmLayout): Double =
        if (layout.format.group == "120") 0.038 else 0.022

    fun filmMaterial(layout: FilmLayout): MaterialColors {
        val monochrome = layout.stock.kind == "b&w negative"
        val mediumFormat = layout.format.group == "120"
        val cinestill120 = mediumFormat && layout.stock.id == "cinestill_800t"
        val rebate = when {
            cinestill120 -> listOf(4.0, 4.0, 4.0)
            monochrome -> listOf(12.0, 12.0, 12.0)
            else -> listOf(14.0, 11.0, 9.0)
        }.map { toLinear(it / 255) }
        val ratios = if (mediumFormat) layout.stock.look.ink120 else layout.stock.look.ink135
        // CineStill 120 uses the pink-white print sampled from the Vision 2383 references.
        val inkRgb = when {
            cinestill120 -> listOf(200.0, 187.0, 201.0)
            layout.stock.id == "cinestill_800t" -> listOf(200.0, 150.0, 40.0)
            else -> ratios.map { 200 * it }
        }
        val ink = displayExposure(rebate, inkRgb.map { it / 255 })
        val fog = when {
            cinestill120 -> listOf(0.04, 0.055, 0.05)
            monochrome -> listOf(0.58, 0.58, 0.58)
            else -> listOf(0.78, 0.46, 0.30)
        }
        val wall = if (monochrome) listOf(0.70, 0.70, 0.70) else listOf(1.0, 0.42, 0.12)
        return MaterialColors(rebate = rebate, ink = ink, fog = fog, wall = wall)
    }

    fun displayExposure(rebate: List<Double>, srgb: List<Double>): List<Double> =
        srgb.mapIndexed { i, v ->
            val light = maxOf(0.0, (toLinear(v) - rebate[i]) / (1 - rebate[i]))
            (-ln1p(-light)).pow(1.0 / PRINT_POWER)
        }

    /** `stripeExposure` reads `#rrggbb`; [hex] must include the leading `#`. */
    fun stripeExposure(rebate: List<Double>, hex: String): List<Double> {
        val rgb = listOf(1, 3, 5).map { offset ->
            hex.substring(offset, offset + 2).toInt(16) / 255.0
        }
        return displayExposure(rebate, rgb)
    }

    fun develop(rebate: List<Double>, exposure: List<Double>, gain: Double = 1.0): List<Double> =
        rebate.mapIndexed { i, base ->
            base + (1 - base) * -expm1(-((exposure[i] * gain).pow(PRINT_POWER)))
        }
}

data class MaterialColors(
    val rebate: List<Double>,
    val ink: List<Double>,
    val fog: List<Double>,
    val wall: List<Double>,
)
