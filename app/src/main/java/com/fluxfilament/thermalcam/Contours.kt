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

/**
 * Lines of equal temperature (isotherm contours) worked out from the sensor's own counts.
 *
 * This is how the picture can show where things have edges without borrowing them from
 * the visible photo: the shape is the thermal data's own, so every line is a measurement -
 * it runs exactly where the counts cross the level - and nothing is taken from, or
 * added to, any other image. docs/plus/msx-patent-review.md is why the photo's outlines
 * are no longer used for this.
 *
 * Marching squares over the pixel centres: each square of four neighbouring pixels is
 * crossed by the level, or not, and the crossing on each side is found by linear
 * interpolation between its two pixels.
 */
object Contours {

    /**
     * Line segments of [level] (in counts) through [raw], [width] x [height], as x0, y0, x1, y1
     * in pixel units (pixel i spans i..i+1, its centre at i + 0.5), four floats to a segment.
     */
    fun segments(raw: IntArray, width: Int, height: Int, level: Double): FloatArray {
        require(raw.size == width * height) { "bad size" }
        val out = ArrayList<Float>()
        fun v(x: Int, y: Int) = raw[y * width + x].toDouble()
        for (y in 0 until height - 1) {
            for (x in 0 until width - 1) {
                val tl = v(x, y)
                val tr = v(x + 1, y)
                val br = v(x + 1, y + 1)
                val bl = v(x, y + 1)
                val code = (if (tl >= level) 8 else 0) or (if (tr >= level) 4 else 0) or
                    (if (br >= level) 2 else 0) or (if (bl >= level) 1 else 0)
                if (code == 0 || code == 15) continue
                // Crossing on each side, in pixel units (centres at +0.5).
                fun at(a: Double, b: Double) = ((level - a) / (b - a)).toFloat().coerceIn(0f, 1f)
                val top = floatArrayOf(x + 0.5f + at(tl, tr), y + 0.5f)
                val right = floatArrayOf(x + 1.5f, y + 0.5f + at(tr, br))
                val bottom = floatArrayOf(x + 0.5f + at(bl, br), y + 1.5f)
                val left = floatArrayOf(x + 0.5f, y + 0.5f + at(tl, bl))
                fun seg(a: FloatArray, b: FloatArray) { out.add(a[0]); out.add(a[1]); out.add(b[0]); out.add(b[1]) }
                when (code) {
                    1, 14 -> seg(left, bottom)
                    2, 13 -> seg(bottom, right)
                    3, 12 -> seg(left, right)
                    4, 11 -> seg(top, right)
                    6, 9 -> seg(top, bottom)
                    7, 8 -> seg(left, top)
                    5, 10 -> {
                        // Two opposite corners above: which way the saddle joins is read off the middle.
                        val centreHigh = (tl + tr + br + bl) / 4 >= level
                        if ((code == 5) == centreHigh) { seg(left, top); seg(bottom, right) } else { seg(left, bottom); seg(top, right) }
                    }
                }
            }
        }
        return out.toFloatArray()
    }

    /**
     * Temperatures to draw lines at between [minC] and [maxC]: multiples of a round step
     * (0.5, 1, 2, 5, 10, 20, 50 degrees), the smallest that leaves at most [maxLines] of them.
     */
    fun levels(minC: Double, maxC: Double, maxLines: Int = 8): List<Double> {
        if (!(maxC > minC) || minC.isNaN() || maxC.isNaN()) return emptyList()
        val step = listOf(0.5, 1.0, 2.0, 5.0, 10.0, 20.0, 50.0, 100.0).firstOrNull { (maxC - minC) / it <= maxLines } ?: 100.0
        val first = kotlin.math.ceil(minC / step).toLong()
        val last = kotlin.math.floor(maxC / step).toLong()
        return (first..last).map { it * step }.filter { it > minC && it < maxC }.take(maxLines + 2)
    }

    /** Total length of [segments] in pixel units; a quick check that a line is there. */
    fun length(segments: FloatArray): Double {
        var sum = 0.0
        for (i in segments.indices step 4) sum += kotlin.math.hypot((segments[i + 2] - segments[i]).toDouble(), (segments[i + 3] - segments[i + 1]).toDouble())
        return sum
    }

    internal fun same(a: Float, b: Float) = abs(a - b) < 1e-4f
}
