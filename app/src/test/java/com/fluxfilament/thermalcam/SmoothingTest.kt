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

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SmoothingTest {

    private fun grey(v: Int) = (0xFF shl 24) or (v shl 16) or (v shl 8) or v
    private fun red(argb: Int) = (argb shr 16) and 0xFF

    @Test
    fun aFlatPictureStaysFlat() {
        val src = IntArray(6 * 4) { grey(123) }
        assertTrue(Smoothing.bicubic(src, 6, 4, 4).all { it == grey(123) })
    }

    @Test
    fun theSizeGrowsByTheFactorAndFactorOneIsACopy() {
        val src = IntArray(5 * 3) { grey(it * 10) }
        assertEquals(20 * 12, Smoothing.bicubic(src, 5, 3, 4).size)
        assertArrayEquals(src, Smoothing.bicubic(src, 5, 3, 1))
    }

    @Test
    fun aStraightRampStaysStraight() {
        // Catmull-Rom reproduces straight lines; away from the borders every value is the line's.
        val w = 10
        val src = IntArray(w * 2) { grey(20 + 10 * (it % w)) }
        val out = Smoothing.bicubic(src, w, 2, 4)
        for (x in 8 until 32) {
            // output pixel centre x is at source coordinate (x + 0.5) / 4 - 0.5
            val expected = 20 + 10 * ((x + 0.5) / 4 - 0.5)
            assertEquals("x=$x", expected, red(out[x]).toDouble(), 1.0)
        }
    }

    @Test
    fun aSharpStepNeitherOvershootsNorSmearsOverTheWholeGap() {
        val src = IntArray(8 * 2) { grey(if (it % 8 < 4) 0 else 255) }
        val out = Smoothing.bicubic(src, 8, 2, 4)
        assertTrue(out.all { red(it) in 0..255 })
        // Well inside each side the colour is the side's own.
        assertEquals(0, red(out[2]))
        assertEquals(255, red(out[29]))
        // And it is monotone across the step: no ringing past the plateau.
        val row = (0 until 32).map { red(out[it]) }
        assertEquals(row.sorted(), row)
    }

    @Test
    fun theSourceIsNotTouched() {
        val src = IntArray(4 * 4) { grey(it * 15) }
        val copy = src.copyOf()
        Smoothing.bicubic(src, 4, 4, 4)
        assertArrayEquals(copy, src)
    }

    @Test
    fun sobelFindsAStepAndLeavesFlatAreasAlone() {
        val w = 8
        val gray = IntArray(w * 6) { if (it % w < 4) 20 else 220 }
        val edges = Smoothing.sobel(gray, w, 6)
        assertEquals(0, edges[2 * w + 1])
        assertTrue(edges[2 * w + 3] > 90)
        assertTrue(edges[2 * w + 4] > 90)
        assertEquals(0, edges[2 * w + 6])
        assertEquals(0, edges[0]) // the border
    }

    @Test
    fun edgesLightenTheirPixelsAndNothingElse() {
        val base = IntArray(4) { 0xFF102030.toInt() }
        val edges = intArrayOf(0, 20, 60, 255)
        val out = Smoothing.overlayEdges(base, edges)
        assertEquals(base[0], out[0])
        assertEquals(base[1], out[1]) // at or under the floor
        assertTrue(red(out[2]) > red(base[2]))
        assertTrue(red(out[3]) > red(out[2]))
        assertTrue(red(out[3]) < 236) // lines are light, not white
    }

    @Test
    fun noFunctionHereTakesTheSensorsCounts() {
        // The point of the file: pictures in, pictures out. A frame's counts are a different type.
        val frame = ThermalFrame(2, 2, intArrayOf(1000, 2000, 3000, 4000), 1000, 4000, FrameStatus("{}"), null)
        val before = frame.raw.copyOf()
        Smoothing.bicubic(IntArray(4) { grey(it * 60) }, 2, 2, 4)
        assertArrayEquals(before, frame.raw)
        assertEquals(2500, (0 until 4).map { frame.raw[it] }.average().toInt())
    }
}
