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

import android.graphics.Canvas
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.view.Surface
import java.io.BufferedOutputStream
import java.io.File
import kotlin.math.max
import kotlin.math.min

/** The size a video is recorded at, from the size the picture has on screen. */
object VideoSize {

    /** Longest side recorded; a phone-sized picture is brought down to it. */
    const val MAX_SIDE = 1280

    /**
     * Whole multiples of 16 in each side, at most [MAX_SIDE]: hardware H.264 encoders
     * differ in what else they take, and every one takes this. The picture is scaled to
     * fill it, so the few pixels of rounding are a stretch of under two per cent.
     */
    fun of(viewWidth: Int, viewHeight: Int): Pair<Int, Int> {
        val scale = min(1f, MAX_SIDE / max(viewWidth, viewHeight).toFloat())
        fun side(v: Int) = max(16, ((v * scale).toInt() / 16) * 16)
        return side(viewWidth) to side(viewHeight)
    }
}

/**
 * Records what the screen shows as an H.264 MP4, one frame for each picture the camera
 * delivers, and optionally the sensor's counts for the same frames as a run of PGMs.
 *
 * The picture is drawn onto the encoder's input surface from the live view itself, so
 * the video has what the user sees - palette, markers, readings - and nothing the view
 * would not have drawn. Timestamps come from the moment each frame is posted, so the
 * video plays back at the pace it was taken at, whatever the camera's frame rate did.
 * Everything goes to the app's cache first and is copied to the media store when
 * recording ends, so a failure halfway loses a video, not a gallery entry.
 */
class VideoRecorder(
    private val video: File,
    val width: Int,
    val height: Int,
    private val counts: File? = null,
) {

    private val codec: MediaCodec
    private val surface: Surface
    private val muxer = MediaMuxer(video.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
    private val countsOut = counts?.let { BufferedOutputStream(it.outputStream(), 64 * 1024) }
    private val drain: Thread

    @Volatile
    private var failure: Exception? = null

    var frames = 0
        private set

    private val startedAt = System.nanoTime()

    init {
        val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, width, height).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
            // A thermal picture is mostly flat colour; this is generous for it.
            setInteger(MediaFormat.KEY_BIT_RATE, (width * height * BITS_PER_PIXEL).toInt())
            setInteger(MediaFormat.KEY_FRAME_RATE, FRAME_RATE)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
        }
        codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
        codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        surface = codec.createInputSurface()
        codec.start()
        drain = Thread({ drainLoop() }, "video-drain").apply { isDaemon = true; start() }
    }

    val elapsedMillis: Long get() = (System.nanoTime() - startedAt) / 1_000_000L

    val elapsedSeconds: Int get() = (elapsedMillis / 1000).toInt()

    /** Draws one frame with [draw], which gets a canvas of this video's size. */
    fun frame(draw: (Canvas) -> Unit) {
        if (failure != null) return
        val canvas = surface.lockHardwareCanvas()
        try {
            draw(canvas)
        } finally {
            surface.unlockCanvasAndPost(canvas)
        }
        frames++
    }

    /** One frame's counts, as a PGM after the last, with its time in the header. */
    fun frameCounts(raw: ByteArray) {
        val out = countsOut ?: return
        try {
            out.write(raw)
        } catch (e: java.io.IOException) {
            failure = e
        }
    }

    /** Ends the video and returns the first failure on the way, or null. */
    fun finish(): Exception? {
        try {
            codec.signalEndOfInputStream()
            drain.join(5000)
        } catch (e: Exception) {
            failure = failure ?: e
        }
        runCatching { countsOut?.close() }
        runCatching { surface.release() }
        runCatching { codec.stop() }
        runCatching { codec.release() }
        runCatching { if (muxerStarted) muxer.stop() }
        runCatching { muxer.release() }
        if (frames == 0) failure = failure ?: IllegalStateException("no frames")
        return failure
    }

    private var track = -1
    private var muxerStarted = false

    private fun drainLoop() {
        val info = MediaCodec.BufferInfo()
        try {
            while (true) {
                val index = codec.dequeueOutputBuffer(info, 10_000)
                when {
                    index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        track = muxer.addTrack(codec.outputFormat)
                        muxer.start()
                        muxerStarted = true
                    }
                    index >= 0 -> {
                        val buffer = codec.getOutputBuffer(index)
                        val config = info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0
                        if (buffer != null && info.size > 0 && !config && muxerStarted) {
                            buffer.position(info.offset)
                            buffer.limit(info.offset + info.size)
                            muxer.writeSampleData(track, buffer, info)
                        }
                        codec.releaseOutputBuffer(index, false)
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return
                    }
                }
            }
        } catch (e: Exception) {
            failure = e
        }
    }

    private companion object {
        const val FRAME_RATE = 9
        const val BITS_PER_PIXEL = 4.0
    }
}
