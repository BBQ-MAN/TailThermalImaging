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

import java.net.URLDecoder
import java.net.URLEncoder

/**
 * Where the spots, areas and line stood when a snapshot was taken, and the palette,
 * as `key=value` header lines of its PGM.
 *
 * The counts alone let a snapshot be re-read; with this it comes back as it was
 * left, and the re-analysis starts from the user's own measurements instead of
 * from the defaults. Older files simply do not have the keys, and [fromMeta] says
 * so with null - nothing is guessed. Positions are in the sensor's frame, like
 * everywhere else, so they hold whatever the picture was turned to. Names are
 * URL-encoded because they are free text going into a line-based header.
 */
class MeasurementLayout(
    val spots: List<Spot>,
    val areas: List<Area>,
    val line: Pair<Spot, Spot>?,
    val palette: String?,
) {

    fun toMeta(): Map<String, String> = linkedMapOf<String, String>().also { m ->
        m[SPOTS] = spots.joinToString(";") { "${it.u}:${it.v}:${enc(it.name)}" }
        m[AREAS] = areas.joinToString(";") {
            "${it.left}:${it.top}:${it.right}:${it.bottom}:${it.shape.name}:${it.emissivity ?: ""}:${enc(it.name)}"
        }
        line?.let { (a, b) -> m[LINE] = "${a.u}:${a.v}:${b.u}:${b.v}" }
        palette?.let { m[PALETTE] = it }
    }

    companion object {
        const val SPOTS = "layout_spots"
        const val AREAS = "layout_areas"
        const val LINE = "layout_line"
        const val PALETTE = "palette"

        /** The layout a file carries, or null for a file saved before this existed. */
        fun fromMeta(meta: Map<String, String>): MeasurementLayout? {
            val spots = meta[SPOTS] ?: return null
            return MeasurementLayout(
                spots = entries(spots).mapNotNull { f ->
                    val u = f.getOrNull(0)?.toFloatOrNull() ?: return@mapNotNull null
                    val v = f.getOrNull(1)?.toFloatOrNull() ?: return@mapNotNull null
                    Spot(u.coerceIn(0f, 1f), v.coerceIn(0f, 1f), dec(f.getOrNull(2)))
                }.take(MAX_SPOTS),
                areas = entries(meta[AREAS].orEmpty()).mapNotNull { f ->
                    val n = (0..3).map { f.getOrNull(it)?.toFloatOrNull()?.coerceIn(0f, 1f) ?: return@mapNotNull null }
                    if (n[2] <= n[0] || n[3] <= n[1]) return@mapNotNull null
                    Area(
                        n[0], n[1], n[2], n[3],
                        AreaShape.entries.firstOrNull { it.name == f.getOrNull(4) } ?: AreaShape.RECT,
                        f.getOrNull(5)?.toDoubleOrNull(),
                        dec(f.getOrNull(6)),
                    )
                }.take(MeasureAreas.MAX),
                line = meta[LINE]?.split(':')?.mapNotNull { it.toFloatOrNull() }
                    ?.takeIf { it.size == 4 }
                    ?.let { Spot(it[0].coerceIn(0f, 1f), it[1].coerceIn(0f, 1f)) to Spot(it[2].coerceIn(0f, 1f), it[3].coerceIn(0f, 1f)) },
                palette = meta[PALETTE],
            )
        }

        private const val MAX_SPOTS = 9

        private fun entries(s: String) = s.split(';').filter { it.isNotEmpty() }.map { it.split(':') }
        private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")
        private fun dec(s: String?) = if (s.isNullOrEmpty()) "" else runCatching { URLDecoder.decode(s, "UTF-8") }.getOrDefault("")
            .take(MeasureAreas.MAX_NAME)
    }
}
