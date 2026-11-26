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

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.hardware.usb.UsbManager
import android.os.Build
import android.os.IBinder
import android.os.PersistableBundle
import android.util.Log

/**
 * Keeps the process in the foreground, with a notification, while the LAN viewer runs - so
 * that leaving the app, or the screen going off, does not take the server (or the camera
 * the app is reading) with it. The server itself is in [LanHub].
 *
 * Type: `connectedDevice`, which is what a USB peripheral the app has the user's permission
 * for is; from Android 14 the system requires that permission to be held when the service
 * starts, and it is, whenever the camera is attached. Without a camera there is nothing for
 * it to cover - this is the recorded-scene playback of a debug build - so then `specialUse`
 * is claimed instead (declared with its reason in the manifest). D-24 has the reasoning.
 */
class LanService : Service() {

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                LanHub.stop(this, LanEvent.STOP_BY_USER)
                stopSelf()
            }
            ACTION_COPY -> LanActions.copy(this, LanHub.url())
            else -> goForeground()
        }
        return START_NOT_STICKY
    }

    private fun goForeground() {
        val url = LanHub.url()
        val notification = LanNotification.build(this, url)
        try {
            foreground(notification, serviceType())
        } catch (e: SecurityException) {
            // connectedDevice was refused (no USB permission after all): the other declared type.
            try {
                foreground(notification, SPECIAL_USE)
            } catch (e2: Exception) {
                Log.w("Kelvinscope", "LAN viewer service could not go foreground: $e2")
                stopSelf()
                return
            }
        }
        // Started in the instant the session ended: nothing to show, so do not stay.
        if (url == null) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
    }

    /** The typed call needs Android 10; before it a foreground service has no type to state. */
    private fun foreground(notification: Notification, type: Int) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) startForeground(NOTIFICATION_ID, notification, type)
        else startForeground(NOTIFICATION_ID, notification)
    }

    private fun serviceType(): Int {
        val usb = getSystemService(UsbManager::class.java)
        val cameraThere = usb.deviceList.values.any {
            it.vendorId == FlirProtocol.VENDOR_ID && it.productId == FlirProtocol.PRODUCT_ID && usb.hasPermission(it)
        }
        // specialUse only exists from Android 14, and only matters where connectedDevice would be refused.
        return if (cameraThere || Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) CONNECTED_DEVICE else SPECIAL_USE
    }

    companion object {
        const val ACTION_STOP = "kr.bbqman.kelvinscope.LAN_STOP"
        const val ACTION_COPY = "kr.bbqman.kelvinscope.LAN_COPY"
        const val NOTIFICATION_ID = 24
        const val CHANNEL = "lan_viewer"
        private const val CONNECTED_DEVICE = ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
        private const val SPECIAL_USE = 0x40000000 // FOREGROUND_SERVICE_TYPE_SPECIAL_USE, API 34
    }
}

/** Copying and sharing the address: the notification's buttons and the card's. */
object LanActions {

    fun copy(context: Context, url: String?) {
        if (url == null) return
        val clip = ClipData.newPlainText("Kelvinscope+", url)
        // The address carries the session's token: keep it out of the clipboard preview.
        clip.description.extras = PersistableBundle().apply { putBoolean("android.content.extra.IS_SENSITIVE", true) }
        context.getSystemService(ClipboardManager::class.java).setPrimaryClip(clip)
    }

    /** The system share sheet with the address; the session keeps running while it is up. */
    fun shareIntent(context: Context, url: String): Intent =
        Intent.createChooser(
            Intent(Intent.ACTION_SEND).setType("text/plain")
                .putExtra(Intent.EXTRA_SUBJECT, context.getString(R.string.lan_share_subject))
                .putExtra(Intent.EXTRA_TEXT, url),
            context.getString(R.string.lan_share),
        )
}

/** The ongoing notification: what is running, and the three things worth doing from it. */
object LanNotification {

    fun build(context: Context, url: String?): Notification {
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(LanService.CHANNEL, context.getString(R.string.lan_notif_channel), NotificationManager.IMPORTANCE_LOW),
        )
        fun service(action: String) = PendingIntent.getService(
            context, action.hashCode(), Intent(context, LanService::class.java).setAction(action),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val open = PendingIntent.getActivity(
            context, 0, Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        // Without the address on a locked screen: it holds the session's token.
        val publicVersion = Notification.Builder(context, LanService.CHANNEL)
            .setSmallIcon(R.drawable.ic_launcher_monochrome)
            .setContentTitle(context.getString(R.string.lan_notif_title))
            .build()
        val builder = Notification.Builder(context, LanService.CHANNEL)
            .setSmallIcon(R.drawable.ic_launcher_monochrome)
            .setContentTitle(context.getString(R.string.lan_notif_title))
            .setContentText(url ?: "")
            .setStyle(Notification.BigTextStyle().bigText(url ?: ""))
            .setContentIntent(open)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(Notification.CATEGORY_SERVICE)
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .setPublicVersion(publicVersion)
        if (url != null) {
            builder.addAction(Notification.Action.Builder(null, context.getString(R.string.lan_action_copy), service(LanService.ACTION_COPY)).build())
            builder.addAction(
                Notification.Action.Builder(
                    null, context.getString(R.string.lan_action_share),
                    PendingIntent.getActivity(context, 1, LanActions.shareIntent(context, url), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT),
                ).build(),
            )
        }
        builder.addAction(Notification.Action.Builder(null, context.getString(R.string.lan_action_stop), service(LanService.ACTION_STOP)).build())
        return builder.build()
    }
}
