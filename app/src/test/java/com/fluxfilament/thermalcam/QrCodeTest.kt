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
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class QrCodeTest {

    private val url = "http://192.168.0.12:49321/?t=0123456789abcdef0123456789abcdef"

    private fun rows(m: QrCode.Matrix) = (0 until m.size).map { y ->
        (0 until m.size).joinToString("") { x -> if (m[x, y]) "#" else "." }
    }

    /**
     * Made by the Python `qrcode` 8.2 package (byte mode, level M, no border) for [url];
     * its mask contest picks mask 2 here, as ours does. For other texts the two can
     * pick different masks (its penalty counts neighbours, the standard counts runs),
     * which is why only this one is pinned. Every one of the eight masks, with texts of
     * every version from 1 to 10, was also compared with it module for module.
     */
    private val expectedUrl = listOf(
            "#######..#....#....#.####.#######",
            "#.....#..##.######....#.#.#.....#",
            "#.###.#.#.#....##...##.#..#.###.#",
            "#.###.#.##..#....##.#...#.#.###.#",
            "#.###.#.#..##...##.#..##..#.###.#",
            "#.....#.###.#..##.#..#....#.....#",
            "#######.#.#.#.#.#.#.#.#.#.#######",
            "........#####..##..###...........",
            "#.#####..#.###.####.#.....#####..",
            "#.#....##.#####..#.#.#.#####.####",
            "#...####.#...###..#..#....#.#.#..",
            "....#..##..#.#.##.##.#..##..#####",
            "#.#.#.##.#.##.##.####...##..##...",
            "#...............#..#..##..##.####",
            ".#..#.####..##.#.##.#.#.#..#..##.",
            ".##.##..#..#.#.##...##...#.##.#..",
            "..#######..###.####.#......###..#",
            ".#..##.#..#.##..##.#.#######.####",
            "#..#####..###.###.#..#..#...#.#..",
            "#..###....#.##..#..#.###.#..###.#",
            ".###..###.###.#..#..#..###..##...",
            "###..#.#...#.##.#.##.###..##.##.#",
            "#...#.#...#.#.#####..#....#.####.",
            "#......#...##.....#.##.###....##.",
            "#..####..#..#.#####.#...######.##",
            "........#.##.#.....#.#..#...#.###",
            "#######..###.####.#.#..##.#.#.#..",
            "#.....#.#.#..##.#....#..#...#.##.",
            "#.###.#.##..#.#..#..#...######...",
            "#.###.#.##.#.##.#.##..#....######",
            "#.###.#.##.###.#..#.#.#.####.....",
            "#.....#..##.##.....#.#.....##.#..",
            "#######.##....##.##.#..##.####.#.",
    )

    @Test
    fun matchesTheReferenceMatrixForTheShareUrl() = assertEquals(expectedUrl, rows(QrCode.encode(url)))

    @Test
    fun sizeFollowsTheVersionTheLengthNeeds() {
        // Level M holds 14 bytes in version 1, 26 in 2, 42 in 3, 62 in 4 ... 213 in 10.
        val capacity = listOf(14, 26, 42, 62, 84, 106, 122, 152, 180, 213)
        for ((i, bytes) in capacity.withIndex()) {
            val v = i + 1
            assertEquals("$bytes bytes", 17 + 4 * v, QrCode.encode("x".repeat(bytes)).size)
            if (v < 10) assertEquals("${bytes + 1} bytes", 17 + 4 * (v + 1), QrCode.encode("x".repeat(bytes + 1)).size)
        }
    }

    @Test
    fun multiByteCharactersAreCountedAsUtf8Bytes() {
        // Seven Hangul syllables are 21 bytes: version 2, though 7 characters would fit version 1.
        assertEquals(25, QrCode.encode("가나다라마바사").size)
    }

    @Test
    fun finderTimingAndDarkModuleAreWhereTheSpecPutsThem() {
        for (text in listOf("a", url, "q".repeat(213))) {
            val m = QrCode.encode(text)
            val n = m.size
            for ((ox, oy) in listOf(0 to 0, n - 7 to 0, 0 to n - 7)) {
                for (dy in 0..6) for (dx in 0..6) {
                    val ring = maxOf(Math.abs(dx - 3), Math.abs(dy - 3))
                    assertEquals("finder at $ox,$oy +$dx,$dy", ring != 2, m[ox + dx, oy + dy])
                }
            }
            // The light separators between a finder and the data.
            for (i in 0..7) {
                assertFalse(m[7, i]); assertFalse(i, 7, m); assertFalse(m[n - 8, i]); assertFalse(n - 8, i, m)
                assertFalse(m[7, n - 1 - i]); assertFalse(i, n - 8, m)
            }
            for (i in 8 until n - 8) {
                assertEquals("row timing $i", i % 2 == 0, m[i, 6])
                assertEquals("column timing $i", i % 2 == 0, m[6, i])
            }
            assertTrue("dark module", m[8, n - 8])
        }
    }

    @Test
    fun alignmentPatternSitsAtItsCentre() {
        val m = QrCode.encode(url) // version 4: one pattern centred on (26, 26)
        for (dy in -2..2) for (dx in -2..2) assertEquals(maxOf(Math.abs(dx), Math.abs(dy)) != 1, m[26 + dx, 26 + dy])
    }

    @Test
    fun theSameInputGivesTheSameMatrix() {
        assertEquals(rows(QrCode.encode(url)), rows(QrCode.encode(url)))
    }

    @Test
    fun aTextBeyondVersionTenIsRefused() {
        assertEquals(57, QrCode.encode("x".repeat(213)).size)
        try {
            QrCode.encode("x".repeat(214))
            fail("214 bytes should not fit")
        } catch (expected: IllegalArgumentException) {
        }
        try {
            QrCode.encode("가".repeat(72)) // 216 bytes although only 72 characters
            fail("216 bytes should not fit")
        } catch (expected: IllegalArgumentException) {
        }
    }

    private fun assertFalse(x: Int, y: Int, m: QrCode.Matrix) = assertFalse("light at $x,$y", m[x, y])
}
