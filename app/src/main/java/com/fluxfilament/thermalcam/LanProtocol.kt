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

import java.io.IOException
import java.io.InputStream
import java.net.Inet4Address
import java.net.InetAddress
import java.net.URLDecoder
import java.security.MessageDigest
import java.security.SecureRandom

/** One request the LAN viewer accepted to read: always a GET, always small. */
class HttpRequest(
    val path: String,
    val query: Map<String, String>,
    /** Header names in lower case. */
    val headers: Map<String, String>,
)

/** A request that is refused before anything is looked at, with the status to say so. */
class BadRequest(val status: Int, message: String) : IOException(message)

/**
 * The parts of the LAN viewer that decide who is let in and what is read from them,
 * apart from the sockets so that each can be tested with plain values.
 *
 * The server is a convenience for looking at the picture on another phone on the same
 * Wi-Fi, not a service: every limit here is deliberately tight, and anything that is
 * not exactly what the bundled page sends is refused rather than interpreted.
 */
object LanProtocol {

    const val MAX_REQUEST_LINE = 2048
    const val MAX_HEADER_BYTES = 8192
    const val MAX_URL_PARAMS = 8

    /** 128 random bits as 32 hex digits: long enough that guessing is not a plan. */
    fun newToken(random: SecureRandom = SecureRandom()): String {
        val bytes = ByteArray(16).also(random::nextBytes)
        return bytes.joinToString("") { "%02x".format(it) }
    }

    /** Equal without telling, by timing, how many leading characters matched. */
    fun tokenMatches(expected: String, given: String?): Boolean =
        given != null && MessageDigest.isEqual(expected.toByteArray(Charsets.UTF_8), given.toByteArray(Charsets.UTF_8))

    /**
     * Reads the request line and headers from [input], and nothing after them.
     * Bytes are counted as they come, so a client that never stops sending a header is
     * cut off at [MAX_HEADER_BYTES] instead of being buffered. [expired] is polled
     * between bytes: a client that dribbles one byte a second is the slow kind of
     * attack the per-read socket timeout does not catch.
     */
    fun parseRequest(input: InputStream, expired: () -> Boolean = { false }): HttpRequest {
        val head = StringBuilder()
        var lineLength = 0
        var firstLineDone = false
        while (true) {
            if (expired()) throw BadRequest(408, "too slow")
            val b = input.read()
            if (b < 0) throw BadRequest(400, "closed early")
            head.append(b.toChar())
            if (head.length > MAX_HEADER_BYTES) throw BadRequest(431, "headers too large")
            if (b == '\n'.code) {
                firstLineDone = true
                if (head.endsWith("\r\n\r\n")) break
                lineLength = 0
            } else {
                lineLength++
                if (!firstLineDone && lineLength > MAX_REQUEST_LINE) throw BadRequest(414, "request line too long")
            }
        }
        val lines = head.toString().split("\r\n").filter { it.isNotEmpty() }
        val parts = lines.firstOrNull()?.split(' ') ?: throw BadRequest(400, "no request line")
        if (parts.size != 3 || !parts[2].startsWith("HTTP/1.")) throw BadRequest(400, "malformed request line")
        if (parts[0] != "GET") throw BadRequest(405, "only GET")
        val target = parts[1]
        if (!target.startsWith("/") || target.startsWith("//")) throw BadRequest(400, "bad target")
        val path = target.substringBefore('?')
        if (path.contains("..") || path.any { it.code < 0x21 || it.code > 0x7e }) throw BadRequest(400, "bad path")
        val query = LinkedHashMap<String, String>()
        if (target.contains('?')) {
            for (pair in target.substringAfter('?').split('&').filter { it.isNotEmpty() }.take(MAX_URL_PARAMS)) {
                val key = decode(pair.substringBefore('='))
                if (key in query) throw BadRequest(400, "repeated parameter")
                query[key] = decode(pair.substringAfter('=', ""))
            }
        }
        val headers = LinkedHashMap<String, String>()
        for (line in lines.drop(1)) {
            val colon = line.indexOf(':')
            if (colon <= 0) throw BadRequest(400, "malformed header")
            headers.putIfAbsent(line.substring(0, colon).trim().lowercase(), line.substring(colon + 1).trim())
        }
        return HttpRequest(path, query, headers)
    }

    /** The value of cookie [name] in a Cookie header, or null. */
    fun cookie(header: String?, name: String): String? =
        header?.split(';')?.map { it.trim() }?.firstOrNull { it.startsWith("$name=") }?.substringAfter('=')

    private fun decode(s: String) = try {
        URLDecoder.decode(s, "UTF-8")
    } catch (e: IllegalArgumentException) {
        throw BadRequest(400, "bad escape")
    }

    /**
     * Whether [remote] is on the same IPv4 network as [local] ([prefixLength] bits). The
     * server is bound to the Wi-Fi address only, so this is a second wall: a route that
     * somehow reaches the socket from elsewhere still gets nothing. No test for private
     * ranges on top: some networks (schools, offices) hand out public addresses, and the
     * token is what protects the picture, not the address.
     */
    fun peerAllowed(remote: InetAddress, local: InetAddress, prefixLength: Int): Boolean {
        if (remote !is Inet4Address || local !is Inet4Address || prefixLength !in 1..32) return false
        val a = remote.address
        val b = local.address
        var bits = prefixLength
        for (i in 0 until 4) {
            val mask = if (bits >= 8) 0xFF else if (bits <= 0) 0 else (0xFF shl (8 - bits)) and 0xFF
            if ((a[i].toInt() and mask) != (b[i].toInt() and mask)) return false
            bits -= 8
        }
        return true
    }

    /**
     * A browser asked for this server by its own address, as the QR code says. Any other
     * Host - a name that happens to resolve here, as in a DNS rebinding attack - is not
     * the page this server was started for.
     */
    fun hostMatches(header: String?, local: InetAddress, port: Int): Boolean =
        header != null && header == "${local.hostAddress}:$port"

    /** A JSON string literal for [s]. */
    fun jsonString(s: String): String {
        val sb = StringBuilder("\"")
        for (c in s) {
            when {
                c == '"' -> sb.append("\\\"")
                c == '\\' -> sb.append("\\\\")
                c == '\n' -> sb.append("\\n")
                c.code < 0x20 -> sb.append("\\u%04x".format(c.code))
                else -> sb.append(c)
            }
        }
        return sb.append('"').toString()
    }
}
