package com.mahmoudkokeh.kokremote.lan

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.SystemClock
import java.io.EOFException
import kotlin.math.max
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import okio.BufferedSource

internal data class LanMonitor(val id: String, val x: Int, val y: Int, val width: Int, val height: Int)
internal data class LanProfile(val width: Int, val height: Int, val quality: Int) {
    init { require(width in 64..1920 && height in 64..1080 && quality in 1..100) }
}

internal data class StreamStatus(val receivedFps: Float = 0f, val decodeMillis: Long = 0, val error: String? = null)

internal class LanFrames {
    private val mutableFrame = MutableStateFlow<Bitmap?>(null)
    val frame = mutableFrame.asStateFlow()
    private val mutableStatus = MutableStateFlow(StreamStatus())
    val status = mutableStatus.asStateFlow()
    private val frameLock = Any()
    @Volatile private var open = true

    fun clear() {
        synchronized(frameLock) {
            open = false
            mutableFrame.value = null
        }
    }

    suspend fun read(http: LanHttp, token: String, monitor: LanMonitor?, profile: LanProfile) {
        val query = if (monitor == null) mapOf("mode" to "cursor") else mapOf(
            "mode" to "monitor", "monitor" to monitor.id,
            "width" to profile.width.toString(), "height" to profile.height.toString(),
            "quality" to profile.quality.toString(),
        )
        try {
            http.stream(token, query) { response ->
                val media = response.body.contentType()
                if (media?.type != "multipart" || media.subtype != "x-mixed-replace" ||
                    media.parameter("boundary") != "kokremote-frame") throw LanFailure("invalid_stream")
                val source = response.body.source()
                var interval = SystemClock.elapsedRealtime()
                var frames = 0
                while (open) {
                    val jpeg = readFrame(source) ?: break
                    val start = SystemClock.elapsedRealtime()
                    val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size, options)
                    val width = options.outWidth
                    val height = options.outHeight
                    if (options.outMimeType != "image/jpeg" || width !in 1..4096 || height !in 1..4096 ||
                        width.toLong() * height > 8_388_608) throw LanFailure("invalid_frame")
                    val decoded = BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size, BitmapFactory.Options().apply {
                        inSampleSize = if (width.toLong() * height > 2_500_000) 2 else 1
                    }) ?: throw LanFailure("invalid_frame")
                    synchronized(frameLock) {
                        if (open) mutableFrame.value = decoded
                    }
                    frames++
                    val now = SystemClock.elapsedRealtime()
                    if (now - interval >= 1_000) {
                        mutableStatus.value = StreamStatus(frames * 1_000f / max(1L, now - interval), now - start)
                        interval = now
                        frames = 0
                    }
                }
            }
            if (open) throw LanFailure("stream_ended")
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: LanFailure) {
            mutableStatus.value = StreamStatus(error = when {
                error.status == 429 -> "viewer_slots"
                error.status == 409 && error.code == "http_error" -> "already_viewing"
                error.status == 401 && error.code == "http_error" -> "invalid_session"
                else -> error.code
            })
            throw error
        } catch (error: Exception) {
            mutableStatus.value = StreamStatus(error = "stream_interrupted")
            throw LanFailure("stream_interrupted")
        } finally {
            clear()
        }
    }

    private fun readFrame(source: BufferedSource): ByteArray? {
        val boundary = try { source.readUtf8LineStrict(96) } catch (error: EOFException) {
            if (source.exhausted()) return null
            throw error
        }
        if (boundary == "--kokremote-frame--") return null
        if (boundary != "--kokremote-frame") throw LanFailure("invalid_stream")
        var length: Long? = null
        var jpeg = false
        var complete = false
        for (index in 0 until 16) {
            val header = source.readUtf8LineStrict(1024)
            if (header.isEmpty()) {
                complete = true
                break
            }
            val colon = header.indexOf(':')
            if (colon < 1) throw LanFailure("invalid_stream")
            val value = header.substring(colon + 1).trim()
            when (header.substring(0, colon).lowercase(java.util.Locale.ROOT)) {
                "content-type" -> {
                    if (jpeg || !value.equals("image/jpeg", true)) throw LanFailure("invalid_stream")
                    jpeg = true
                }
                "content-length" -> {
                    if (length != null) throw LanFailure("invalid_stream")
                    length = value.toLongOrNull()?.takeIf { it in 1L..(8L * 1024 * 1024) }
                        ?: throw LanFailure("invalid_stream")
                }
            }
        }
        if (!complete || !jpeg || length == null) throw LanFailure("invalid_stream")
        val bytes = source.readByteArray(length)
        if (source.readByte() != 13.toByte() || source.readByte() != 10.toByte()) throw LanFailure("invalid_stream")
        return bytes
    }
}
