package com.pulse.video.recorder

import android.net.Uri
import androidx.media3.datasource.DataSpec
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.rtmp.RtmpDataSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.BufferedInputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URL
import kotlin.coroutines.coroutineContext

interface StreamRecorder {
    suspend fun run(out: OutputStream)
}

/** HLS：拉取 m3u8 清单并按顺序追加 TS 分片（支持 EXT-X-MAP 的 fMP4 初始化段） */
class HlsRecorder(
    private val url: String,
    private val client: OkHttpClient
) : StreamRecorder {
    private val seen = HashSet<String>()

    override suspend fun run(out: OutputStream) = withContext(Dispatchers.IO) {
        var mapUri: String? = null
        while (coroutineContext.isActive) {
            try {
                val master = fetch(url) ?: throw IOException("m3u8 清单获取失败")
                var listUrl = url
                if (master.contains("#EXT-X-STREAM-INF")) {
                    val line = master.lineSequence().firstOrNull { it.startsWith("http") || (!it.startsWith("#") && it.contains("m3u8")) }
                        ?: throw IOException("主清单无可用子流")
                    listUrl = resolve(url, line.trim())
                }
                val playlist = fetch(listUrl) ?: throw IOException("媒体清单获取失败")
                var targetSec = 4L
                playlist.lineSequence().forEach { line ->
                    if (line.startsWith("#EXT-X-TARGETDURATION:")) {
                        targetSec = line.substringAfter(':').trim().toLongOrNull() ?: 4L
                    }
                }
                val extMap = playlist.lineSequence().firstOrNull { it.startsWith("#EXT-X-MAP:") }
                    ?.substringAfter("URI=\"")?.substringBefore('"')
                if (extMap != null) {
                    val abs = resolve(listUrl, extMap)
                    if (abs != mapUri) {
                        download(abs, out)
                        mapUri = abs
                    }
                }
                var expectSegment = false
                playlist.lineSequence().forEach { raw ->
                    val line = raw.trim()
                    if (line.startsWith("#EXTINF")) {
                        expectSegment = true
                    } else if (expectSegment && line.isNotEmpty() && !line.startsWith("#")) {
                        expectSegment = false
                        val segUrl = resolve(listUrl, line)
                        if (seen.add(segUrl)) download(segUrl, out)
                    }
                }
                delay((targetSec.coerceIn(1, 10) * 500))
            } catch (e: IOException) {
                delay(1500)
            }
        }
    }

    private fun fetch(u: String): String? =
        client.newCall(Request.Builder().url(u).get().build()).execute().use { r ->
            if (!r.isSuccessful) null else r.body?.string()
        }

    private fun download(u: String, out: OutputStream) {
        client.newCall(Request.Builder().url(u).get().build()).execute().use { r ->
            if (!r.isSuccessful) return
            val body = r.body ?: return
            val buf = ByteArray(32 * 1024)
            body.byteStream().use { input ->
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    out.write(buf, 0, n)
                }
            }
            out.flush()
        }
    }

    private fun resolve(base: String, ref: String): String =
        runCatching { URL(URL(base), ref).toString() }.getOrDefault(ref)
}

/** RTMP：复用 Media3 官方 librtmp 数据源，直接把 FLV 字节流写入文件 */
@OptIn(UnstableApi::class)
class RtmpRecorder(private val url: String) : StreamRecorder {
    override suspend fun run(out: OutputStream) = withContext(Dispatchers.IO) {
        while (coroutineContext.isActive) {
            val source = RtmpDataSource()
            try {
                source.open(DataSpec(Uri.parse(url)))
                val buf = ByteArray(64 * 1024)
                while (coroutineContext.isActive) {
                    val n = source.read(buf, 0, buf.size)
                    if (n <= 0) break
                    out.write(buf, 0, n)
                }
                out.flush()
            } catch (_: Exception) {
                // 断线重连，指数退避
            } finally {
                runCatching { source.close() }
            }
            delay(1500)
        }
    }
}

/** RTSP：TCP interleaved 拉流，解 RTP 包后由 TsMuxer 写 TS 文件（H.264 + AAC） */
class RtspRecorder(private val url: String) : StreamRecorder {
    private var videoChannel = -1
    private var audioChannel = -1
    private var audioRate = 48000

    override suspend fun run(out: OutputStream) = withContext(Dispatchers.IO) {
        val uri = Uri.parse(url)
        val host = uri.host ?: return@withContext
        val port = if (uri.port > 0) uri.port else 554
        while (coroutineContext.isActive) {
            try {
                Socket().use { sock ->
                    sock.connect(InetSocketAddress(host, port), 5000)
                    sock.soTimeout = 15000
                    val input = BufferedInputStream(sock.getInputStream())
                    val output = sock.getOutputStream()
                    var cseq = 1
                    fun send(method: String, target: String = "*", headers: Map<String, String> = emptyMap()): String {
                        val sb = StringBuilder("$method $target RTSP/1.0\r\nCSeq: ${cseq++}\r\n")
                        headers.forEach { (k, v) -> sb.append("$k: $v\r\n") }
                        sb.append("\r\n")
                        output.write(sb.toString().toByteArray(Charsets.US_ASCII))
                        output.flush()
                        val resp = StringBuilder()
                        while (true) {
                            val line = readLine(input) ?: break
                            resp.append(line).append('\n')
                            if (line.isEmpty()) {
                                val len = resp.lines().firstOrNull { it.startsWith("Content-Length:", true) }
                                    ?.substringAfter(':')?.trim()?.toIntOrNull() ?: 0
                                if (len > 0) {
                                    val body = ByteArray(len)
                                    if (readFully(input, body)) resp.append(String(body, Charsets.US_ASCII))
                                }
                                break
                            }
                        }
                        return resp.toString()
                    }
                    val describe = send("DESCRIBE", url, mapOf("Accept" to "application/sdp"))
                    val sdp = describe.substringAfter("\n\n", "")
                    val videoPt = findPayloadType(sdp, "H264")
                    val audioPt = findPayloadType(sdp, "MP4A-LATM")
                    audioRate = findSampleRate(sdp, audioPt)
                    var session = ""
                    var trackId = 0
                    if (videoPt != null) {
                        videoChannel = trackId * 2
                        val r = send("SETUP", "$url/trackID=$trackId", mapOf(
                            "Transport" to "RTP/AVP/TCP;unicast;interleaved=$videoChannel-${videoChannel + 1}"
                        ))
                        session = r.header("Session")
                        trackId++
                    }
                    if (audioPt != null) {
                        audioChannel = trackId * 2
                        val r = send("SETUP", "$url/trackID=$trackId", mapOf(
                            "Transport" to "RTP/AVP/TCP;unicast;interleaved=$audioChannel-${audioChannel + 1}",
                            "Session" to session
                        ))
                        if (session.isEmpty()) session = r.header("Session")
                    }
                    send("PLAY", url, mapOf("Session" to session, "Range" to "npt=now-"))

                    val muxer = TsMuxer(out)
                    var fuData = ByteArray(0)
                    var fuKey = false
                    while (coroutineContext.isActive) {
                        val hdr = ByteArray(4)
                        if (!readFully(input, hdr)) break
                        if (hdr[0] != '$'.code.toByte()) continue
                        val ch = hdr[1].toInt() and 0xFF
                        val len = ((hdr[2].toInt() and 0xFF) shl 8) or (hdr[3].toInt() and 0xFF)
                        val frame = ByteArray(len)
                        if (!readFully(input, frame)) break
                        val rtp = stripRtp(frame) ?: continue
                        if (ch == videoChannel && rtp.payload.isNotEmpty()) {
                            val type = rtp.payload[0].toInt() and 0x1F
                            val key = type == 5 || (type == 28 && (rtp.payload.getOrNull(1)?.toInt()?.and(0x80) ?: 0) != 0)
                            val pts = rtp.timestamp and 0xFFFFFFFFL
                            when {
                                type in 1..23 -> muxer.writeH264(annexB(rtp.payload), pts, key)
                                type == 28 -> { // FU-A
                                    val ind = rtp.payload[1].toInt() and 0xFF
                                    val start = (ind and 0x80) != 0
                                    val end = (ind and 0x40) != 0
                                    val reconstructed = ((rtp.payload[0].toInt() and 0xE0) or (ind and 0x1F)).toByte()
                                    if (start) {
                                        fuData = byteArrayOf(reconstructed) + rtp.payload.copyOfRange(2, rtp.payload.size)
                                        fuKey = key
                                    } else {
                                        fuData += rtp.payload.copyOfRange(2, rtp.payload.size)
                                    }
                                    if (end && fuData.isNotEmpty()) {
                                        muxer.writeH264(annexB(fuData), pts, fuKey)
                                        fuData = ByteArray(0)
                                    }
                                }
                            }
                        } else if (ch == audioChannel && rtp.payload.isNotEmpty()) {
                            val pts = ((rtp.timestamp and 0xFFFFFFFFL) * 90000 / audioRate.coerceAtLeast(8000))
                            muxer.writeAdts(adts(rtp.payload), pts)
                        }
                    }
                    runCatching { send("TEARDOWN", url, mapOf("Session" to session)) }
                }
            } catch (_: Exception) {
                // 断线重连
            }
            delay(1500)
        }
    }

    private fun String.header(name: String): String =
        lines().firstOrNull { it.startsWith("$name:", true) }
            ?.substringAfter(':')?.substringBefore(';')?.trim() ?: ""

    private fun findPayloadType(sdp: String, codec: String): Int? {
        val rtpmap = Regex("""a=rtpmap:(\d+)\s+$codec""", RegexOption.IGNORE_CASE).find(sdp)
        return rtpmap?.groupValues?.getOrNull(1)?.toIntOrNull()
    }

    private fun findSampleRate(sdp: String, pt: Int?): Int {
        if (pt == null) return 48000
        return Regex("""a=rtpmap:$pt\s+\S+/(\d+)""").find(sdp)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 48000
    }

    private data class Rtp(val timestamp: Long, val payload: ByteArray)

    private fun stripRtp(frame: ByteArray): Rtp? {
        if (frame.size < 12) return null
        val v = (frame[0].toInt() ushr 6) and 0x03
        if (v != 2) return null
        val cc = frame[0].toInt() and 0x0F
        var offset = 12 + cc * 4
        if ((frame[1].toInt() and 0x10) != 0) {
            if (frame.size < offset + 2) return null
            val extLen = (((frame[offset].toInt() and 0xFF) shl 8) or (frame[offset + 1].toInt() and 0xFF)) * 4
            offset += 2 + extLen
        }
        if (offset >= frame.size) return null
        val ts = ((frame[4].toInt() and 0xFF) shl 24) or ((frame[5].toInt() and 0xFF) shl 16) or
            ((frame[6].toInt() and 0xFF) shl 8) or (frame[7].toInt() and 0xFF)
        return Rtp(ts.toLong() and 0xFFFFFFFFL, frame.copyOfRange(offset, frame.size))
    }

    private fun annexB(nal: ByteArray): ByteArray = byteArrayOf(0, 0, 0, 1) + nal

    private fun adts(raw: ByteArray): ByteArray {
        val len = raw.size + 7
        return byteArrayOf(
            0xFF.toByte(), 0xF1.toByte(), 0x4C.toByte(), 0x80.toByte(),
            ((len ushr 3) and 0xFF).toByte(),
            (((len and 0x07) shl 5) or 0x1F).toByte(), 0xFC.toByte()
        ) + raw
    }

    private fun readLine(input: InputStream): String? {
        val sb = StringBuilder()
        var b = -1
        while (input.read().also { b = it } >= 0) {
            if (b == 10) break
            if (b != 13) sb.append(b.toChar())
        }
        return if (sb.isEmpty() && b < 0) null else sb.toString()
    }

    private fun readFully(input: InputStream, buf: ByteArray): Boolean {
        var off = 0
        while (off < buf.size) {
            val n = input.read(buf, off, buf.size - off)
            if (n < 0) return false
            off += n
        }
        return true
    }
}
