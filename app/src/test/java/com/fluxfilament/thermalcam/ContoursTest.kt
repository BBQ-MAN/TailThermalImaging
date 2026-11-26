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
import org.junit.Assert.assertTrue
import org.junit.Test

class ContoursTest {

    @Test
    fun aRampGivesOneStraightLineAtTheRightPlace() {
        val w = 12
        val h = 6
        val raw = IntArray(w * h) { (it % w) * 10 }          // 0, 10, 20 ... across
        val s = Contours.segments(raw, w, h, 55.0)
        assertEquals(h - 1, s.size / 4)                       // one segment for each row of squares
        for (i in s.indices step 4) {
            assertTrue(Contours.same(6.0f, s[i]) && Contours.same(6.0f, s[i + 2]))  // between pixels 5 and 6: 5.5 + 0.5
            assertEquals(1.0, kotlin.math.abs(s[i + 3] - s[i + 1]).toDouble(), 1e-4)
        }
        assertEquals((h - 1).toDouble(), Contours.length(s), 1e-3)
    }

    @Test
    fun aLevelOutsideTheDataGivesNothing() {
        val raw = IntArray(5 * 5) { 100 }
        assertEquals(0, Contours.segments(raw, 5, 5, 50.0).size)
        assertEquals(0, Contours.segments(raw, 5, 5, 150.0).size)
    }

    @Test
    fun aHotPixelIsRingedByAClosedLoop() {
        val raw = IntArray(7 * 7) { 0 }
        raw[3 * 7 + 3] = 100
        val s = Contours.segments(raw, 7, 7, 50.0)
        assertEquals(4, s.size / 4)
        // Every end meets another end: the loop is closed.
        val ends = (0 until 8).map { k -> s[(k / 2) * 4 + (k % 2) * 2] to s[(k / 2) * 4 + (k % 2) * 2 + 1] }
        for (e in ends) assertEquals(2, ends.count { Contours.same(it.first, e.first) && Contours.same(it.second, e.second) })
    }

    @Test
    fun aSaddleKeepsTwoLines() {
        // High corners on one diagonal, low on the other, low in the middle: two separate corners.
        val raw = intArrayOf(100, 0, 0, 100)
        assertEquals(2, Contours.segments(raw, 2, 2, 50.0).size / 4)
    }

    @Test
    fun linesAreAtRoundTemperaturesAndNotTooMany() {
        assertEquals(listOf(10.0, 20.0, 30.0, 40.0, 50.0, 60.0, 70.0), Contours.levels(7.3, 79.2))
        assertEquals(listOf(15.0, 15.5, 16.0, 16.5, 17.0, 17.5, 18.0), Contours.levels(14.6, 18.4)) // a narrow span gets half degrees
        assertTrue(Contours.levels(-40.0, 400.0).size <= 10)
        assertTrue(Contours.levels(20.0, 20.0).isEmpty())
        assertTrue(Contours.levels(Double.NaN, 20.0).isEmpty())
    }

    @Test
    fun theLinesFollowTheCountsNotAnyPicture() {
        // Same shape of data, hotter: the same line, because the level is crossed in the same place.
        val a = IntArray(10 * 4) { (it % 10) * 10 }
        val b = IntArray(10 * 4) { (it % 10) * 10 + 1000 }
        assertTrue(Contours.segments(a, 10, 4, 45.0).contentEquals(Contours.segments(b, 10, 4, 1045.0)))
    }
}
