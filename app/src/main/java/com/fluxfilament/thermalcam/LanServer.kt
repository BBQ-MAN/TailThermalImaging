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

import java.io.BufferedOutputStream
import java.io.IOException
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/**
 * A small HTTP server that shows the live picture to a browser on the same Wi-Fi.
 *
 * Plain JDK sockets, no dependency, and no framework to keep up with: four routes
 * (the page, an MJPEG stream, the readings as JSON, and one JPEG to save), each behind
 * the session [token]. What it does about being exposed - bound to the Wi-Fi address
 * only, same-subnet peers only, token on every request, tight header limits,
 * a cap on connections, and a watchdog that closes any connection
 * that stops making progress - is in [LanProtocol] and below; docs/plus/decisions.md
 * D-13 has the reasoning. It is switched on by hand, for one foreground session, and
 * [stop] closes every socket.
 *
 * The camera thread only ever calls [publish], which swaps in the newest frame and
 * returns; a slow viewer holds up its own thread and no one else's.
 */
class LanServer(
    private val bindAddress: InetAddress,
    private val prefixLength: Int,
    val token: String,
    private val page: ByteArray,
    private val log: (String) -> Unit = {},
    /** Called, off the main thread, when nobody has asked for anything for [IDLE_STOP_MS]. */
    private val onIdle: () -> Unit = {},
    /** How long with no connection and no request before [onIdle]; 0 never. */
    private val idleStopMs: Long = IDLE_STOP_MS,
) {

    private class Latest(val seq: Long, val stream: ByteArray, val readings: String, val snapshot: () -> ByteArray)

    private class Conn(val socket: Socket) {
        val opened = System.nanoTime()
        @Volatile var streaming = false

        /** When the write now under way began, or 0: a write that never ends is a viewer that stopped reading. */
        @Volatile var writeStarted = 0L
    }

    private val lock = Object()
    private var latest: Latest? = null

    @Volatile
    private var running = false
    private var server: ServerSocket? = null
    private val conns = ConcurrentHashMap<Socket, Conn>()
    private val active = AtomicInteger(0)

    @Volatile
    private var lastReadingsAt = 0L

    @Volatile
    private var lastActivity = System.currentTimeMillis()

    /** The port once started. */
    var port: Int = 0
        private set

    /** The address a browser is to be sent to, including the token. */
    fun url(): String = "http://${bindAddress.hostAddress}:$port/?t=$token"

    /** Connections now open; for the status line. */
    val connections: Int get() = conns.size

    /** Whether anyone is looking: the camera thread skips encoding when no one is. */
    fun wantsFrames(): Boolean =
        conns.values.any { it.streaming } || System.currentTimeMillis() - lastReadingsAt < READINGS_GRACE_MS

    fun start() {
        check(!running) { "already running" }
        val s = ServerSocket(0, BACKLOG, bindAddress)
        server = s
        port = s.localPort
        running = true
        Thread({ acceptLoop(s) }, "lan-accept").apply { isDaemon = true }.start()
        Thread({ watchdog() }, "lan-watchdog").apply { isDaemon = true }.start()
        log("LAN viewer listening on ${bindAddress.hostAddress}:$port")
    }

    fun stop() {
        running = false
        runCatching { server?.close() }
        server = null
        for (c in conns.values) runCatching { c.socket.close() }
        conns.clear()
        synchronized(lock) { lock.notifyAll() }
        log("LAN viewer stopped")
    }

    /** The newest picture, as the stream sends it, with the readings that belong to it. */
    fun publish(stream: ByteArray, readingsJson: String, snapshot: () -> ByteArray) {
        synchronized(lock) {
            latest = Latest((latest?.seq ?: 0) + 1, stream, readingsJson, snapshot)
            lock.notifyAll()
        }
    }

    private fun acceptLoop(s: ServerSocket) {
        while (running) {
            val socket = try {
                s.accept()
            } catch (e: IOException) {
                break
            }
            try {
                val peer = socket.inetAddress
                if (!LanProtocol.peerAllowed(peer, bindAddress, prefixLength)) {
                    socket.close()
                    continue
                }
                if (active.get() >= MAX_CONNECTIONS) {
                    refuse(socket, 503, "busy")
                    continue
                }
                socket.soTimeout = READ_TIMEOUT_MS
                socket.tcpNoDelay = true
                val conn = Conn(socket)
                conns[socket] = conn
                // stop() may have run between accept and here; it closed what it could see.
                if (!running) {
                    socket.close()
                    conns.remove(socket)
                    continue
                }
                active.incrementAndGet()
                Thread({ serve(conn) }, "lan-conn").apply { isDaemon = true }.start()
            } catch (e: IOException) {
                runCatching { socket.close() }
            }
        }
    }

    /** Closes connections that have stopped making progress: a stalled reader or writer. */
    private fun watchdog() {
        while (running) {
            try {
                Thread.sleep(WATCHDOG_MS)
            } catch (e: InterruptedException) {
                return
            }
            val now = System.nanoTime()
            for (c in conns.values) {
                val stuckWriting = c.writeStarted != 0L && (now - c.writeStarted) / 1_000_000 > WRITE_STALL_MS
                // A request that has not even been read in full after this long is a slow one.
                val stuckReading = !c.streaming && (now - c.opened) / 1_000_000 > HEAD_DEADLINE_MS + READ_TIMEOUT_MS &&
                    c.writeStarted == 0L
                if (stuckWriting || stuckReading) runCatching { c.socket.close() }
            }
            if (running && LanLifecycle.idleExpired(System.currentTimeMillis(), lastActivity, conns.size, idleStopMs)) {
                log("LAN viewer idle; stopping")
                onIdle()
                return
            }
        }
    }

    private fun serve(conn: Conn) {
        val socket = conn.socket
        try {
            val started = System.nanoTime()
            val request = try {
                LanProtocol.parseRequest(socket.getInputStream()) { (System.nanoTime() - started) / 1_000_000 > HEAD_DEADLINE_MS }
            } catch (e: BadRequest) {
                reply(socket, e.status, "text/plain", e.message.orEmpty().toByteArray())
                return
            }
            if (!LanProtocol.hostMatches(request.headers["host"], bindAddress, port)) {
                reply(socket, 421, "text/plain", "wrong host".toByteArray())
                return
            }
            // Paths that are not ours are not a failed login: browsers ask for /favicon.ico
            // and touch icons on their own, without the token.
            if (request.path !in ROUTES) {
                reply(socket, 404, "text/plain", "not found".toByteArray())
                return
            }
            val viaQuery = LanProtocol.tokenMatches(token, request.query["t"])
            val viaCookie = LanProtocol.tokenMatches(token, LanProtocol.cookie(request.headers["cookie"], COOKIE))
            if (!viaQuery && !viaCookie) {
                reply(socket, 403, "text/plain", "forbidden".toByteArray())
                return
            }
            lastActivity = System.currentTimeMillis()
            when (request.path) {
                "/" -> reply(
                    socket, 200, "text/html; charset=utf-8", page,
                    // So that a reload after the page has dropped the token from the address works.
                    if (viaQuery) "Set-Cookie: $COOKIE=$token; HttpOnly; SameSite=Strict; Path=/" else null,
                )
                "/readings.json" -> {
                    lastReadingsAt = System.currentTimeMillis()
                    val l = synchronized(lock) { latest }
                    reply(socket, 200, "application/json", (l?.readings ?: "{}").toByteArray())
                }
                "/snapshot.jpg" -> {
                    val l = synchronized(lock) { latest }
                    if (l == null) {
                        reply(socket, 503, "text/plain", "no picture yet".toByteArray())
                    } else {
                        reply(
                            socket, 200, "image/jpeg", l.snapshot(),
                            // inline: on an iPhone, a long press on the picture offers "Add to Photos".
                            "Content-Disposition: inline; filename=\"thermal.jpg\"",
                        )
                    }
                }
                else -> stream(conn)
            }
        } catch (e: IOException) {
            // A viewer that went away is not an error worth a line.
        } finally {
            runCatching { socket.close() }
            conns.remove(socket)
            active.decrementAndGet()
        }
    }

    private fun stream(conn: Conn) {
        // Two streams at most: a third (a reload that left the old one behind) replaces the oldest.
        val streams = conns.values.filter { it.streaming }.sortedBy { it.opened }
        if (streams.size >= MAX_STREAMS) runCatching { streams.first().socket.close() }
        val out = BufferedOutputStream(conn.socket.getOutputStream(), 16 * 1024)
        out.write(
            (
                "HTTP/1.1 200 OK\r\n" + SECURITY_HEADERS +
                    "Content-Type: multipart/x-mixed-replace; boundary=frame\r\nConnection: close\r\n\r\n"
                ).toByteArray(),
        )
        out.flush()
        conn.streaming = true
        var seen = 0L
        while (running) {
            val frame = synchronized(lock) {
                while (running && (latest?.seq ?: 0) <= seen) lock.wait(1000)
                latest
            } ?: continue
            if (frame.seq <= seen) continue
            seen = frame.seq
            conn.writeStarted = System.nanoTime()
            out.write("--frame\r\nContent-Type: image/jpeg\r\nContent-Length: ${frame.stream.size}\r\n\r\n".toByteArray())
            out.write(frame.stream)
            out.write("\r\n".toByteArray())
            out.flush()
            conn.writeStarted = 0L
            lastActivity = System.currentTimeMillis()
        }
    }

    private fun refuse(socket: Socket, status: Int, text: String) {
        try {
            socket.soTimeout = 1000
            reply(socket, status, "text/plain", text.toByteArray())
        } catch (e: IOException) {
            // nothing to tell
        } finally {
            runCatching { socket.close() }
        }
    }

    private fun reply(socket: Socket, status: Int, type: String, body: ByteArray, extra: String? = null) {
        val out: OutputStream = socket.getOutputStream()
        conns[socket]?.writeStarted = System.nanoTime()
        val head = "HTTP/1.1 $status ${REASONS[status] ?: "Error"}\r\n" + SECURITY_HEADERS +
            "Content-Type: $type\r\nContent-Length: ${body.size}\r\nConnection: close\r\n" +
            (extra?.let { "$it\r\n" } ?: "") + "\r\n"
        out.write(head.toByteArray())
        out.write(body)
        out.flush()
    }

    companion object {
        const val MAX_CONNECTIONS = 4
        private const val BACKLOG = 8
        private const val READ_TIMEOUT_MS = 5000
        const val MAX_STREAMS = 2
        private const val HEAD_DEADLINE_MS = 3000L
        private const val WRITE_STALL_MS = 5000L
        private const val WATCHDOG_MS = 1000L
        const val IDLE_STOP_MS = 10 * 60_000L
        private const val COOKIE = "kt"
        private val ROUTES = setOf("/", "/readings.json", "/snapshot.jpg", "/stream.mjpg")
        private const val READINGS_GRACE_MS = 3000L

        private val REASONS = mapOf(
            200 to "OK", 400 to "Bad Request", 403 to "Forbidden", 404 to "Not Found",
            405 to "Method Not Allowed", 408 to "Request Timeout", 414 to "URI Too Long",
            421 to "Misdirected Request",
            431 to "Request Header Fields Too Large", 503 to "Service Unavailable",
        )

        /**
         * Sent with every answer. The page needs its own inline script and style and
         * its own address for the picture and the readings, and nothing else: no other
         * origin may be loaded from it, and it may not be framed.
         */
        private const val SECURITY_HEADERS =
            "Cache-Control: no-store\r\n" +
                "X-Content-Type-Options: nosniff\r\n" +
                "Referrer-Policy: no-referrer\r\n" +
                "X-Frame-Options: DENY\r\n" +
                "Content-Security-Policy: default-src 'none'; img-src 'self'; script-src 'unsafe-inline'; " +
                "style-src 'unsafe-inline'; connect-src 'self'; base-uri 'none'; form-action 'none'; frame-ancestors 'none'\r\n"
    }
}
