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
import org.junit.Test

class ReadingsCsvTest {

    @Test
    fun oneRowPerReadingWithBlanksWhereAFigureDoesNotApply() {
        val csv = ReadingsCsv.build(
            listOf(
                ReadingsCsv.Row("spot", "1", value = 21.456),
                ReadingsCsv.Row("area", "Cup, \"lid\"", max = 80.0, mean = 60.123, min = 40.0, emissivity = 0.6),
            ),
        ).trimEnd().lines()
        assertEquals(ReadingsCsv.HEADER.trimEnd(), csv[0])
        assertEquals("spot,1,21.46,,,,", csv[1])
        assertEquals("area,\"Cup, \"\"lid\"\"\",,80.00,60.12,40.00,0.60", csv[2])
    }

    @Test
    fun theGridCsvFollowsTheConversionItIsGiven() {
        val raw = intArrayOf(4000, 4000, 4000, 4000)
        val p = Planck.DEVELOPMENT_UNIT
        val cold = RawCounts.gridCsv(raw, 2, 2, p.copy(emissivity = 0.95), 0, false)
        val other = RawCounts.gridCsv(raw, 2, 2, p.copy(emissivity = 0.5), 0, false)
        assertEquals(2, cold.trimEnd().lines().size)
        assert(cold != other)
    }
}
