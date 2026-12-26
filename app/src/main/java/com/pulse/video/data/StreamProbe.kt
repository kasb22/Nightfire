package com.pulse.video.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.media.ImageReader
import android.os.Handler
import android.os.Looper
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.nio.ByteBuffer
import kotlin.coroutines.resume

/**
 * 用 ExoPlayer 真实播放能力判定直播流在线状态，并抓取首帧作为预览图。
 *
 * 判定口径与用户定义一致：
 * - 能渲染出画面 / 进入 READY 且播放器无错误 = 在线（主播暂停但连接保持仍算在线）；
 * - 播放器明确报错，或首次接入超时且之前也不在线 = 离线；
 * - 之前在线但本次仅缓冲超时（无报错，常见于主播暂停推流）= 维持在线，避免误判。
 */
object StreamProbe {

    data class Result(
        val online: Boolean,
        val timedOut: Boolean,
        val preview: Bitmap? = null
    )

    private val semaphore = Semaphore(2)

    @UnstableApi
    suspend fun check(
        context: Context,
        url: String,
        wasOnline: Boolean = false,
        timeoutMs: Long = 8000L
    ): Result = semaphore.withPermit {
        withContext(Dispatchers.Main) {
            suspendCancellableCoroutine { cont ->
                val handler = Handler(Looper.getMainLooper())
                var player: ExoPlayer? = null
                var reader: ImageReader? = null
                var done = false

                fun cleanup() {
                    handler.removeCallbacksAndMessages(null)
                    runCatching { player?.release() }
                    runCatching { reader?.close() }
                    player = null
                    reader = null
                }

                fun finish(result: Result) {
                    if (done) return
                    done = true
                    cleanup()
                    if (cont.isActive) cont.resume(result)
                }

                val r = runCatching {
                    ImageReader.newInstance(480, 270, PixelFormat.RGBA_8888, 3)
                }.getOrNull()
                reader = r
                val p = runCatching {
                    ExoPlayer.Builder(context.applicationContext).build()
                }.getOrNull()
                player = p

                if (p == null) {
                    finish(Result(online = wasOnline, timedOut = true))
                    return@suspendCancellableCoroutine
                }

                try {
                    p.volume = 0f
                    p.setVideoSurface(r?.surface)
                    p.addListener(object : Player.Listener {
                        override fun onPlayerError(error: PlaybackException) {
                            finish(Result(online = false, timedOut = false))
                        }

                        override fun onPlaybackStateChanged(state: Int) {
                            if (state == Player.STATE_READY && !done) {
                                handler.postDelayed({
                                    if (!done) {
                                        finish(Result(online = true, timedOut = false, preview = grabFrame(reader)))
                                    }
                                }, 900)
                            }
                        }
                    })
                    p.setMediaItem(MediaItem.fromUri(url))
                    p.playWhenReady = true
                    p.prepare()
                } catch (_: Exception) {
                    finish(Result(online = false, timedOut = false))
                    return@suspendCancellableCoroutine
                }

                handler.postDelayed({
                    // 超时无报错：之前在线则视为主播暂停，维持在线；新流判离线
                    finish(Result(online = wasOnline, timedOut = true))
                }, timeoutMs)

                cont.invokeOnCancellation {
                    done = true
                    cleanup()
                }
            }
        }
    }

    /** 从 ImageReader 提取最新一帧 Bitmap */
    private fun grabFrame(reader: ImageReader?): Bitmap? {
        if (reader == null) return null
        val image = runCatching { reader.acquireLatestImage() }.getOrNull() ?: return null
        return try {
            val w = image.width
            val h = image.height
            val plane = image.planes[0]
            val stride = plane.rowStride
            val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            if (stride == w * 4) {
                val buf = plane.buffer
                buf.rewind()
                val copy = ByteArray(buf.remaining())
                buf.get(copy)
                bmp.copyPixelsFromBuffer(ByteBuffer.wrap(copy))
            } else {
                val src = ByteArray(stride * h)
                plane.buffer.rewind()
                plane.buffer.get(src)
                val dst = IntArray(w * h)
                for (y in 0 until h) {
                    var off = y * stride
                    for (x in 0 until w) {
                        val rr = src[off].toInt() and 0xFF
                        val gg = src[off + 1].toInt() and 0xFF
                        val bb = src[off + 2].toInt() and 0xFF
                        val aa = src[off + 3].toInt() and 0xFF
                        dst[y * w + x] = (aa shl 24) or (rr shl 16) or (gg shl 8) or bb
                        off += 4
                    }
                }
                bmp.setPixels(dst, 0, w, 0, 0, w, h)
            }
            bmp
        } catch (_: Exception) {
            null
        } finally {
            runCatching { image.close() }
        }
    }
}
