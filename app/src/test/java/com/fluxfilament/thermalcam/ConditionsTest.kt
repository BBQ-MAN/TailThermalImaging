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

import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ConditionsTest {

    private val unit = Planck.THIS_UNIT

    /** (distance m, humidity, transmission, 13000 counts in C, 16000 counts in C) from tools/plus/raw2temp_ref.py. */
    private val reference = listOf(
        doubleArrayOf(1.0, 0.3, 0.996505, 16.2078, 36.9983),
        doubleArrayOf(1.0, 0.8, 0.994764, 16.1971, 37.0557),
        doubleArrayOf(5.0, 0.3, 0.992183, 16.1812, 37.1414),
        doubleArrayOf(5.0, 0.8, 0.988205, 16.1564, 37.2747),
        doubleArrayOf(20.0, 0.3, 0.984361, 16.1321, 37.4049),
        doubleArrayOf(20.0, 0.8, 0.976091, 16.0790, 37.6898),
    )

    @Test
    fun transmissionAndTemperatureMatchTheIndependentRaw2temp() {
        for (r in reference) {
            val p = unit.withConditions(r[0], r[1], 20.0, 25.0)
            assertEquals("tau d=${r[0]} rh=${r[1]}", r[2], p.atmosphericTransmission, 1e-5)
            assertEquals("13000 d=${r[0]} rh=${r[1]}", r[3], p.countsToCelsius(13000.0), 0.005)
            assertEquals("16000 d=${r[0]} rh=${r[1]}", r[4], p.countsToCelsius(16000.0), 0.005)
        }
    }

    @Test
    fun theDefaultsGiveTheTransmissionTheAppAlwaysUsed() {
        val p = Conditions().applyTo(unit)
        assertEquals(0.9957, p.atmosphericTransmission, 1e-4)
        // ...so nothing moves until a value is changed.
        assertEquals(unit.countsToCelsius(13000.0), p.countsToCelsius(13000.0), 0.002)
        assertTrue(Conditions().isDefault)
    }

    @Test
    fun fartherAndHumidierTakesMoreOfTheSignal() {
        val near = unit.withConditions(1.0, 0.5, 20.0, 25.0).atmosphericTransmission
        assertTrue(unit.withConditions(10.0, 0.5, 20.0, 25.0).atmosphericTransmission < near)
        assertTrue(unit.withConditions(1.0, 0.9, 20.0, 25.0).atmosphericTransmission < near)
    }

    @Test
    fun enteredValuesAreCheckedAgainstTheirRanges() {
        assertEquals(Conditions(5.0, 80.0, 18.5, 30.0), Conditions.parse("5", "80", "18,5", "30"))
        assertNull(Conditions.parse("0", "50", "20", "25"))      // too close
        assertNull(Conditions.parse("1", "101", "20", "25"))     // more than 100 %
        assertNull(Conditions.parse("1", "50", "abc", "25"))
        assertNull(Conditions.parse("1", "50", "20", ""))
        assertNull(Conditions.parse("1", "50", "NaN", "25"))
        assertEquals(Conditions.DISTANCE.second, Conditions(1e9).clamped().distanceM, 0.0)
    }

    @Test
    fun theConditionsComeBackFromAPlanck() {
        val c = Conditions(7.5, 65.0, 12.0, 28.0)
        val back = Conditions.of(c.applyTo(unit))
        assertEquals(c.distanceM, back.distanceM, 1e-9)
        assertEquals(c.humidityPercent, back.humidityPercent, 1e-9)
        assertEquals(c.airC, back.airC, 1e-9)
        assertEquals(c.windowC, back.windowC, 1e-9)
    }

    @Test
    fun aSavedSnapshotKeepsItsConditionsAndAnOlderOneIsRead1mAt50() {
        val p = Conditions(12.0, 70.0, 15.0, 25.0).applyTo(unit)
        val d = RawCounts.decode(RawCounts.encode(2, 2, intArrayOf(1, 2, 3, 4), p))
        val back = RawCounts.planckOf(d.meta)!!
        assertEquals(12.0, back.objectDistance, 1e-9)
        assertEquals(0.7, back.relativeHumidity, 1e-9)
        assertEquals(p.atmosphericTransmission, back.atmosphericTransmission, 1e-12)
        val old = d.meta - "object_distance_m" - "relative_humidity"
        val older = RawCounts.planckOf(old)!!
        assertEquals(1.0, older.objectDistance, 0.0)
        assertEquals(0.5, older.relativeHumidity, 0.0)
        assertEquals(p.atmosphericTransmission, older.atmosphericTransmission, 1e-12) // still what it was read with
    }

    @Test
    fun theRadiometricJpegCarriesDistanceHumidityAndTheCoefficients() {
        val p = Conditions(7.0, 40.0, 18.0, 25.0).applyTo(unit)
        val jpeg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xDA.toByte(), 0, 4, 0, 0, 0xFF.toByte(), 0xD9.toByte())
        val file = FffWriter.embed(jpeg, FffWriter.build(IntArray(80 * 60) { 3000 }, 80, 60, p, model = "Some camera"))
        // The same bytes exiftool reads, at its offsets:
        val at = String(file, Charsets.ISO_8859_1).indexOf("FFF\u0000")
        val blob = file.copyOfRange(at, file.size)
        val be = ByteBuffer.wrap(blob).order(ByteOrder.BIG_ENDIAN)
        val info = (0 until be.getInt(0x1C)).map { be.getInt(0x18) + it * 32 }.first { (be.getShort(it).toInt() and 0xFFFF) == 0x20 }
        val rec = ByteBuffer.wrap(blob, be.getInt(info + 12), be.getInt(info + 16)).slice().order(ByteOrder.LITTLE_ENDIAN)
        assertEquals(7f, rec.getFloat(0x24), 0f)
        assertEquals(0.4f, rec.getFloat(0x3C), 1e-6f)
        assertEquals(0.006569f, rec.getFloat(0x70), 0f)
        assertEquals(1.9f, rec.getFloat(0x80), 0f)
        // And the reader takes the coefficients back, with the camera's constants.
        val read = FffReader.read(file).air // floats in the file: equal to the precision of a float
        assertEquals(AirCoefficients.FLIR.alpha1, read.alpha1, 1e-8)
        assertEquals(AirCoefficients.FLIR.beta2, read.beta2, 1e-8)
        assertEquals(AirCoefficients.FLIR.x, read.x, 1e-6)
    }

    @Test
    fun cameraConstantsKeepTheirCoefficientsThroughPreferencesAndOldValuesStillLoad() {
        val air = AirCoefficients(0.007, 0.013, -0.0021, -0.0069, 1.8)
        val c = CameraConstants.of(unit).copy(air = air, model = "X")
        assertEquals(air, CameraConstants.deserialize(c.serialize())!!.air)
        val old = c.serialize().split(';').take(9).joinToString(";")
        assertEquals(AirCoefficients.FLIR, CameraConstants.deserialize(old)!!.air)
    }
}
