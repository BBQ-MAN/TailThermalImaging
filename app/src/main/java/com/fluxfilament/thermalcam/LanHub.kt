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

import android.content.Context
import android.content.Intent
import android.util.Log

/**
 * The LAN viewer session, owned by the process rather than by the screen: the server, its
 * state and the foreground service that keeps the process alive while it runs.
 *
 * The activity used to own all of it and stopped it when it left the screen, which is what
 * sharing the address does - the share sheet puts the app in the background - so the address
 * was dead before anyone could open it. Now only the user (the card's switch, the
 * notification's button), the idle timer, the Wi-Fi going away or the camera being unplugged
 * end it; see [LanLifecycle]. The activity still reads the camera and hands pictures to
 * [controllerOrNull], so the session also ends when it is destroyed: without it there are no
 * frames to serve.
 */
object LanHub {

    private const val TAG = "Kelvinscope"

    private var controller: LanController? = null
    private val lifecycle = LanLifecycle()

    /** Called (on any thread) whenever a session starts or ends, for the screen to redraw. */
    @Volatile
    var onChanged: (() -> Unit)? = null

    fun controllerOrNull(): LanController? = controller

    val running: Boolean get() = controller?.running == true

    fun url(): String? = controller?.server?.url()

    /** Starts the server and the foreground service; false when there is no Wi-Fi. */
    @Synchronized
    fun start(context: Context, idleMinutes: Int): Boolean {
        val app = context.applicationContext
        val c = controller ?: LanController(
            app,
            app.assets.open("lan/index.html").use { it.readBytes() },
            { Log.d(TAG, it) },
            { event -> stopped(app, event) },
        ).also { controller = it }
        if (!c.start(idleMinutes * 60_000L)) return false
        lifecycle.on(LanEvent.START)
        app.startForegroundService(Intent(app, LanService::class.java))
        onChanged?.invoke()
        return true
    }

    /** Ends the session for [event] and takes the notification down. */
    @Synchronized
    fun stop(context: Context, event: LanEvent) {
        lifecycle.on(event)
        controller?.stop()
        context.applicationContext.stopService(Intent(context.applicationContext, LanService::class.java))
        onChanged?.invoke()
    }

    /** The server ended itself (idle, Wi-Fi gone): the controller is already stopped. */
    @Synchronized
    private fun stopped(app: Context, event: LanEvent) {
        lifecycle.on(event)
        app.stopService(Intent(app, LanService::class.java))
        onChanged?.invoke()
    }
}
