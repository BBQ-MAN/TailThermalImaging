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

import java.net.InetAddress
import java.net.Socket
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** The server on the loopback address, spoken to with raw sockets, as a browser would. */
class LanServerTest {

    private val loopback = InetAddress.getByName("127.0.0.1")
    private lateinit var server: LanServer

    @Before
    fun start() {
        server = LanServer(loopback, 8, "tok123", "PAGE".toByteArray())
        server.start()
    }

    @After
    fun stop() = server.stop()

    private fun get(
        path: String,
        host: String = "127.0.0.1:${server.port}",
        method: String = "GET",
        extra: String = "",
    ): String = Socket(loopback, server.port).use { s ->
        s.soTimeout = 3000
        s.getOutputStream().write("$method $path HTTP/1.1\r\nHost: $host\r\n$extra\r\n".toByteArray())
        s.getOutputStream().flush()
        String(s.getInputStream().readBytes(), Charsets.ISO_8859_1)
    }

    private fun status(response: String) = response.substringBefore("\r\n").split(' ')[1].toInt()

    @Test
    fun thePageComesWithTheTokenAndSecurityHeadersAndSetsACookie() {
        val r = get("/?t=tok123")
        assertEquals(200, status(r))
        assertTrue(r.endsWith("PAGE"))
        assertTrue(r.contains("Cache-Control: no-store"))
        assertTrue(r.contains("Content-Security-Policy: default-src 'none'"))
        assertTrue(r.contains("Referrer-Policy: no-referrer"))
        assertTrue(r.contains("X-Frame-Options: DENY"))
        assertFalse(r.contains("Access-Control-Allow-Origin"))
        assertTrue(r.contains("Set-Cookie: kt=tok123; HttpOnly; SameSite=Strict"))
    }

    @Test
    fun withoutTheTokenOrWithAWrongOneNothingIsServed() {
        assertEquals(403, status(get("/")))
        assertEquals(403, status(get("/?t=tok124")))
        assertEquals(403, status(get("/readings.json")))
        assertEquals(403, status(get("/stream.mjpg?t=")))
    }

    @Test
    fun theCookieStandsInForTheTokenOnAReload() {
        assertEquals(200, status(get("/", extra = "Cookie: a=1; kt=tok123\r\n")))
        assertEquals(403, status(get("/", extra = "Cookie: kt=nope\r\n")))
    }

    @Test
    fun pathsThatAreNotHereAreNotFoundWithoutAToken() {
        assertEquals(404, status(get("/favicon.ico")))
        assertEquals(404, status(get("/apple-touch-icon.png")))
        // And asking for them did not count against anyone: the page still opens.
        repeat(20) { get("/favicon.ico") }
        assertEquals(200, status(get("/?t=tok123")))
    }

    @Test
    fun aHostThatIsNotTheServersOwnAddressIsRefused() {
        assertEquals(421, status(get("/?t=tok123", host = "rebind.example:${server.port}")))
        assertEquals(421, status(get("/?t=tok123", host = "127.0.0.1")))
    }

    @Test
    fun onlyGetIsAnswered() {
        assertEquals(405, status(get("/?t=tok123", method = "POST")))
    }

    @Test
    fun readingsAndTheSnapshotAreTheLatestPublished() {
        assertEquals("{}", get("/readings.json?t=tok123").substringAfter("\r\n\r\n"))
        assertEquals(503, status(get("/snapshot.jpg?t=tok123")))
        server.publish(byteArrayOf(1, 2, 3), "{\"max\":\"21.0\"}") { byteArrayOf(9, 9) }
        val readings = get("/readings.json?t=tok123")
        assertTrue(readings.endsWith("{\"max\":\"21.0\"}"))
        assertTrue(readings.contains("application/json"))
        val snap = get("/snapshot.jpg?t=tok123")
        assertTrue(snap.contains("Content-Disposition: inline"))
        assertEquals("\u0009\u0009", snap.substringAfter("\r\n\r\n"))
    }

    @Test
    fun theStreamSendsEachNewPictureAsAPartAndStopsWhenTheServerStops() {
        server.publish(byteArrayOf(7, 7, 7, 7), "{}") { ByteArray(0) }
        Socket(loopback, server.port).use { s ->
            s.soTimeout = 3000
            s.getOutputStream().write("GET /stream.mjpg?t=tok123 HTTP/1.1\r\nHost: 127.0.0.1:${server.port}\r\n\r\n".toByteArray())
            val input = s.getInputStream()
            val seen = StringBuilder()
            while (!seen.contains("Content-Length: 4\r\n\r\n")) seen.append(input.read().toChar())
            assertTrue(seen.contains("multipart/x-mixed-replace; boundary=frame"))
            assertTrue(seen.contains("--frame\r\nContent-Type: image/jpeg"))
            assertTrue(server.wantsFrames())
            assertEquals(7, input.read())
            server.stop()
            // Closed from our side: reading ends instead of waiting for the timeout.
            var n = 0
            while (input.read() >= 0 && n++ < 100) Unit
            assertTrue(n < 100)
        }
    }

    @Test
    fun aThirdStreamReplacesTheOldest() {
        server.publish(byteArrayOf(1), "{}") { ByteArray(0) }
        fun open() = Socket(loopback, server.port).also { s ->
            s.soTimeout = 3000
            s.getOutputStream().write("GET /stream.mjpg?t=tok123 HTTP/1.1\r\nHost: 127.0.0.1:${server.port}\r\n\r\n".toByteArray())
            val buf = StringBuilder()
            while (!buf.endsWith("Content-Length: 1\r\n\r\n")) buf.append(s.getInputStream().read().toChar())
        }
        val first = open()
        Thread.sleep(50)
        val second = open()
        Thread.sleep(50)
        val third = open()
        try {
            // The oldest was closed: it reads to the end.
            var n = 0
            while (first.getInputStream().read() >= 0 && n++ < 200) Unit
            assertTrue(n < 200)
        } finally {
            first.close(); second.close(); third.close()
        }
    }
}
