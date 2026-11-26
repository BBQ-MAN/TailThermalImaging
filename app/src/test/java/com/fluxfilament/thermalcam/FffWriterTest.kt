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
import java.util.zip.Inflater
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FffWriterTest {

    /** The least that is a JPEG as far as segments go: SOI, JFIF, a scan header, EOI. */
    private val jpeg = byteArrayOf(
        0xFF.toByte(), 0xD8.toByte(),
        0xFF.toByte(), 0xE0.toByte(), 0, 16, 'J'.code.toByte(), 'F'.code.toByte(), 'I'.code.toByte(), 'F'.code.toByte(), 0,
        1, 1, 0, 0, 1, 0, 1, 0, 0,
        0xFF.toByte(), 0xDA.toByte(), 0, 4, 0, 0,
        1, 2, 3,
        0xFF.toByte(), 0xD9.toByte(),
    )

    private val planck = Planck.DEVELOPMENT_UNIT.copy(emissivity = 0.9, reflectedTemperature = 290.15)

    private fun counts(w: Int, h: Int) = IntArray(w * h) { 3000 + (it * 7) % 1200 }

    /** The FFF blob back out of the APP1 chunks, the way an outside reader assembles it. */
    private fun collect(file: ByteArray): Pair<ByteArray, List<Triple<Int, Int, Int>>> {
        val chunks = sortedMapOf<Int, ByteArray>()
        val tags = ArrayList<Triple<Int, Int, Int>>()
        var i = 2
        while (i < file.size - 4 && file[i] == 0xFF.toByte()) {
            val marker = file[i + 1].toInt() and 0xFF
            if (marker == 0xDA) break
            val len = ((file[i + 2].toInt() and 0xFF) shl 8) or (file[i + 3].toInt() and 0xFF)
            if (marker == 0xE1 && String(file, i + 4, 4) == "FLIR") {
                tags += Triple(file[i + 9].toInt(), file[i + 10].toInt(), file[i + 11].toInt())
                chunks[file[i + 10].toInt()] = file.copyOfRange(i + 12, i + 2 + len)
                assertTrue("segment too long", len <= 65535)
            }
            i += 2 + len
        }
        return chunks.values.fold(ByteArray(0)) { a, c -> a + c } to tags
    }

    private fun recordOf(fff: ByteArray, type: Int): ByteArray {
        val be = ByteBuffer.wrap(fff).order(ByteOrder.BIG_ENDIAN)
        assertEquals("FFF\u0000", String(fff, 0, 4, Charsets.ISO_8859_1))
        val index = be.getInt(0x18)
        for (n in 0 until be.getInt(0x1C)) {
            val at = index + n * 32
            if ((be.getShort(at).toInt() and 0xFFFF) == type) return fff.copyOfRange(be.getInt(at + 12), be.getInt(at + 12) + be.getInt(at + 16))
        }
        throw AssertionError("no record $type")
    }

    /** The PNG's samples as an ordinary reader gets them (no swap), by hand: filter 0 only. */
    private fun pngSamples(png: ByteArray): IntArray {
        val b = ByteBuffer.wrap(png).order(ByteOrder.BIG_ENDIAN)
        assertArrayEquals(byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A), png.copyOf(8))
        val w = b.getInt(16)
        val h = b.getInt(20)
        assertEquals(16, png[24].toInt())
        assertEquals(0, png[25].toInt())
        val idatLen = b.getInt(33)
        assertEquals("IDAT", String(png, 37, 4))
        val inflater = Inflater().apply { setInput(png, 41, idatLen) }
        val rows = ByteArray(h * (1 + 2 * w))
        assertEquals(rows.size, inflater.inflate(rows))
        return IntArray(w * h) { n ->
            val y = n / w
            val x = n % w
            val at = y * (1 + 2 * w) + 1 + 2 * x
            assertEquals(0, rows[y * (1 + 2 * w)].toInt())
            ((rows[at].toInt() and 0xFF) shl 8) or (rows[at + 1].toInt() and 0xFF)
        }
    }

    @Test
    fun theReaderGetsTheConstantsBack() {
        // Under another model name: this app's own files are refused, see the next test.
        val file = FffWriter.embed(jpeg, FffWriter.build(counts(80, 60), 80, 60, planck, model = "Some camera"))
        val c = FffReader.read(file)
        assertTrue(c.sameAs(CameraConstants.of(planck)))
        assertEquals("Some camera", c.model)
    }

    @Test
    fun theAppRefusesItsOwnFileAsASourceOfACamerasConstants() {
        val file = FffWriter.embed(jpeg, FffWriter.build(counts(80, 60), 80, 60, planck))
        try {
            FffReader.read(file)
            org.junit.Assert.fail("accepted")
        } catch (e: FffReader.NotFlir) {
            assertTrue(e.message!!.contains("Kelvinscope+"))
        }
    }

    @Test
    fun theTimeTheShotWasTakenIsInCameraInfo() {
        val at = 1_795_000_000_123L
        val fff = collect(FffWriter.embed(jpeg, FffWriter.build(counts(80, 60), 80, 60, planck, takenAtMillis = at))).first
        val info = ByteBuffer.wrap(recordOf(fff, 0x20)).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals((at / 1000).toInt(), info.getInt(0x384))
        assertEquals(123, info.getInt(0x388))
    }

    @Test
    fun aDamagedSegmentLengthIsRefusedNotWrittenPast() {
        val broken = jpeg.copyOf().also { it[4] = 0x7F; it[5] = 0x00 }
        try {
            FffWriter.embed(broken, FffWriter.build(counts(80, 60), 80, 60, planck))
            org.junit.Assert.fail("accepted")
        } catch (e: IllegalArgumentException) {
            // expected
        }
    }

    @Test
    fun theRawImageIsAPngOfCountsTimesFourWithItsBytesSwapped() {
        val raw = counts(80, 60)
        val fff = collect(FffWriter.embed(jpeg, FffWriter.build(raw, 80, 60, planck))).first
        val rec = recordOf(fff, 0x01)
        val le = ByteBuffer.wrap(rec).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals(2, le.getShort(0).toInt())
        assertEquals(80, le.getShort(2).toInt())
        assertEquals(60, le.getShort(4).toInt())
        val seen = pngSamples(rec.copyOfRange(32, rec.size))
        for (n in raw.indices) {
            val want = raw[n] * 4
            val swapped = ((want and 0xFF) shl 8) or (want shr 8)
            assertEquals(swapped, seen[n])
        }
    }

    @Test
    fun cameraInfoCarriesTheConversionAtExiftoolsOffsets() {
        val fff = collect(FffWriter.embed(jpeg, FffWriter.build(counts(80, 60), 80, 60, planck))).first
        val info = ByteBuffer.wrap(recordOf(fff, 0x20)).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals(0.9f, info.getFloat(0x20), 0f)
        assertEquals(290.15f, info.getFloat(0x28), 0f)
        assertEquals(planck.r1.toFloat(), info.getFloat(0x58), 0f)
        assertEquals(planck.b.toFloat(), info.getFloat(0x5C), 0f)
        assertEquals(planck.o.toInt(), info.getInt(0x308))
        assertEquals(planck.r2.toFloat(), info.getFloat(0x30C), 0f)
        assertEquals(2476, info.capacity())
    }

    @Test
    fun noSerialNumberOrLensOrFilterFieldIsFilled() {
        val fff = collect(FffWriter.embed(jpeg, FffWriter.build(counts(80, 60), 80, 60, planck))).first
        val info = recordOf(fff, 0x20)
        // part numbers, serial numbers, lens and filter fields, as exiftool lays them out
        for ((from, to) in listOf(0xF4 to 0x114, 0x170 to 0x1B4, 0x1EC to 0x23C)) {
            for (at in from until to) assertEquals("byte 0x${at.toString(16)}", 0, info[at].toInt())
        }
    }

    @Test
    fun aBigBlobIsCutIntoNumberedChunksAndStillReadsBack() {
        val rnd = java.util.Random(1)
        val raw = IntArray(640 * 480) { rnd.nextInt(9000) } // noise: does not compress, so the blob is big
        val blob = FffWriter.build(raw, 640, 480, planck)
        val file = FffWriter.embed(jpeg, blob)
        val (back, tags) = collect(file)
        assertTrue(tags.size > 1)
        assertEquals(tags.indices.toList(), tags.map { it.second })
        assertTrue(tags.all { it.first == 1 && it.third == tags.size - 1 })
        assertArrayEquals(blob, back)
        assertTrue(FffReader.read(FffWriter.embed(jpeg, FffWriter.build(raw, 640, 480, planck, model = "Some camera"))).sameAs(CameraConstants.of(planck)))
    }

    @Test
    fun theJpegAroundTheMetadataIsUntouched() {
        val file = FffWriter.embed(jpeg, FffWriter.build(counts(80, 60), 80, 60, planck))
        assertArrayEquals(jpeg.copyOf(20), file.copyOf(20)) // SOI and JFIF stay first
        assertArrayEquals(jpeg.copyOfRange(20, jpeg.size), file.copyOfRange(file.size - (jpeg.size - 20), file.size))
    }

    @Test
    fun theRecordIndexIsWhereTheOfficialFilesPutIt() {
        val blob = FffWriter.build(counts(80, 60), 80, 60, planck)
        val be = ByteBuffer.wrap(blob).order(ByteOrder.BIG_ENDIAN)
        assertEquals(100, be.getInt(0x14))
        assertEquals(64, be.getInt(0x18))
        assertEquals(14, be.getInt(0x1C))
        assertEquals(blob.size, be.getInt(0x34))
        assertEquals(512, be.getInt(64 + 12)) // first record starts at 512
    }

    @Test
    fun theCamerasPhotoRidesAlongAsAnEmbeddedImageWhenThereIsOne() {
        // A JPEG header with a start-of-frame segment saying 640 x 480.
        val photo = byteArrayOf(
            0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xC0.toByte(), 0, 17, 8, 0x01, 0xE0.toByte(), 0x02, 0x80.toByte(),
            3, 1, 0x22, 0, 2, 0x11, 1, 3, 0x11, 1, 0xFF.toByte(), 0xD9.toByte(),
        )
        assertEquals(640 to 480, FffWriter.jpegSize(photo))
        val file = FffWriter.embed(jpeg, FffWriter.build(counts(80, 60), 80, 60, planck, visible = photo))
        val fff = collect(file).first
        val rec = recordOf(fff, 0x0E)
        val le = ByteBuffer.wrap(rec).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals(3, le.getShort(0).toInt())
        assertEquals(640, le.getShort(2).toInt())
        assertEquals(480, le.getShort(4).toInt())
        assertArrayEquals(photo, rec.copyOfRange(32, rec.size))
        assertEquals(512, ByteBuffer.wrap(fff).order(ByteOrder.BIG_ENDIAN).getInt(64 + 12))
        // The other two records are still where the index says, and the constants still read.
        assertTrue(FffReader.read(FffWriter.embed(jpeg, FffWriter.build(counts(80, 60), 80, 60, planck, model = "Some camera", visible = photo))).sameAs(CameraConstants.of(planck)))
        assertEquals(null, FffWriter.jpegSize(byteArrayOf(1, 2, 3)))
    }
}
