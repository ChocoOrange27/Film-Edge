package io.github.chocoorange27.filmedge.core

import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.sqrt

/**
 * SplitMix64, ported from SpektraLab FilmGeometry.swift (GPL-3.0-or-later).
 *
 * The state is held as [ULong] so the sequence wraps modulo 2^64 exactly as
 * the JavaScript BigInt implementation does. The seed is taken as a [Long] bit
 * pattern because [ULong] is a value class and a second constructor would erase
 * to the same JVM signature.
 */
class SplitMix64(seed: Long) {
    private var s: ULong = seed.toULong()

    fun next(): ULong {
        s += 0x9E3779B97F4A7C15uL
        var z = s
        z = (z xor (z shr 30)) * 0xBF58476D1CE4E5B9uL
        z = (z xor (z shr 27)) * 0x94D049BB133111EBuL
        return z xor (z shr 31)
    }

    fun uni(a: Double = 0.0, b: Double = 1.0): Double =
        a + (b - a) * (next() shr 11).toDouble() / 9007199254740992.0

    fun normal(): Double =
        sqrt(-2.0 * ln(max(uni(), 1e-12))) * cos(2.0 * Math.PI * uni())

    companion object {
        /**
         * Mirrors `SplitMix64.stream(seed, level, purpose)`. The result is the
         * unsigned 64-bit value's bit pattern; [ULong] arithmetic reproduces the
         * JavaScript mask without an explicit one.
         */
        fun stream(seed: Long, level: Long, purpose: Long): Long =
            (
                seed.toULong() * 0x9E3779B97F4A7C15uL xor
                    (level.toULong() shl 40) xor
                    (purpose.toULong() shl 20) xor
                    0xD1B54A32D192ED03uL
                ).toLong()
    }
}
