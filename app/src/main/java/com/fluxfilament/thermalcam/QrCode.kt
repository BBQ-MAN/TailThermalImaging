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

/**
 * A QR code (ISO/IEC 18004 model 2) for a short piece of text, as a square of
 * dark and light modules.
 *
 * The app shows its web-share address on screen so a phone can open it by
 * scanning; the address is a single URL of some seventy characters, so only what
 * that needs is here: UTF-8 byte mode, error correction level M (about 15% of the
 * codewords can be lost, enough for a phone held at a slight angle to a screen)
 * and versions 1 to 10 (up to 57x57 modules, 213 bytes at level M). Anything longer
 * is refused rather than silently cut. No quiet zone is included and nothing is
 * drawn: the caller paints the [Matrix] and adds its own four-module margin.
 *
 * The mask is chosen the standard way - all eight tried, the lowest penalty kept -
 * so a scanner finds no large blocks or finder-like runs in the data.
 */
object QrCode {

    const val MAX_VERSION = 10

    /** The modules of a finished code; `get(x, y)` is true for a dark one, (0, 0) top left. */
    class Matrix(val size: Int, private val dark: BooleanArray) {
        init {
            require(dark.size == size * size) { "${dark.size} modules for $size x $size" }
        }

        operator fun get(x: Int, y: Int): Boolean = dark[y * size + x]
    }

    /** Level M block layout of one version: EC codewords per block, then the two groups of blocks. */
    private class Layout(val ecPerBlock: Int, val blocks1: Int, val data1: Int, val blocks2: Int) {
        // Group 2 blocks carry one data codeword more than group 1 blocks.
        val dataCodewords get() = blocks1 * data1 + blocks2 * (data1 + 1)
    }

    // ISO/IEC 18004 table 9, level M, versions 1..10.
    private val LAYOUTS = listOf(
        Layout(10, 1, 16, 0), Layout(16, 1, 28, 0), Layout(26, 1, 44, 0), Layout(18, 2, 32, 0),
        Layout(24, 2, 43, 0), Layout(16, 4, 27, 0), Layout(18, 4, 31, 0), Layout(22, 2, 38, 2),
        Layout(22, 3, 36, 2), Layout(26, 4, 43, 1),
    )

    // Annex E: the centres of the alignment patterns along one axis, versions 2..10 (1 has none).
    private val ALIGNMENT = listOf(
        emptyList(), listOf(6, 18), listOf(6, 22), listOf(6, 26), listOf(6, 30), listOf(6, 34),
        listOf(6, 22, 38), listOf(6, 24, 42), listOf(6, 26, 46), listOf(6, 28, 50),
    )

    private const val FORMAT_LEVEL_M = 0 // the two level bits in the format information: L 01, M 00, Q 11, H 10

    /** @throws IllegalArgumentException if [text] does not fit version [MAX_VERSION] at level M. */
    fun encode(text: String): Matrix = encode(text, null)

    /** [forcedMask] 0..7 skips the penalty contest; the tests use it to compare against a reference. */
    internal fun encode(text: String, forcedMask: Int?): Matrix {
        val bytes = text.toByteArray(Charsets.UTF_8)
        val version = (1..MAX_VERSION).firstOrNull { v ->
            // 4 mode bits + character count + the bytes; the terminator may be cut short, so it is not counted.
            4 + (if (v <= 9) 8 else 16) + 8 * bytes.size <= 8 * LAYOUTS[v - 1].dataCodewords
        } ?: throw IllegalArgumentException("${bytes.size} bytes do not fit a version $MAX_VERSION code at level M")
        val layout = LAYOUTS[version - 1]
        val codewords = interleave(dataCodewords(bytes, version, layout), layout)

        val size = 17 + 4 * version
        val g = Grid(size)
        drawFunctionPatterns(g, version)
        placeCodewords(g, codewords)
        val mask = forcedMask ?: (0..7).minByOrNull { m ->
            g.applyMask(m)
            g.drawFormat(m)
            penalty(g).also { g.applyMask(m) } // the same XOR again takes the mask off
        }!!
        g.applyMask(mask)
        g.drawFormat(mask)
        return Matrix(size, g.dark)
    }

    // ---- Codewords ----

    private fun dataCodewords(bytes: ByteArray, version: Int, layout: Layout): ByteArray {
        val bits = ArrayList<Boolean>()
        fun put(value: Int, count: Int) {
            for (i in count - 1 downTo 0) bits += ((value ushr i) and 1) == 1
        }
        put(0b0100, 4) // byte mode
        put(bytes.size, if (version <= 9) 8 else 16)
        for (b in bytes) put(b.toInt() and 0xFF, 8)
        val capacity = layout.dataCodewords * 8
        put(0, minOf(4, capacity - bits.size)) // terminator
        while (bits.size % 8 != 0) bits += false
        val out = ByteArray(layout.dataCodewords)
        for (i in 0 until bits.size / 8) {
            var v = 0
            for (j in 0 until 8) v = (v shl 1) or (if (bits[8 * i + j]) 1 else 0)
            out[i] = v.toByte()
        }
        // The spec's alternating pad codewords.
        for (i in bits.size / 8 until out.size) out[i] = (if ((i - bits.size / 8) % 2 == 0) 0xEC else 0x11).toByte()
        return out
    }

    /** Splits into blocks, appends each block's Reed-Solomon codewords, and weaves them column by column. */
    private fun interleave(data: ByteArray, layout: Layout): ByteArray {
        val divisor = rsDivisor(layout.ecPerBlock)
        val blocks = ArrayList<ByteArray>()
        val ecs = ArrayList<ByteArray>()
        var at = 0
        for (i in 0 until layout.blocks1 + layout.blocks2) {
            val len = layout.data1 + if (i < layout.blocks1) 0 else 1
            val block = data.copyOfRange(at, at + len)
            at += len
            blocks += block
            ecs += rsRemainder(block, divisor)
        }
        val out = java.io.ByteArrayOutputStream(data.size + layout.ecPerBlock * blocks.size)
        for (col in 0..layout.data1) for (b in blocks) if (col < b.size) out.write(b[col].toInt())
        for (col in 0 until layout.ecPerBlock) for (e in ecs) out.write(e[col].toInt())
        return out.toByteArray()
    }

    // ---- Reed-Solomon over GF(256), polynomial x^8 + x^4 + x^3 + x^2 + 1 ----

    private fun gfMul(x: Int, y: Int): Int {
        var z = 0
        for (i in 7 downTo 0) {
            z = (z shl 1) xor ((z ushr 7) * 0x11D)
            z = z xor (((y ushr i) and 1) * x)
        }
        return z
    }

    /** Coefficients of (x - a^0)(x - a^1)...(x - a^(degree-1)), highest power first, leading 1 left out. */
    private fun rsDivisor(degree: Int): IntArray {
        val r = IntArray(degree)
        r[degree - 1] = 1
        var root = 1
        repeat(degree) {
            for (j in 0 until degree) {
                r[j] = gfMul(r[j], root)
                if (j + 1 < degree) r[j] = r[j] xor r[j + 1]
            }
            root = gfMul(root, 2)
        }
        return r
    }

    private fun rsRemainder(data: ByteArray, divisor: IntArray): ByteArray {
        val r = IntArray(divisor.size)
        for (b in data) {
            val factor = (b.toInt() and 0xFF) xor r[0]
            System.arraycopy(r, 1, r, 0, r.size - 1)
            r[r.size - 1] = 0
            for (i in r.indices) r[i] = r[i] xor gfMul(divisor[i], factor)
        }
        return ByteArray(r.size) { r[it].toByte() }
    }

    // ---- The grid ----

    private class Grid(val size: Int) {
        val dark = BooleanArray(size * size)
        private val function = BooleanArray(size * size) // finder, timing, alignment, format, version

        fun get(x: Int, y: Int) = dark[y * size + x]

        fun setFunction(x: Int, y: Int, value: Boolean) {
            dark[y * size + x] = value
            function[y * size + x] = true
        }

        fun place(x: Int, y: Int, value: Boolean) {
            dark[y * size + x] = value
        }

        fun isFunction(x: Int, y: Int) = function[y * size + x]

        /** Flips every data module the mask pattern selects; its own inverse. */
        fun applyMask(mask: Int) {
            for (y in 0 until size) for (x in 0 until size) {
                if (function[y * size + x]) continue
                val flip = when (mask) {
                    0 -> (x + y) % 2 == 0
                    1 -> y % 2 == 0
                    2 -> x % 3 == 0
                    3 -> (x + y) % 3 == 0
                    4 -> (x / 3 + y / 2) % 2 == 0
                    5 -> x * y % 2 + x * y % 3 == 0
                    6 -> (x * y % 2 + x * y % 3) % 2 == 0
                    else -> ((x + y) % 2 + x * y % 3) % 2 == 0
                }
                if (flip) dark[y * size + x] = !dark[y * size + x]
            }
        }

        /** The 15 format bits (level and mask, BCH-protected, XORed with 0x5412), both copies, and the fixed dark module. */
        fun drawFormat(mask: Int) {
            val data = (FORMAT_LEVEL_M shl 3) or mask
            var rem = data
            repeat(10) { rem = (rem shl 1) xor ((rem ushr 9) * 0x537) }
            val bits = ((data shl 10) or rem) xor 0x5412
            fun bit(i: Int) = ((bits ushr i) and 1) == 1
            for (i in 0..5) setFunction(8, i, bit(i))
            setFunction(8, 7, bit(6))
            setFunction(8, 8, bit(7))
            setFunction(7, 8, bit(8))
            for (i in 9..14) setFunction(14 - i, 8, bit(i))
            for (i in 0..7) setFunction(size - 1 - i, 8, bit(i))
            for (i in 8..14) setFunction(8, size - 15 + i, bit(i))
            setFunction(8, size - 8, true)
        }
    }

    private fun drawFunctionPatterns(g: Grid, version: Int) {
        val size = g.size
        for (i in 0 until size) {
            g.setFunction(6, i, i % 2 == 0)
            g.setFunction(i, 6, i % 2 == 0)
        }
        // Finders with their light separators, which reach one module past the 7x7 pattern.
        for ((cx, cy) in listOf(3 to 3, size - 4 to 3, 3 to size - 4)) {
            for (dy in -4..4) for (dx in -4..4) {
                val x = cx + dx
                val y = cy + dy
                if (x !in 0 until size || y !in 0 until size) continue
                val ring = maxOf(Math.abs(dx), Math.abs(dy))
                g.setFunction(x, y, ring != 2 && ring != 4)
            }
        }
        val centres = ALIGNMENT[version - 1]
        for (cx in centres) for (cy in centres) {
            // The three corners where an alignment pattern would sit on a finder are left out.
            if ((cx == 6 && cy == 6) || (cx == 6 && cy == centres.last()) || (cx == centres.last() && cy == 6)) continue
            for (dy in -2..2) for (dx in -2..2) {
                g.setFunction(cx + dx, cy + dy, maxOf(Math.abs(dx), Math.abs(dy)) != 1)
            }
        }
        g.drawFormat(0) // only to reserve the places; the real bits come after the mask is chosen
        if (version >= 7) {
            var rem = version
            repeat(12) { rem = (rem shl 1) xor ((rem ushr 11) * 0x1F25) }
            val bits = (version shl 12) or rem
            for (i in 0 until 18) {
                val bit = ((bits ushr i) and 1) == 1
                val a = size - 11 + i % 3
                val b = i / 3
                g.setFunction(a, b, bit)
                g.setFunction(b, a, bit)
            }
        }
    }

    /** Fills the free modules with the codeword bits in the zig-zag of two-column strips, right to left. */
    private fun placeCodewords(g: Grid, codewords: ByteArray) {
        val size = g.size
        var i = 0
        var right = size - 1
        while (right >= 1) {
            if (right == 6) right = 5 // the vertical timing column is skipped
            for (vert in 0 until size) for (j in 0..1) {
                val x = right - j
                val y = if (((right + 1) and 2) == 0) size - 1 - vert else vert
                if (!g.isFunction(x, y) && i < codewords.size * 8) {
                    g.place(x, y, ((codewords[i ushr 3].toInt() ushr (7 - (i and 7))) and 1) == 1)
                    i++
                }
            }
            right -= 2
        }
        // Whatever is left over (the "remainder bits") stays light, as the spec says.
    }

    // ---- Mask penalty (ISO/IEC 18004, 7.8.3) ----

    private fun penalty(g: Grid): Int {
        val n = g.size
        var total = 0
        // Rule 1: runs of five or more of one colour, and rule 3: 1:1:3:1:1 finder-like runs with four light modules beside.
        val finderLike = listOf(
            booleanArrayOf(true, false, true, true, true, false, true, false, false, false, false),
            booleanArrayOf(false, false, false, false, true, false, true, true, true, false, true),
        )
        for (vertical in listOf(false, true)) {
            for (a in 0 until n) {
                // Light modules past both ends, so a pattern against the edge counts.
                val line = BooleanArray(n + 8) { k -> k in 4 until n + 4 && (if (vertical) g.get(a, k - 4) else g.get(k - 4, a)) }
                var run = 1
                for (k in 1 until n) {
                    if (line[k + 4] == line[k + 3]) {
                        run++
                        if (run == 5) total += 3 else if (run > 5) total++
                    } else run = 1
                }
                for (k in 0..line.size - 11) {
                    for (p in finderLike) if ((0 until 11).all { line[k + it] == p[it] }) total += 40
                }
            }
        }
        // Rule 2: every 2x2 block of one colour.
        for (y in 0 until n - 1) for (x in 0 until n - 1) {
            val c = g.get(x, y)
            if (c == g.get(x + 1, y) && c == g.get(x, y + 1) && c == g.get(x + 1, y + 1)) total += 3
        }
        // Rule 4: how far the share of dark modules is from half, in steps of five percent.
        val dark = g.dark.count { it }
        val all = n * n
        total += ((Math.abs(dark * 20 - all * 10) + all - 1) / all - 1) * 10
        return total
    }
}
