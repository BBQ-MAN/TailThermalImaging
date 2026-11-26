/*
 * Copyright (C) 2026 Damirusnik
 * Copyright (C) 2026 BBQ-MAN (Kelvinscope+ changes)
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program. If not, see <https://www.gnu.org/licenses/>.
 */
package com.fluxfilament.thermalcam

import kotlin.math.abs

/** How the picture on screen is drawn from the 80x60 sensor image. Display only; see [Smoothing]. */
enum class DetailMode {
    PIXELS,
    SMOOTH,

    /** Smooth, with lines of equal temperature drawn from the sensor's counts ([Contours]). */
    CONTOURS,

    /** The visible photo, aligned as in the blend, with the same lines over it. */
    PHOTO_CONTOURS,

    /**
     * The visible photo's own outlines laid over the thermal colours. Debug builds only: it
     * does what FLIR's patented MSX does, see docs/plus/msx-patent-review.md and decisions D-22.
     */
    EDGES,
}

/**
 * Making the 80x60 picture nicer to look at: a smooth enlargement, and the outlines
 * of the visible photo drawn over it.
 *
 * **Everything here is for the screen and nothing else.** The temperatures, the
 * spots, areas, line, Max/Min markers, alarm and log are all read from the sensor's
 * own pixels (`ThermalFrame.raw`) before any picture is made, and none of these
 * functions ever sees them: they take and return colours. An enlarged picture has
 * more pixels than the sensor has detectors, and the extra ones are interpolation,
 * not measurement - a hot pixel does not become a hot area of sixteen. The settings
 * screen says so beside the option.
 *
 * The enlargement is Catmull-Rom bicubic (the same family as every image editor's
 * "bicubic"): it passes through the original samples, reproduces straight ramps
 * exactly and, unlike plain bilinear, does not turn a sharp edge into a smear. The
 * outlines are a Sobel gradient of the visible photo's brightness, laid over the
 * thermal colours as light lines; where the photo has no edge the thermal colours
 * are left as they are.
 */
object Smoothing {

    /** [src] ARGB, [w] x [h], enlarged [factor] times in each direction. */
    fun bicubic(src: IntArray, w: Int, h: Int, factor: Int): IntArray {
        require(src.size == w * h && factor >= 1) { "bad size" }
        if (factor == 1) return src.copyOf()
        val ow = w * factor
        val oh = h * factor
        val phases = phases(factor)
        // One axis at a time, per channel, in floats; back to a byte only at the end.
        val mid = FloatArray(ow * h * 4)
        for (y in 0 until h) {
            for (x in 0 until ow) {
                val p = phases[x % factor]
                val x0 = x / factor + p.shift
                for (c in 0 until 4) {
                    var acc = 0f
                    for (k in 0 until 4) acc += p.w[k] * channel(src[y * w + (x0 + k - 1).coerceIn(0, w - 1)], c)
                    mid[(y * ow + x) * 4 + c] = acc
                }
            }
        }
        val out = IntArray(ow * oh)
        for (y in 0 until oh) {
            val p = phases[y % factor]
            val y0 = y / factor + p.shift
            for (x in 0 until ow) {
                var argb = 0
                for (c in 0 until 4) {
                    var acc = 0f
                    for (k in 0 until 4) acc += p.w[k] * mid[((y0 + k - 1).coerceIn(0, h - 1) * ow + x) * 4 + c]
                    argb = argb or ((acc.coerceIn(0f, 255f) + 0.5f).toInt().coerceAtMost(255) shl (24 - 8 * c))
                }
                out[y * ow + x] = argb
            }
        }
        return out
    }

    /** Where an output pixel falls between source samples, and the four weights for it. */
    private class Phase(val shift: Int, val w: FloatArray)

    /**
     * For each of the [factor] output pixels that sit within one source pixel: the
     * pixel centre's offset from the source centre is (r + 0.5) / factor - 0.5, which is
     * negative for the left half, and those belong between the sample before and this
     * one ([Phase.shift] -1). The weights are Catmull-Rom for the fractional part.
     */
    private fun phases(factor: Int): Array<Phase> = Array(factor) { r ->
        val offset = (r + 0.5f) / factor - 0.5f
        val shift = if (offset < 0f) -1 else 0
        val t = offset - shift
        val t2 = t * t
        val t3 = t2 * t
        Phase(
            shift,
            floatArrayOf(
                -0.5f * t3 + t2 - 0.5f * t,
                1.5f * t3 - 2.5f * t2 + 1f,
                -1.5f * t3 + 2f * t2 + 0.5f * t,
                0.5f * t3 - 0.5f * t2,
            ),
        )
    }

    private fun channel(argb: Int, c: Int) = ((argb ushr (24 - 8 * c)) and 0xFF).toFloat()

    /** Brightness 0..255 of an ARGB colour. */
    fun luma(argb: Int): Int =
        (((argb shr 16) and 0xFF) * 299 + ((argb shr 8) and 0xFF) * 587 + (argb and 0xFF) * 114) / 1000

    /** Sobel gradient magnitude of [gray] (0..255 per pixel), scaled into 0..255; the border is 0. */
    fun sobel(gray: IntArray, w: Int, h: Int): IntArray {
        val out = IntArray(w * h)
        for (y in 1 until h - 1) {
            for (x in 1 until w - 1) {
                fun g(dx: Int, dy: Int) = gray[(y + dy) * w + x + dx]
                val gx = -g(-1, -1) - 2 * g(-1, 0) - g(-1, 1) + g(1, -1) + 2 * g(1, 0) + g(1, 1)
                val gy = -g(-1, -1) - 2 * g(0, -1) - g(1, -1) + g(-1, 1) + 2 * g(0, 1) + g(1, 1)
                out[y * w + x] = ((abs(gx) + abs(gy)) / 4).coerceIn(0, 255)
            }
        }
        return out
    }

    /**
     * Lays light outlines over [base] (ARGB, returned as a new array) wherever [edges]
     * is above [floor]; the stronger the edge the lighter the line, up to [strength].
     */
    fun overlayEdges(base: IntArray, edges: IntArray, floor: Int = 24, ceiling: Int = 96, strength: Float = 0.7f): IntArray {
        require(base.size == edges.size) { "size mismatch" }
        return IntArray(base.size) { i ->
            val e = edges[i]
            if (e <= floor) {
                base[i]
            } else {
                val a = (((e - floor).toFloat() / (ceiling - floor)).coerceIn(0f, 1f)) * strength
                val c = base[i]
                fun mix(shift: Int): Int {
                    val v = (c shr shift) and 0xFF
                    return (v + ((235 - v) * a)).toInt().coerceIn(0, 255)
                }
                (0xFF shl 24) or (mix(16) shl 16) or (mix(8) shl 8) or mix(0)
            }
        }
    }
}
