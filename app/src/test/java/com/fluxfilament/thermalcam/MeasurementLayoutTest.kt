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

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MeasurementLayoutTest {

    private val layout = MeasurementLayout(
        spots = listOf(Spot(0.5f, 0.25f), Spot(0.1f, 0.9f, "Bear; hot: A")),
        areas = listOf(
            Area(0.1f, 0.2f, 0.3f, 0.4f),
            Area(0.5f, 0.5f, 0.9f, 0.8f, AreaShape.ELLIPSE, 0.6, "Cup, lid"),
        ),
        line = Spot(0.2f, 0.5f) to Spot(0.8f, 0.6f),
        palette = "LAVA",
    )

    @Test
    fun comesBackAsItWentIntoTheHeader() {
        // Through a real PGM, so the header's own line handling is part of the test.
        val bytes = RawCounts.encode(2, 2, intArrayOf(1, 2, 3, 4), Planck.DEVELOPMENT_UNIT, layout.toMeta())
        val back = MeasurementLayout.fromMeta(RawCounts.decode(bytes).meta)!!
        assertEquals(layout.spots, back.spots)
        assertEquals(layout.areas, back.areas)
        assertEquals(layout.line, back.line)
        assertEquals("LAVA", back.palette)
    }

    @Test
    fun anOlderFileHasNoLayoutAndSaysSo() {
        val bytes = RawCounts.encode(2, 2, intArrayOf(1, 2, 3, 4), Planck.DEVELOPMENT_UNIT)
        assertNull(MeasurementLayout.fromMeta(RawCounts.decode(bytes).meta))
    }

    @Test
    fun noSpotsAndNoAreasIsStillALayout() {
        val empty = MeasurementLayout(emptyList(), emptyList(), null, null)
        val bytes = RawCounts.encode(2, 2, intArrayOf(1, 2, 3, 4), Planck.DEVELOPMENT_UNIT, empty.toMeta())
        val back = MeasurementLayout.fromMeta(RawCounts.decode(bytes).meta)!!
        assertEquals(0, back.spots.size)
        assertEquals(0, back.areas.size)
        assertNull(back.line)
    }

    @Test
    fun damagedEntriesAreDroppedAndValuesKeptOnThePicture() {
        val back = MeasurementLayout.fromMeta(
            mapOf(
                MeasurementLayout.SPOTS to "oops;0.5:9:x;0.5",
                MeasurementLayout.AREAS to "0.5:0.5:0.2:0.9:RECT::;0.1:0.1:0.4:0.4:BLOB:abc:",
                MeasurementLayout.LINE to "0.1:0.2",
            ),
        )!!
        assertEquals(listOf(Spot(0.5f, 1f, "x")), back.spots)
        assertEquals(listOf(Area(0.1f, 0.1f, 0.4f, 0.4f)), back.areas)
        assertNull(back.line)
    }
}
