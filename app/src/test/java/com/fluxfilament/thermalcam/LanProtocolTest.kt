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

import java.io.ByteArrayInputStream
import java.net.InetAddress
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class LanProtocolTest {

    private fun parse(text: String, expired: () -> Boolean = { false }) =
        LanProtocol.parseRequest(ByteArrayInputStream(text.toByteArray(Charsets.ISO_8859_1)), expired)

    private fun status(text: String, expired: () -> Boolean = { false }): Int =
        try {
            parse(text, expired)
            fail("accepted")
            0
        } catch (e: BadRequest) {
            e.status
        }

    @Test
    fun aPlainGetIsParsedWithItsQueryAndLowerCasedHeaders() {
        val r = parse("GET /readings.json?t=abc%20d&x= HTTP/1.1\r\nHost: 192.168.0.2:5000\r\nCookie: kt=zz\r\n\r\n")
        assertEquals("/readings.json", r.path)
        assertEquals("abc d", r.query["t"])
        assertEquals("", r.query["x"])
        assertEquals("192.168.0.2:5000", r.headers["host"])
        assertEquals("zz", LanProtocol.cookie(r.headers["cookie"], "kt"))
    }

    @Test
    fun everythingElseIsRefusedWithTheRightStatus() {
        assertEquals(405, status("POST / HTTP/1.1\r\n\r\n"))
        assertEquals(400, status("GET http://evil/ HTTP/1.1\r\n\r\n"))
        assertEquals(400, status("GET //evil HTTP/1.1\r\n\r\n"))
        assertEquals(400, status("GET /a/../b HTTP/1.1\r\n\r\n"))
        assertEquals(400, status("GET / HTTP/2\r\n\r\n"))
        assertEquals(400, status("GET /?t=a&t=b HTTP/1.1\r\n\r\n"))
        assertEquals(400, status("GET /?t=%zz HTTP/1.1\r\n\r\n"))
        assertEquals(400, status("GET / HTTP/1.1\r\nnocolon\r\n\r\n"))
        assertEquals(400, status("GET / HTTP/1.1\r\n"))
    }

    @Test
    fun limitsAreEnforcedWhileReadingNotAfter() {
        assertEquals(414, status("GET /" + "a".repeat(2100) + " HTTP/1.1\r\n\r\n"))
        assertEquals(431, status("GET / HTTP/1.1\r\n" + "X: " + "a".repeat(9000) + "\r\n\r\n"))
        assertEquals(408, status("GET / HTTP/1.1\r\n\r\n", expired = { true }))
    }

    @Test
    fun theTokenIsLongRandomAndCompared() {
        val a = LanProtocol.newToken()
        val b = LanProtocol.newToken()
        assertEquals(32, a.length)
        assertTrue(a.all { it in "0123456789abcdef" })
        assertTrue(a != b)
        assertTrue(LanProtocol.tokenMatches(a, a))
        assertFalse(LanProtocol.tokenMatches(a, b))
        assertFalse(LanProtocol.tokenMatches(a, null))
        assertFalse(LanProtocol.tokenMatches(a, a.dropLast(1)))
    }

    @Test
    fun onlyPeersOnTheSameSubnetAreLetIn() {
        val me = InetAddress.getByName("192.168.1.20")
        assertTrue(LanProtocol.peerAllowed(InetAddress.getByName("192.168.1.77"), me, 24))
        assertFalse(LanProtocol.peerAllowed(InetAddress.getByName("192.168.2.77"), me, 24))
        assertTrue(LanProtocol.peerAllowed(InetAddress.getByName("192.168.2.77"), me, 16))
        assertFalse(LanProtocol.peerAllowed(InetAddress.getByName("10.0.0.5"), me, 24))
        // A /22 splits on a bit that is not at a byte edge.
        val big = InetAddress.getByName("10.1.4.9")
        assertTrue(LanProtocol.peerAllowed(InetAddress.getByName("10.1.7.200"), big, 22))
        assertFalse(LanProtocol.peerAllowed(InetAddress.getByName("10.1.8.1"), big, 22))
        assertFalse(LanProtocol.peerAllowed(InetAddress.getByName("::1"), me, 24))
        assertFalse(LanProtocol.peerAllowed(InetAddress.getByName("192.168.1.77"), me, 0))
    }

    @Test
    fun hostMustBeThisServersOwnAddress() {
        val me = InetAddress.getByName("192.168.1.20")
        assertTrue(LanProtocol.hostMatches("192.168.1.20:5000", me, 5000))
        assertFalse(LanProtocol.hostMatches("evil.example:5000", me, 5000))
        assertFalse(LanProtocol.hostMatches("192.168.1.20", me, 5000))
        assertFalse(LanProtocol.hostMatches(null, me, 5000))
    }

    @Test
    fun jsonStringsAreEscaped() {
        assertEquals("\"a\\\"b\\\\c\\nd\\u0001\"", LanProtocol.jsonString("a\"b\\c\nd\u0001"))
        assertNull(LanProtocol.cookie(null, "kt"))
    }
}
