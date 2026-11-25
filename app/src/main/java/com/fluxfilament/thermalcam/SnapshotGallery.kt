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
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import java.io.File
import java.text.SimpleDateFormat
import java.util.Locale

/**
 * The snapshots this app has saved, for picking one to measure again without going
 * through the system file picker.
 *
 * Since Android 10 the app sees through MediaStore only the files it created itself,
 * which is exactly the set wanted here; a file from elsewhere still comes in through
 * the picker. Before 10 the counts live in the app's own documents folder.
 */
object SnapshotGallery {

    class Entry(val uri: Uri, val name: String)

    /** The saved counts, newest first (the names carry their time, so name order is time order). */
    fun list(context: Context): List<Entry> {
        val found = ArrayList<Entry>()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            // SnapshotSaver.saveBytes tries the pictures collection first for anything whose
            // type starts with image/, which a PGM's does, and Downloads when that refuses.
            val places = listOf(
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI to Environment.DIRECTORY_PICTURES,
                MediaStore.Downloads.EXTERNAL_CONTENT_URI to Environment.DIRECTORY_DOWNLOADS,
            )
            for ((collection, root) in places) {
                context.contentResolver.query(
                    collection,
                    arrayOf(MediaStore.MediaColumns._ID, MediaStore.MediaColumns.DISPLAY_NAME),
                    "${MediaStore.MediaColumns.RELATIVE_PATH} LIKE ? AND ${MediaStore.MediaColumns.DISPLAY_NAME} LIKE ?",
                    arrayOf("$root/${SnapshotSaver.ALBUM}/${SnapshotSaver.RAW}%", "%.${RawCounts.EXTENSION}"),
                    null,
                )?.use { c ->
                    while (c.moveToNext()) {
                        found += Entry(android.content.ContentUris.withAppendedId(collection, c.getLong(0)), c.getString(1))
                    }
                }
            }
        } else {
            val dir = File(context.getExternalFilesDir(Environment.DIRECTORY_DOCUMENTS), SnapshotSaver.RAW)
            dir.listFiles { f -> f.name.endsWith("." + RawCounts.EXTENSION) }?.forEach { found += Entry(Uri.fromFile(it), it.name) }
        }
        return found.sortedByDescending { it.name }
    }

    /** "flir-20261126-140307.pgm" as "2026-11-26 14:03:07"; any other name as it is. */
    fun label(name: String): String {
        val m = NAME.matchEntire(name) ?: return name
        val (y, mo, d, h, mi, s) = m.destructured
        return "$y-$mo-$d $h:$mi:$s"
    }

    private val NAME = Regex("""flir-(\d{4})(\d{2})(\d{2})-(\d{2})(\d{2})(\d{2})(?:-\d+)?\.pgm""")

    /** A small picture of the counts in the Iron palette, stretched between their own min and max. */
    fun thumbnail(decoded: RawCounts.Decoded): Bitmap {
        val lo = decoded.raw.min()
        val span = (decoded.raw.max() - lo).coerceAtLeast(1)
        val lut = Palette.IRON.lut
        val pixels = IntArray(decoded.raw.size) { lut[((decoded.raw[it] - lo).toLong() * 255 / span).toInt()] }
        return Bitmap.createBitmap(pixels, decoded.width, decoded.height, Bitmap.Config.ARGB_8888)
    }
}
