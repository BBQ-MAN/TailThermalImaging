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
import android.graphics.Bitmap
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import java.io.ByteArrayOutputStream
import java.net.Inet4Address
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Owns the LAN viewer for one foreground session: finds the Wi-Fi address, starts a
 * [LanServer] on it, watches that the network stays what it was, and encodes pictures
 * for it off the camera thread.
 *
 * Only a Wi-Fi client address is used. A phone sharing its own connection (hotspot) has
 * no such network, so the viewer says so instead of opening on a mobile or VPN
 * interface, where the same-subnet check would mean something else.
 */
class LanController(
    private val context: Context,
    private val page: ByteArray,
    private val log: (String) -> Unit,
    /** Called on a background thread whenever the server stops by itself. */
    private val onStopped: (LanEvent) -> Unit,
) {

    class Wifi(val address: Inet4Address, val prefixLength: Int, val network: Network)

    @Volatile
    var server: LanServer? = null
        private set

    private val connectivity = context.getSystemService(ConnectivityManager::class.java)
    private var callback: ConnectivityManager.NetworkCallback? = null
    private val encoder = Executors.newSingleThreadExecutor { r -> Thread(r, "lan-encode").apply { isDaemon = true } }
    private val encoding = AtomicBoolean(false)

    val running: Boolean get() = server != null

    /** The Wi-Fi network's IPv4 address, or null when not on Wi-Fi. */
    @Suppress("DEPRECATION")
    fun wifi(): Wifi? {
        for (network in connectivity.allNetworks) {
            val caps = connectivity.getNetworkCapabilities(network) ?: continue
            if (!caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) continue
            if (caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) continue
            val link = connectivity.getLinkProperties(network) ?: continue
            val v4 = link.linkAddresses.firstOrNull { it.address is Inet4Address } ?: continue
            return Wifi(v4.address as Inet4Address, v4.prefixLength, network)
        }
        return null
    }

    /** Starts the server; false when there is no Wi-Fi to start it on. */
    fun start(idleStopMs: Long = LanServer.IDLE_STOP_MS): Boolean {
        if (server != null) return true
        val wifi = wifi() ?: return false
        val s = LanServer(
            wifi.address, wifi.prefixLength, LanProtocol.newToken(), page, log,
            onIdle = { stop(); onStopped(LanEvent.IDLE_TIMEOUT) },
            idleStopMs = idleStopMs,
        )
        s.start()
        server = s
        // The address or the network going away ends the session: the code on screen
        // would otherwise point at nothing, or at another network's host.
        val cb = object : ConnectivityManager.NetworkCallback() {
            override fun onLost(network: Network) {
                if (network == wifi.network) end(s)
            }

            override fun onLinkPropertiesChanged(network: Network, props: LinkProperties) {
                if (network == wifi.network && props.linkAddresses.none { it.address == wifi.address }) end(s)
            }
        }
        callback = cb
        connectivity.registerNetworkCallback(
            NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_WIFI).build(), cb,
        )
        return true
    }

    /** Only if [s] is still the running one: a late callback must not end a newer session. */
    private fun end(s: LanServer) {
        if (server !== s) return
        stop()
        onStopped(LanEvent.NETWORK_LOST)
    }

    fun stop() {
        server?.stop()
        server = null
        callback?.let { runCatching { connectivity.unregisterNetworkCallback(it) } }
        callback = null
    }

    /**
     * Hands the picture and readings over, if anyone is watching and the encoder is free.
     * [oriented] is the thermal image turned as the screen shows it, at sensor size; it
     * is copied here, because the caller reuses its bitmap.
     */
    fun offer(oriented: Bitmap, readingsJson: String) {
        val s = server ?: return
        if (!encoding.compareAndSet(false, true)) return
        val small = oriented.copy(Bitmap.Config.ARGB_8888, false)
        encoder.execute {
            try {
                s.publish(jpeg(small, STREAM_SCALE, 72), readingsJson) { jpeg(small, SNAPSHOT_SCALE, 92) }
            } finally {
                encoding.set(false)
            }
        }
    }

    private fun jpeg(src: Bitmap, scale: Int, quality: Int): ByteArray {
        val big = Bitmap.createScaledBitmap(src, src.width * scale, src.height * scale, true)
        val out = ByteArrayOutputStream(32 * 1024)
        big.compress(Bitmap.CompressFormat.JPEG, quality, out)
        if (big !== src) big.recycle()
        return out.toByteArray()
    }

    private companion object {
        const val STREAM_SCALE = 4
        const val SNAPSHOT_SCALE = 10
    }
}
