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
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LanLifecycleTest {

    @Test
    fun leavingTheScreenDoesNotEndASession() {
        // The regression: a share sheet puts the app in the background and the viewer died with it.
        val l = LanLifecycle()
        assertTrue(l.on(LanEvent.START))
        assertFalse(l.on(LanEvent.APP_BACKGROUNDED))
        assertTrue(l.running)
        assertFalse(l.on(LanEvent.APP_FOREGROUNDED))
        assertTrue(l.running)
    }

    @Test
    fun theUserTheTimerTheNetworkTheCameraAndTheClosedAppEndIt() {
        for (event in listOf(LanEvent.STOP_BY_USER, LanEvent.IDLE_TIMEOUT, LanEvent.NETWORK_LOST, LanEvent.USB_DETACHED, LanEvent.APP_CLOSED)) {
            val l = LanLifecycle()
            l.on(LanEvent.START)
            assertTrue("$event", l.on(event))
            assertFalse("$event", l.running)
            assertFalse("a second $event changes nothing", l.on(event))
        }
    }

    @Test
    fun startingTwiceIsOneSessionAndAStopBeforeAStartIsNothing() {
        val l = LanLifecycle()
        assertFalse(l.on(LanEvent.STOP_BY_USER))
        assertTrue(l.on(LanEvent.START))
        assertFalse(l.on(LanEvent.START))
        assertTrue(l.running)
    }

    @Test
    fun theIdleChoiceIsOneOfTheOfferedOnesOrTheDefault() {
        for (m in listOf(5, 10, 30, 0)) assertEquals(m, LanLifecycle.idleMinutes(m))
        assertEquals(10, LanLifecycle.idleMinutes(7))
        assertEquals(10, LanLifecycle.idleMinutes(-1))
    }

    @Test
    fun aServerIsIdleOnlyWithNoConnectionsAfterTheTime() {
        val min = 60_000L
        assertFalse(LanLifecycle.idleExpired(20 * min, 0, 0, 0))              // never
        assertFalse(LanLifecycle.idleExpired(9 * min, 0, 0, 10 * min))         // not yet
        assertFalse(LanLifecycle.idleExpired(10 * min, 0, 0, 10 * min))        // exactly: not over
        assertTrue(LanLifecycle.idleExpired(10 * min + 1, 0, 0, 10 * min))
        assertFalse(LanLifecycle.idleExpired(60 * min, 0, 1, 10 * min))        // someone is watching
        assertFalse(LanLifecycle.idleExpired(12 * min, 5 * min, 0, 10 * min))  // asked for something 7 min ago
    }

    @Test
    fun aRunningServerCallsOnIdleWhenNobodyComes() {
        val idle = CountDownLatch(1)
        val server = LanServer(InetAddress.getByName("127.0.0.1"), 8, "t", ByteArray(0), onIdle = { idle.countDown() }, idleStopMs = 1200)
        server.start()
        try {
            assertTrue("onIdle was not called", idle.await(6, TimeUnit.SECONDS))
        } finally {
            server.stop()
        }
    }

    @Test
    fun aServerWithTheTimerOffNeverCallsOnIdle() {
        val idle = CountDownLatch(1)
        val server = LanServer(InetAddress.getByName("127.0.0.1"), 8, "t", ByteArray(0), onIdle = { idle.countDown() }, idleStopMs = 0)
        server.start()
        try {
            assertFalse(idle.await(3, TimeUnit.SECONDS))
        } finally {
            server.stop()
        }
    }
}
