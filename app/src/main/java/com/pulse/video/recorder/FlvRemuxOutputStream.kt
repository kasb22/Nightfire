package com.pulse.video.recorder

import android.content.Context
import android.media.MediaCodec
import android.media.MediaFormat
import android.media.MediaMuxer
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.nio.ByteBuffer
import kotlin.math.max

/**
 * 流式 FLV → MP4 / TS 转封装输出流。
 * RTMP 拉到的是 FLV 字节流，用户选择 MP4 或 TS 时，在这里边收边解析 FLV tag：
 * - MP4：H.264 / AAC 裸帧交给系统 MediaMuxer（MUXER_OUTPUT_MPEG_4）重新封装；
 * - TS：AVCC 转 Annex-B、AAC 加 ADTS 头后交给 [TsMuxer] 写 MPEG-TS。
 * 全程不重编码；close() 时收尾并写入用户选定的保存目录输出流。
 */
class FlvRemuxOutputStream(
    context: Context,
    private val target: OutputStream,
    private val format: String
) : OutputStream() {

    private val tsMode = format == "ts"
    private val tempFile: File? =
        if (tsMode) null else File(context.cacheDir, "nf_remux_${System.nanoTime()}.$format")
    private val muxer: MediaMuxer? =
        if (tsMode) null else MediaMuxer(tempFile!!.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
    private val tsMuxer: TsMuxer? = if (tsMode) TsMuxer(target) else null

    private val pending = ByteArrayOutputStream()
    private var headerSkipped = false
    private var started = false
    private var closed = false
    private var videoTrack = -1
    private var audioTrack = -1
    private var videoCsd: ByteArray? = null
    private var audioCsd: ByteArray? = null
    private var sampleRate = 44100
    private var channels = 2
    private var videoPts = 0L
    private var audioPts = 0L
    private var lastTsVideoMs = -1L
    private var lastTsAudioMs = -1L
    private var spsPpsAnnexB: ByteArray? = null
    private val firstDataAt = System.currentTimeMillis()

    override fun write(b: Int) {
        pending.write(b)
        drain()
    }

    override fun write(b: ByteArray, off: Int, len: Int) {
        pending.write(b, off, len)
        drain()
    }

    override fun flush() {
        target.flush()
    }

    override fun close() {
        if (closed) return
        closed = true
        drain()
        if (tsMode) {
            runCatching { target.flush() }
            runCatching { target.close() }
            return
        }
        runCatching {
            muxer?.let { m ->
                if (started) m.stop()
                m.release()
            }
            val f = tempFile
            if (f != null && f.length() > 0) {
                f.inputStream().use { input -> input.copyTo(target) }
            }
        }.also {
            target.flush()
            target.close()
            runCatching { tempFile?.delete() }
        }
    }

    private fun drain() {
        if (closed) return
        val bytes = pending.toByteArray()
        pending.reset()
        var pos = 0
        if (!headerSkipped) {
            if (bytes.size < 9) {
                pending.write(bytes)
                return
            }
            if (bytes[0] != 'F'.code.toByte() || bytes[1] != 'L'.code.toByte() || bytes[2] != 'V'.code.toByte()) {
                throw IOException("不是有效的 FLV 流")
            }
            pos = bytes[5].toInt() and 0xFF
            if (pos < 9) pos = 9
            headerSkipped = true
        }
        while (pos + 11 <= bytes.size) {
            val dataSize = ((bytes[pos + 5].toInt() and 0xFF) shl 16) or ((bytes[pos + 6].toInt() and 0xFF) shl 8) or
                (bytes[pos + 7].toInt() and 0xFF)
            val total = 11 + dataSize + 4
            if (pos + total > bytes.size) break
            val tagType = bytes[pos + 4].toInt() and 0xFF
            val ts = ((bytes[pos + 8].toInt() and 0xFF) shl 16) or ((bytes[pos + 9].toInt() and 0xFF) shl 8) or
                (bytes[pos + 10].toInt() and 0xFF)
            val tsExt = bytes[pos + 11].toInt() and 0xFF
            val tsMs = (tsExt.toLong() shl 24) or ts.toLong()
            val data = bytes.copyOfRange(pos + 15, pos + 15 + dataSize)
            pos += total
            when (tagType) {
                8 -> handleAudio(data, tsMs)
                9 -> handleVideo(data, tsMs)
            }
        }
        if (pos < bytes.size) pending.write(bytes, pos, bytes.size - pos)
    }

    private fun ensureStarted() {
        if (started) return
        val v = videoCsd
        val a = audioCsd
        val timeout = System.currentTimeMillis() - firstDataAt > 1800
        if (v == null && a == null) return
        if (!timeout && !(v != null && a != null)) return

        val m = muxer ?: return
        if (v != null) {
            val vf = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, 1280, 720)
            vf.setByteBuffer("csd-0", ByteBuffer.wrap(v))
            videoTrack = m.addTrack(vf)
        }
        if (a != null) {
            val af = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, sampleRate, channels)
            af.setByteBuffer("csd-0", ByteBuffer.wrap(a))
            audioTrack = m.addTrack(af)
        }
        m.start()
        started = true
    }

    private fun handleVideo(data: ByteArray, tsMs: Long) {
        if (data.size < 5) return
        val frameType = (data[0].toInt() ushr 4) and 0x0F
        val codec = data[0].toInt() and 0x0F
        if (codec != 7) return
        val pktType = data[1].toInt() and 0xFF
        val cts = ((data[2].toInt() and 0xFF) shl 16) or ((data[3].toInt() and 0xFF) shl 8) or (data[4].toInt() and 0xFF)
        val payload = data.copyOfRange(5, data.size)
        if (pktType == 0) {
            videoCsd = payload
            spsPpsAnnexB = parseAvcConfig(payload)
            if (tsMode) return
            ensureStarted()
            return
        }
        if (pktType != 1 || payload.isEmpty()) return

        if (tsMode) {
            val ts = tsMuxer ?: return
            val key = frameType == 1
            val annexB = avccToAnnexB(payload, key)
            if (annexB.isEmpty()) return
            val mediaMs = max(tsMs + cts, lastTsVideoMs + 1)
            lastTsVideoMs = mediaMs
            ts.writeH264(annexB, mediaMs * 90L, key)
            return
        }

        ensureStarted()
        if (!started || videoTrack < 0) return
        val ptsUs = max(tsMs + cts, videoPts + 1) * 1000L
        videoPts = ptsUs / 1000L
        val flags = if (frameType == 1) MediaCodec.BUFFER_FLAG_KEY_FRAME else 0
        val info = MediaCodec.BufferInfo().apply { set(0, payload.size, ptsUs, flags) }
        runCatching { muxer?.writeSampleData(videoTrack, ByteBuffer.wrap(payload), info) }
    }

    private fun handleAudio(data: ByteArray, tsMs: Long) {
        if (data.size < 2) return
        val soundFormat = (data[0].toInt() ushr 4) and 0x0F
        if (soundFormat != 10) return
        val pktType = data[1].toInt() and 0xFF
        val payload = data.copyOfRange(2, data.size)
        if (pktType == 0) {
            audioCsd = payload
            if (payload.isNotEmpty()) {
                val idx = (payload[0].toInt() ushr 3) and 0x0F
                val rates = intArrayOf(96000, 88200, 64000, 48000, 44100, 32000, 24000, 22050, 16000, 12000, 11025, 8000, 7350)
                if (idx in rates.indices) sampleRate = rates[idx]
                channels = ((payload[0].toInt() and 0x07) shl 1) or ((payload[1].toInt() ushr 7) and 1)
                if (channels < 1) channels = 2
            }
            if (tsMode) return
            ensureStarted()
            return
        }
        if (pktType != 1 || payload.isEmpty()) return

        if (tsMode) {
            val ts = tsMuxer ?: return
            val adts = buildAdts(payload)
            val mediaMs = max(tsMs, lastTsAudioMs + 1)
            lastTsAudioMs = mediaMs
            ts.writeAdts(adts, mediaMs * 90L)
            return
        }

        ensureStarted()
        if (!started || audioTrack < 0) return
        val ptsUs = max(tsMs, audioPts + 1) * 1000L
        audioPts = ptsUs / 1000L
        val info = MediaCodec.BufferInfo().apply { set(0, payload.size, ptsUs, 0) }
        runCatching { muxer?.writeSampleData(audioTrack, ByteBuffer.wrap(payload), info) }
    }

    /** 解析 AVCDecoderConfigurationRecord，提取 SPS/PPS 拼成 Annex-B（带 4 字节起始码） */
    private fun parseAvcConfig(csd: ByteArray): ByteArray? {
        if (csd.size < 7) return null
        val out = ByteArrayOutputStream()
        var p = 5
        val numSps = csd[p++].toInt() and 0x1F
        repeat(numSps) {
            if (p + 2 > csd.size) return out.toByteArray().takeIf { it.isNotEmpty() }
            val len = ((csd[p].toInt() and 0xFF) shl 8) or (csd[p + 1].toInt() and 0xFF)
            p += 2
            if (len <= 0 || p + len > csd.size) return out.toByteArray().takeIf { it.isNotEmpty() }
            out.write(byteArrayOf(0, 0, 0, 1))
            out.write(csd, p, len)
            p += len
        }
        if (p < csd.size) {
            val numPps = csd[p++].toInt() and 0xFF
            repeat(numPps) {
                if (p + 2 > csd.size) return out.toByteArray().takeIf { it.isNotEmpty() }
                val len = ((csd[p].toInt() and 0xFF) shl 8) or (csd[p + 1].toInt() and 0xFF)
                p += 2
                if (len <= 0 || p + len > csd.size) return out.toByteArray().takeIf { it.isNotEmpty() }
                out.write(byteArrayOf(0, 0, 0, 1))
                out.write(csd, p, len)
                p += len
            }
        }
        return out.toByteArray().takeIf { it.isNotEmpty() }
    }

    /** FLV 的 AVCC 长度前缀 NALU 转 Annex-B 起始码；关键帧前补 SPS/PPS */
    private fun avccToAnnexB(payload: ByteArray, keyFrame: Boolean): ByteArray {
        val out = ByteArrayOutputStream()
        if (keyFrame) spsPpsAnnexB?.let { out.write(it) }
        var i = 0
        var count = 0
        while (i + 4 <= payload.size) {
            val len = ((payload[i].toInt() and 0xFF) shl 24) or ((payload[i + 1].toInt() and 0xFF) shl 16) or
                ((payload[i + 2].toInt() and 0xFF) shl 8) or (payload[i + 3].toInt() and 0xFF)
            i += 4
            if (len <= 0 || i + len > payload.size) break
            out.write(byteArrayOf(0, 0, 0, 1))
            out.write(payload, i, len)
            i += len
            count++
        }
        return if (count > 0) out.toByteArray() else ByteArray(0)
    }

    /** 给裸 AAC 帧加 7 字节 ADTS 头（MPEG-4 AAC-LC） */
    private fun buildAdts(payload: ByteArray): ByteArray {
        val rates = intArrayOf(96000, 88200, 64000, 48000, 44100, 32000, 24000, 22050, 16000, 12000, 11025, 8000, 7350)
        var sfIdx = 4
        for (i in rates.indices) if (rates[i] == sampleRate) { sfIdx = i; break }
        val ch = channels.coerceIn(1, 7)
        val frameLen = payload.size + 7
        val h = ByteArray(7)
        h[0] = 0xFF.toByte()
        h[1] = 0xF1.toByte()
        h[2] = ((1 shl 6) or ((sfIdx and 0x0F) shl 2) or ((ch ushr 2) and 1)).toByte()
        h[3] = (((ch and 3) shl 6) or ((frameLen ushr 11) and 3)).toByte()
        h[4] = ((frameLen ushr 3) and 0xFF).toByte()
        h[5] = (((frameLen and 7) shl 5) or 0x1F).toByte()
        h[6] = 0xFC.toByte()
        val out = ByteArray(frameLen)
        System.arraycopy(h, 0, out, 0, 7)
        System.arraycopy(payload, 0, out, 7, payload.size)
        return out
    }
}
