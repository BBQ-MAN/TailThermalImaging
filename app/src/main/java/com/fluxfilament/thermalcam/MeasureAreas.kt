/*
 * Copyright (C) 2026 Damirusnik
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

/** What an [Area]'s outline is: the box itself, or the ellipse inscribed in it. */
enum class AreaShape { RECT, ELLIPSE }

/**
 * A measurement area in fractions of the sensor frame, like a spot's position.
 *
 * [emissivity] is the area's own, for a part made of something other than what the
 * rest of the picture is; null follows the global setting. [name] replaces the
 * "A1" tag on screen and on the card when it is not blank.
 */
data class Area(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
    val shape: AreaShape = AreaShape.RECT,
    val emissivity: Double? = null,
    val name: String = "",
) {
    val width: Float get() = right - left
    val height: Float get() = bottom - top
}

/** The hottest, coldest and mean counts inside an [Area]. */
data class AreaStats(val maxRaw: Int, val minRaw: Int, val meanRaw: Double, val pixels: Int)

/**
 * Up to [MAX] rectangles and ellipses, each reporting Max, Min and the mean of what is inside.
 *
 * A spot answers "how hot is this point"; an area answers "how hot does it get
 * anywhere on this part", which is the question for a heatsink, a radiator or a
 * breaker panel, where the hot spot moves and a fixed point keeps missing it.
 * Like [SpotMeter] the list is swapped whole, because the camera thread reads it
 * while the UI thread drags.
 */
class MeasureAreas {

    @Volatile
    private var areas: List<Area> = emptyList()

    val count: Int get() = areas.size

    fun positions(): List<Area> = areas

    /** Replaces every area at once, as a re-read snapshot brings its own back. */
    fun setAll(list: List<Area>) {
        areas = list.take(MAX)
    }

    fun setCount(n: Int) {
        val wanted = n.coerceIn(0, MAX)
        val list = areas.toMutableList()
        while (list.size < wanted) list += DEFAULTS[list.size]
        while (list.size > wanted) list.removeAt(list.size - 1)
        areas = list
    }

    /** Moves area [index] by ([du], [dv]), keeping its size and keeping it on the frame. */
    fun move(index: Int, du: Float, dv: Float) {
        val a = areas.getOrNull(index) ?: return
        val left = (a.left + du).coerceIn(0f, 1f - a.width)
        val top = (a.top + dv).coerceIn(0f, 1f - a.height)
        replace(index, a.copy(left = left, top = top, right = left + a.width, bottom = top + a.height))
    }

    /**
     * Drags the corner opposite ([Area.left], [Area.top]) to ([u], [v]). The other
     * corner stays put, and the area never gets smaller than [MIN_SIZE].
     */
    fun resize(index: Int, u: Float, v: Float) {
        val a = areas.getOrNull(index) ?: return
        val right = u.coerceIn(a.left + MIN_SIZE, 1f)
        val bottom = v.coerceIn(a.top + MIN_SIZE, 1f)
        replace(index, a.copy(right = right, bottom = bottom))
    }

    /** Sets what is not geometry: the outline, the area's own emissivity (null: global) and its name. */
    fun configure(index: Int, shape: AreaShape, emissivity: Double?, name: String) {
        val a = areas.getOrNull(index) ?: return
        replace(
            index,
            a.copy(
                shape = shape,
                emissivity = emissivity?.coerceIn(Planck.MIN_EMISSIVITY, Planck.MAX_EMISSIVITY),
                name = name.trim().take(MAX_NAME).trimEnd(),
            ),
        )
    }

    private fun replace(index: Int, area: Area) {
        areas = areas.toMutableList().also { it[index] = area }
    }

    companion object {
        const val MAX = 6
        const val MAX_NAME = 12

        /** Small enough to be dragged with a finger, big enough to hold a few pixels. */
        const val MIN_SIZE = 0.08f

        private val DEFAULTS = listOf(
            Area(0.35f, 0.35f, 0.65f, 0.65f),
            Area(0.08f, 0.10f, 0.33f, 0.40f),
            Area(0.67f, 0.60f, 0.92f, 0.90f),
            Area(0.08f, 0.60f, 0.33f, 0.90f, AreaShape.ELLIPSE),
            Area(0.67f, 0.10f, 0.92f, 0.40f, AreaShape.ELLIPSE),
            Area(0.38f, 0.70f, 0.62f, 0.95f, AreaShape.ELLIPSE),
        )

        /**
         * Statistics over the pixels whose centres fall inside [area] - inside the
         * ellipse for [AreaShape.ELLIPSE]. Never empty: an area narrower than a pixel,
         * or an ellipse that holds no pixel centre, still reads the pixel under its middle.
         */
        fun stats(raw: IntArray, width: Int, height: Int, area: Area): AreaStats {
            var x0 = kotlin.math.ceil(area.left * width - 0.5f).toInt().coerceIn(0, width - 1)
            var x1 = kotlin.math.floor(area.right * width - 0.5f).toInt().coerceIn(0, width - 1)
            var y0 = kotlin.math.ceil(area.top * height - 0.5f).toInt().coerceIn(0, height - 1)
            var y1 = kotlin.math.floor(area.bottom * height - 0.5f).toInt().coerceIn(0, height - 1)
            if (x1 < x0) {
                x0 = ((area.left + area.right) / 2f * width).toInt().coerceIn(0, width - 1)
                x1 = x0
            }
            if (y1 < y0) {
                y0 = ((area.top + area.bottom) / 2f * height).toInt().coerceIn(0, height - 1)
                y1 = y0
            }
            var max = Int.MIN_VALUE
            var min = Int.MAX_VALUE
            var sum = 0L
            var n = 0
            val ellipse = area.shape == AreaShape.ELLIPSE
            val cx = (area.left + area.right) / 2f
            val cy = (area.top + area.bottom) / 2f
            val rx = area.width / 2f
            val ry = area.height / 2f
            for (y in y0..y1) {
                for (x in x0..x1) {
                    if (ellipse) {
                        val dx = ((x + 0.5f) / width - cx) / rx
                        val dy = ((y + 0.5f) / height - cy) / ry
                        if (dx * dx + dy * dy > 1f) continue
                    }
                    val v = raw[y * width + x]
                    if (v > max) max = v
                    if (v < min) min = v
                    sum += v
                    n++
                }
            }
            if (n == 0) {
                val v = raw[((cy * height).toInt().coerceIn(0, height - 1)) * width + (cx * width).toInt().coerceIn(0, width - 1)]
                return AreaStats(v, v, v.toDouble(), 1)
            }
            return AreaStats(max, min, sum.toDouble() / n, n)
        }

        fun stats(frame: ThermalFrame, area: Area): AreaStats = stats(frame.raw, frame.width, frame.height, area)
    }
}
