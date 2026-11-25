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

/**
 * Raw pixels from a JPEG the official FLIR ONE app saved, put through this app's conversion.
 * The official app's centre spot read 15.4 C on it (emissivity 0.95); see docs/plus/calibration-check.md.
 */
class OfficialAppCenterTest {

    private class Fixture(val planck: Planck, val size: Int, val counts: IntArray)

    private fun load(): Fixture {
        val lines = javaClass.getResourceAsStream("/official_gen3_center_32x32.txt")!!.bufferedReader().readLines()
        val kv = lines.filter { it.contains('=') && !it.startsWith("#") }.associate { it.substringBefore('=') to it.substringAfter('=').toDouble() }
        val counts = lines.filter { !it.startsWith("#") && !it.contains('=') && it.isNotBlank() }
            .flatMap { row -> row.trim().split(' ').map { it.toInt() } }.toIntArray()
        val planck = Planck(
            r1 = kv.getValue("r1"), b = kv.getValue("b"), f = kv.getValue("f"), o = kv.getValue("o"), r2 = kv.getValue("r2"),
            emissivity = kv.getValue("emissivity"), reflectedTemperature = kv.getValue("reflected_k"),
            irWindowTransmission = kv.getValue("window_transmission"), irWindowTemperature = kv.getValue("window_k"),
            atmosphericTemperature = kv.getValue("air_k"),
        )
        return Fixture(planck, kv.getValue("size").toInt(), counts)
    }

    private fun mean(f: Fixture, from: Int, to: Int): Double {
        var sum = 0.0
        var n = 0
        for (y in from..to) for (x in from..to) { sum += f.counts[y * f.size + x]; n++ }
        return sum / n
    }

    @Test
    fun theCentreReadsWhatTheOfficialAppShowed() {
        val f = load()
        assertEquals(32 * 32, f.counts.size)
        // The middle four pixels (the camera's own centre reading) and the 3x3 around them.
        assertEquals(15.4, f.planck.countsToCelsius(mean(f, 15, 16)), 0.1)
        assertEquals(15.4, f.planck.countsToCelsius(mean(f, 14, 16)), 0.1)
    }

    @Test
    fun theForksDefaultConstantsAreThisUnitsAndGiveTheSameReading() {
        val f = load()
        val usb = Planck.THIS_UNIT.copy(emissivity = 0.95)
        // The USB stream carries a quarter of the counts in the JPEG.
        assertEquals(15.4, usb.rawToCelsius((mean(f, 15, 16) / 4).toInt()), 0.2)
        assertTrue(CameraConstants.BUILT_IN.sameAs(CameraConstants.of(Planck.THIS_UNIT)))
        assertEquals(17652.65, Planck.THIS_UNIT.r1, 0.01)
        assertEquals(-2658.0, Planck.THIS_UNIT.o, 0.0)
    }
}
