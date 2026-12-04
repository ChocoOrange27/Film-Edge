package io.github.chocoorange27.filmedge.core

import kotlin.math.max
import kotlin.math.min

/**
 * Port of `app/crop.js`: the shared crop math. Coordinates are in the upright
 * photo's millimetres, and the module has no IPC, decoding or asynchronous
 * rendering dependency.
 */
object CropMath {
    private fun clamp(v: Double, a: Double, b: Double): Double = max(a, min(b, v))

    fun box(plan: Scene, settings: CropSettings): CropBox {
        val scale = max(plan.gateWidth / plan.sourceWidth, plan.gateHeight / plan.sourceHeight) * settings.zoom
        val width = plan.sourceWidth * scale
        val height = plan.sourceHeight * scale
        val rangeX = max(0.0, width - plan.gateWidth) / 2
        val rangeY = max(0.0, height - plan.gateHeight) / 2
        return CropBox(
            x = -width / 2 + settings.cropX * rangeX,
            y = -height / 2 + settings.cropY * rangeY,
            width = width,
            height = height,
            rangeX = rangeX,
            rangeY = rangeY,
        )
    }

    private fun inverseVector(plan: Scene, x: Double, y: Double): Pair<Double, Double> {
        val a = plan.photoLinear[0]
        val b = plan.photoLinear[1]
        val c = plan.photoLinear[2]
        val d = plan.photoLinear[3]
        val det = a * d - b * c
        return ((d * x - c * y) / det) to ((-b * x + a * y) / det)
    }

    fun pan(plan: Scene, start: CropSettings, dx: Double, dy: Double, pixelsPerMM: Double): CropSettings {
        val b = box(plan, start)
        val (x, y) = inverseVector(plan, dx / pixelsPerMM, dy / pixelsPerMM)
        return CropSettings(
            zoom = start.zoom,
            cropX = if (b.rangeX > 1e-8) clamp(start.cropX + x / b.rangeX, -1.0, 1.0) else 0.0,
            cropY = if (b.rangeY > 1e-8) clamp(start.cropY + y / b.rangeY, -1.0, 1.0) else 0.0,
        )
    }

    fun zoom(plan: Scene, settings: CropSettings, value: Double, point: List<Double>? = null): CropSettings {
        val target = clamp(value, 1.0, 3.0)
        val before = box(plan, settings)
        val after = box(plan, settings.copy(zoom = target))
        val local = if (point != null) {
            inverseVector(plan, point[0] - plan.photoCenter[0], point[1] - plan.photoCenter[1])
        } else {
            0.0 to 0.0
        }
        val u = (local.first - before.x) / before.width
        val v = (local.second - before.y) / before.height
        val x = local.first - u * after.width
        val y = local.second - v * after.height
        return CropSettings(
            zoom = target,
            cropX = if (after.rangeX > 1e-8) clamp((x + after.width / 2) / after.rangeX, -1.0, 1.0) else 0.0,
            cropY = if (after.rangeY > 1e-8) clamp((y + after.height / 2) / after.rangeY, -1.0, 1.0) else 0.0,
        )
    }

    fun retained(plan: Scene, settings: CropSettings): Double {
        val ratio = plan.gateWidth / plan.gateHeight
        val source = plan.sourceWidth.toDouble() / plan.sourceHeight
        return min(source / ratio, ratio / source) / (settings.zoom * settings.zoom)
    }
}

data class CropSettings(val zoom: Double, val cropX: Double, val cropY: Double)

data class CropBox(
    val x: Double,
    val y: Double,
    val width: Double,
    val height: Double,
    val rangeX: Double,
    val rangeY: Double,
)
