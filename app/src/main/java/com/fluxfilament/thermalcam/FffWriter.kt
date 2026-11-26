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

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.CRC32
import java.util.zip.Deflater

/**
 * Writes the sensor's counts and this camera's conversion into a JPEG the way the
 * official FLIR ONE app does, so that tools which read those files - exiftool
 * (`-RawThermalImage`, `-Planck*`), Thermimage, flirimageextractor - can work the
 * temperatures out of what Kelvinscope+ saved. The reverse of [FffReader].
 *
 * The layout is taken from a JPEG the official app wrote (record index, record
 * headers, byte orders, chunking) and written from scratch: nothing is copied from
 * such a file, and no serial number or other identity is put in.
 *
 * - The FFF blob rides in APP1 segments tagged "FLIR\0", cut into numbered chunks.
 * - Its header is 64 bytes, big-endian; the record index follows, 32 bytes a record,
 *   also big-endian, and the records start at byte 512.
 * - Numbers inside a record are little-endian, whatever the index is.
 * - The raw thermal image is a 16-bit grey PNG **with its bytes swapped**: an ordinary
 *   PNG reader sees the wrong number, as it does with the official app's files, and
 *   the tools above undo it. Counts go in at the coefficients' own scale, the USB
 *   value times four (see [Planck]).
 *
 * RawData (0x01) and CameraInfo (0x20) are always written, and EmbeddedImage (0x0E, the
 * camera's own visible photo) when there is one. The palette, GPS, alignment (PiP) and the
 * other records of the official files are left out - what they hold is not known well
 * enough to write, and none is needed to read a temperature - so FLIR's own software may
 * still not take the file. This is "readable by the open tools", not "a FLIR file";
 * docs/plus/rjpeg-compat.md has the record-by-record comparison.
 */
object FffWriter {

    /** Counts as the coefficients know them: the USB stream carries a quarter of these. */
    private const val USB_SCALE = 4

    private const val HEADER_BYTES = 64
    private const val INDEX_SLOTS = 14
    private const val FIRST_RECORD = 512
    private const val RAW_DATA = 0x01
    private const val EMBEDDED_IMAGE = 0x0E
    private const val CAMERA_INFO = 0x20
    private const val CAMERA_INFO_BYTES = 2476
    private const val RAW_HEADER_BYTES = 32

    /** CameraModel of files written here; [FffReader] refuses these as a source of a camera's constants. */
    const val MODEL = "Kelvinscope+ (FLIR ONE)"

    /** Payload bytes in one APP1 segment: the length field counts itself and the 8 tag bytes. */
    private const val CHUNK_PAYLOAD = 65524 // the official files cut at a length field of 65534

    /**
     * The FFF blob for [raw] counts (USB scale, [width] x [height]) read with [planck].
     * [model] and [software] are the two text fields of CameraInfo; neither is a serial.
     */
    fun build(
        raw: IntArray,
        width: Int,
        height: Int,
        planck: Planck,
        model: String = MODEL,
        software: String = "Kelvinscope+",
        takenAtMillis: Long = System.currentTimeMillis(),
        /** The camera's visible-light JPEG for the same moment, if the frame had one. */
        visible: ByteArray? = null,
    ): ByteArray {
        require(raw.size == width * height) { "${raw.size} counts for $width x $height" }
        val rawRecord = rawData(raw, width, height)
        val infoRecord = cameraInfo(raw, width, height, planck, model, software, takenAtMillis)
        val photoRecord = visible?.let(::embeddedImage)
        // The official files' order: the photo first, then CameraInfo, then the raw image.
        val photoAt = FIRST_RECORD
        val infoAt = photoAt + (photoRecord?.size ?: 0)
        val rawAt = infoAt + infoRecord.size
        val total = rawAt + rawRecord.size

        val out = ByteBuffer.allocate(total).order(ByteOrder.BIG_ENDIAN)
        out.put(byteArrayOf('F'.code.toByte(), 'F'.code.toByte(), 'F'.code.toByte(), 0))
        out.position(0x04)
        out.put("Kelvinscope+".toByteArray(Charsets.ISO_8859_1))   // creator
        out.position(0x14)
        out.putInt(100)               // file format version
        out.putInt(HEADER_BYTES)      // record index offset
        out.putInt(INDEX_SLOTS)       // record index count
        out.putInt(2)                 // as the official files have it
        out.position(0x34)
        out.putInt(total)
        // The index: the two records, then empty slots up to where the records start.
        fun entry(slot: Int, type: Int, sub: Int, version: Int, at: Int, length: Int) {
            out.position(HEADER_BYTES + slot * 32)
            out.putShort(type.toShort()).putShort(sub.toShort())
            out.putInt(version).putInt(slot + 1).putInt(at).putInt(length)
            out.putInt(0).putInt(0).putInt(0)
        }
        var slot = 0
        if (photoRecord != null) entry(slot++, EMBEDDED_IMAGE, 5, 100, photoAt, photoRecord.size)
        entry(slot++, CAMERA_INFO, 1, 116, infoAt, infoRecord.size)
        entry(slot, RAW_DATA, 3, 101, rawAt, rawRecord.size)
        out.position(photoAt)
        photoRecord?.let { out.put(it) }
        out.put(infoRecord)
        out.put(rawRecord)
        return out.array()
    }

    /** [jpeg] with [fff] inserted as APP1 "FLIR" chunks after any JFIF/Exif segments. */
    fun embed(jpeg: ByteArray, fff: ByteArray): ByteArray {
        require(jpeg.size > 4 && jpeg[0] == 0xFF.toByte() && jpeg[1] == 0xD8.toByte()) { "not a JPEG" }
        val chunks = (fff.size + CHUNK_PAYLOAD - 1) / CHUNK_PAYLOAD
        require(chunks in 1..255) { "FFF blob of ${fff.size} bytes does not fit" }
        // After SOI and the APP0/APP1 that are already there, before the tables.
        var at = 2
        while (at + 4 <= jpeg.size && jpeg[at] == 0xFF.toByte() && (jpeg[at + 1].toInt() and 0xFF) in 0xE0..0xE1) {
            at += 2 + (((jpeg[at + 2].toInt() and 0xFF) shl 8) or (jpeg[at + 3].toInt() and 0xFF))
            require(at <= jpeg.size) { "JPEG segment runs past the end of the file" }
        }
        val out = ByteArrayOutputStream(jpeg.size + fff.size + chunks * 12)
        out.write(jpeg, 0, at)
        for (n in 0 until chunks) {
            val from = n * CHUNK_PAYLOAD
            val part = fff.copyOfRange(from, minOf(fff.size, from + CHUNK_PAYLOAD))
            val length = part.size + 2 + 8
            out.write(0xFF); out.write(0xE1)
            out.write(length shr 8); out.write(length and 0xFF)
            out.write(byteArrayOf('F'.code.toByte(), 'L'.code.toByte(), 'I'.code.toByte(), 'R'.code.toByte(), 0))
            out.write(1)              // reserved, 1 in the official files
            out.write(n)              // this chunk's number
            out.write(chunks - 1)     // the last chunk's number
            out.write(part)
        }
        out.write(jpeg, at, jpeg.size - at)
        return out.toByteArray()
    }

    /** EmbeddedImage: a 32-byte header (type 3 = JPEG, size) and the JPEG; null if its size cannot be read. */
    private fun embeddedImage(jpeg: ByteArray): ByteArray? {
        val (w, h) = jpegSize(jpeg) ?: return null
        val b = ByteBuffer.allocate(RAW_HEADER_BYTES + jpeg.size).order(ByteOrder.LITTLE_ENDIAN)
        b.putShort(0, 3)
        b.putShort(2, w.toShort())
        b.putShort(4, h.toShort())
        b.putShort(0x0C, (w - 1).toShort())
        b.putShort(0x10, (h - 1).toShort())
        b.position(RAW_HEADER_BYTES)
        b.put(jpeg)
        return b.array()
    }

    /** Width and height from a JPEG's start-of-frame segment, or null. */
    fun jpegSize(jpeg: ByteArray): Pair<Int, Int>? {
        var i = 2
        while (i + 9 < jpeg.size && jpeg[i] == 0xFF.toByte()) {
            val marker = jpeg[i + 1].toInt() and 0xFF
            val length = ((jpeg[i + 2].toInt() and 0xFF) shl 8) or (jpeg[i + 3].toInt() and 0xFF)
            if (marker in 0xC0..0xC2) {
                val h = ((jpeg[i + 5].toInt() and 0xFF) shl 8) or (jpeg[i + 6].toInt() and 0xFF)
                val w = ((jpeg[i + 7].toInt() and 0xFF) shl 8) or (jpeg[i + 8].toInt() and 0xFF)
                return if (w in 1..0xFFFF && h in 1..0xFFFF) w to h else null
            }
            if (marker == 0xDA || length < 2) return null
            i += 2 + length
        }
        return null
    }

    /** RawData: a 32-byte header, then the PNG of the counts. */
    private fun rawData(raw: IntArray, width: Int, height: Int): ByteArray {
        val png = png16(IntArray(raw.size) { swap16(raw[it] * USB_SCALE) }, width, height)
        val b = ByteBuffer.allocate(RAW_HEADER_BYTES + png.size).order(ByteOrder.LITTLE_ENDIAN)
        b.putShort(0, 2)                          // byte order of this record: little-endian
        b.putShort(2, width.toShort())
        b.putShort(4, height.toShort())
        b.putShort(0x0C, (width - 1).toShort())
        b.putShort(0x10, (height - 1).toShort())
        b.position(RAW_HEADER_BYTES)
        b.put(png)
        return b.array()
    }

    /** CameraInfo at exiftool's offsets; everything not set is zero, serial numbers included. */
    private fun cameraInfo(
        raw: IntArray, width: Int, height: Int, p: Planck, model: String, software: String, takenAtMillis: Long,
    ): ByteArray {
        val b = ByteBuffer.allocate(CAMERA_INFO_BYTES).order(ByteOrder.LITTLE_ENDIAN)
        b.putShort(0, 2)
        b.putShort(2, width.toShort())
        b.putShort(4, height.toShort())
        b.putShort(0x0C, (width - 1).toShort())
        b.putShort(0x10, (height - 1).toShort())
        b.putFloat(0x20, p.emissivity.toFloat())
        b.putFloat(0x24, p.objectDistance.toFloat())                // object distance, m
        b.putFloat(0x28, p.reflectedTemperature.toFloat())
        b.putFloat(0x2C, p.atmosphericTemperature.toFloat())
        b.putFloat(0x30, p.irWindowTemperature.toFloat())
        b.putFloat(0x34, p.irWindowTransmission.toFloat())
        b.putFloat(0x3C, p.relativeHumidity.toFloat())              // relative humidity, 0..1
        b.putFloat(0x58, p.r1.toFloat())
        b.putFloat(0x5C, p.b.toFloat())
        b.putFloat(0x60, p.f.toFloat())
        // FLIR's atmosphere model: with these, exiftool-based tools get the same transmission
        // from distance, humidity and air temperature as [AirCoefficients.transmission].
        b.putFloat(0x70, p.air.alpha1.toFloat())
        b.putFloat(0x74, p.air.alpha2.toFloat())
        b.putFloat(0x78, p.air.beta1.toFloat())
        b.putFloat(0x7C, p.air.beta2.toFloat())
        b.putFloat(0x80, p.air.x.toFloat())
        // The camera's working and clipping ranges in kelvin, as the official files have them.
        for ((at, k) in listOf(0x90 to 393.15f, 0x94 to 233.15f, 0x98 to 423.15f, 0x9C to 213.15f,
            0xA0 to 393.15f, 0xA4 to 233.15f, 0xA8 to 423.15f, 0xAC to 213.15f)) b.putFloat(at, k)
        text(b, 0xD4, 32, model)
        text(b, 0x114, 16, software)
        b.putInt(0x308, p.o.toInt())
        b.putFloat(0x30C, p.r2.toFloat())
        b.putShort(0x310, 4)
        b.putShort(0x312, 0xFFFF.toShort())
        val sorted = raw.sorted()
        b.putShort(0x338, (sorted[sorted.size / 2] * USB_SCALE).coerceIn(0, 0xFFFF).toShort())
        b.putShort(0x33C, ((sorted.last() - sorted.first()) * USB_SCALE).coerceIn(0, 0xFFFF).toShort())
        // DateTimeOriginal: seconds since 1970, milliseconds, then minutes west of UTC. The
        // JPEG written by Bitmap.compress has no Exif, so this is the file's only date.
        b.putInt(0x384, (takenAtMillis / 1000).toInt())
        b.putInt(0x388, (takenAtMillis % 1000).toInt())
        b.putShort(0x38C, (-java.util.TimeZone.getDefault().getOffset(takenAtMillis) / 60_000).toShort())
        return b.array()
    }

    private fun text(b: ByteBuffer, at: Int, size: Int, s: String) {
        val bytes = s.toByteArray(Charsets.ISO_8859_1).take(size - 1)
        for ((i, v) in bytes.withIndex()) b.put(at + i, v)
    }

    private fun swap16(v: Int): Int {
        val c = v.coerceIn(0, 0xFFFF)
        return ((c and 0xFF) shl 8) or (c shr 8)
    }

    /** A 16-bit greyscale PNG; each sample's bytes are written as given, high byte first. */
    fun png16(samples: IntArray, width: Int, height: Int): ByteArray {
        val rows = ByteArray(height * (1 + width * 2))
        var at = 0
        for (y in 0 until height) {
            rows[at++] = 0 // filter: none
            for (x in 0 until width) {
                val v = samples[y * width + x]
                rows[at++] = (v shr 8).toByte()
                rows[at++] = v.toByte()
            }
        }
        val deflater = Deflater(Deflater.BEST_COMPRESSION)
        deflater.setInput(rows)
        deflater.finish()
        val z = ByteArrayOutputStream(rows.size / 2 + 64)
        val buf = ByteArray(8192)
        while (!deflater.finished()) z.write(buf, 0, deflater.deflate(buf))
        deflater.end()

        val out = ByteArrayOutputStream(z.size() + 64)
        out.write(byteArrayOf(0x89.toByte(), 'P'.code.toByte(), 'N'.code.toByte(), 'G'.code.toByte(), 0x0D, 0x0A, 0x1A, 0x0A))
        val ihdr = ByteBuffer.allocate(13).order(ByteOrder.BIG_ENDIAN)
            .putInt(width).putInt(height).put(16).put(0).put(0).put(0).put(0).array()
        chunk(out, "IHDR", ihdr)
        chunk(out, "IDAT", z.toByteArray())
        chunk(out, "IEND", ByteArray(0))
        return out.toByteArray()
    }

    private fun chunk(out: ByteArrayOutputStream, type: String, data: ByteArray) {
        out.write(ByteBuffer.allocate(4).order(ByteOrder.BIG_ENDIAN).putInt(data.size).array())
        val body = type.toByteArray(Charsets.US_ASCII) + data
        out.write(body)
        val crc = CRC32().apply { update(body) }
        out.write(ByteBuffer.allocate(4).order(ByteOrder.BIG_ENDIAN).putInt(crc.value.toInt()).array())
    }
}
