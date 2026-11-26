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

/** What can start or end a LAN viewer session. */
enum class LanEvent {
    START,
    STOP_BY_USER,
    USB_DETACHED,
    IDLE_TIMEOUT,
    NETWORK_LOST,

    /** The activity that drives the camera was destroyed: there will be no more frames. */
    APP_CLOSED,

    /** The app left the screen: the screen is off, or another app is in front. Not an end. */
    APP_BACKGROUNDED,
    APP_FOREGROUNDED,
}

/**
 * Whether a session is running, as events move it. The rule this exists to hold: leaving the
 * screen is not an event that ends it. It used to, and a viewer address sent to another
 * device from a share sheet (which puts the app in the background) was dead on arrival.
 */
class LanLifecycle {

    var running = false
        private set

    /** True when the event changed whether a session runs. */
    fun on(event: LanEvent): Boolean = when (event) {
        LanEvent.START -> change(true)
        LanEvent.STOP_BY_USER, LanEvent.USB_DETACHED, LanEvent.IDLE_TIMEOUT, LanEvent.NETWORK_LOST, LanEvent.APP_CLOSED -> change(false)
        LanEvent.APP_BACKGROUNDED, LanEvent.APP_FOREGROUNDED -> false
    }

    private fun change(to: Boolean): Boolean = (running != to).also { running = to }

    companion object {
        /** The minutes the settings offer for "stop when nobody has connected"; 0 is never. */
        val IDLE_CHOICES = listOf(5, 10, 30, 0)
        const val DEFAULT_IDLE_MINUTES = 10

        /** The saved choice if it is one of the offered ones, else the default. */
        fun idleMinutes(saved: Int) = if (saved in IDLE_CHOICES) saved else DEFAULT_IDLE_MINUTES

        /**
         * Whether a server that last served something at [lastActivityMs] and has [openConnections]
         * open has been idle for longer than [idleStopMs] (0: never idle).
         */
        fun idleExpired(nowMs: Long, lastActivityMs: Long, openConnections: Int, idleStopMs: Long): Boolean =
            idleStopMs > 0 && openConnections == 0 && nowMs - lastActivityMs > idleStopMs
    }
}
