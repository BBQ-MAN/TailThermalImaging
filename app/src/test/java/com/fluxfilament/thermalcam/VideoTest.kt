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
import org.junit.Assert.fail
import org.junit.Test

class VideoTest {

    @Test
    fun sizesAreMultiplesOfSixteenAndNeverAboveTheLimit() {
        for ((w, h) in listOf(1080 to 1140, 1812 to 2176, 720 to 700, 90 to 40, 5000 to 100)) {
            val (vw, vh) = VideoSize.of(w, h)
            assertEquals(0, vw % 16)
            assertEquals(0, vh % 16)
            assertTrue("$vw x $vh", maxOf(vw, vh) <= VideoSize.MAX_SIDE)
            assertTrue(vw >= 16 && vh >= 16)
        }
    }

    @Test
    fun aSmallPictureIsNotScaledUp() {
        assertEquals(640 to 480, VideoSize.of(640, 480))
    }

    @Test
    fun theSameShapeStaysTheSameShapeWithinRounding() {
        val (vw, vh) = VideoSize.of(1080, 1140)
        assertTrue(Math.abs(vw / vh.toDouble() - 1080 / 1140.0) < 0.03)
    }

    @Test
    fun aRunOfFramesInOneFileComesBackFrameByFrame() {
        val planck = Planck.DEVELOPMENT_UNIT
        val a = RawCounts.encode(2, 2, intArrayOf(1, 2, 3, 4), planck, mapOf("t_s" to "0.000"))
        val b = RawCounts.encode(2, 2, intArrayOf(5, 6, 7, 8), planck, mapOf("t_s" to "0.111"))
        val frames = RawCounts.decodeAll(a + b)
        assertEquals(2, frames.size)
        assertEquals(listOf(1, 2, 3, 4), frames[0].raw.toList())
        assertEquals(listOf(5, 6, 7, 8), frames[1].raw.toList())
        assertEquals("0.111", frames[1].meta["t_s"])
        // Opening such a file as one snapshot shows its first frame.
        assertEquals(listOf(1, 2, 3, 4), RawCounts.decode(a + b).raw.toList())
    }

    @Test
    fun aCutOffLastFrameIsLeftOutAndGarbageIsRefused() {
        val planck = Planck.DEVELOPMENT_UNIT
        val a = RawCounts.encode(2, 2, intArrayOf(1, 2, 3, 4), planck)
        val b = RawCounts.encode(2, 2, intArrayOf(5, 6, 7, 8), planck)
        assertEquals(1, RawCounts.decodeAll(a + b.copyOf(b.size - 3)).size)
        try {
            RawCounts.decodeAll("nonsense".toByteArray())
            fail("accepted")
        } catch (e: IllegalArgumentException) {
            // expected
        }
    }
}
