package com.pulse.video.data

import android.net.Uri
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.util.Locale
import javax.net.ssl.SSLSocketFactory

/**
 * RTMP 直播间真实在线探测。
 * 仅 TCP 可连或仅握手成功不能代表主播正在推流（服务器在线 ≠ 直播间在线），
 * 因此这里走完整流程：握手 → connect → createStream → play，
 * 只有在短时间内收到 Play.Start 或真实音视频数据才判定为在线。
 */
object RtmpProbe {

    fun probe(url: String, timeoutMs: Int = 4500): Boolean {
        val uri = runCatching { Uri.parse(url) }.getOrNull() ?: return false
        val host = uri.host ?: return false
        val secure = uri.scheme?.lowercase(Locale.US) == "rtmps"
        val port = if (uri.port > 0) uri.port else if (secure) 443 else 1935
        val scheme = if (secure) "rtmps" else "rtmp"
        val segments = uri.pathSegments.filter { it.isNotBlank() }
        val app = segments.firstOrNull() ?: "live"
        val playPath = if (segments.size > 1) segments.drop(1).joinToString("/") else segments.firstOrNull() ?: "live"
        return runCatching {
            val sock = if (secure) SSLSocketFactory.getDefault().createSocket() else Socket()
            sock.use {
                sock.connect(InetSocketAddress(host, port), timeoutMs)
                sock.soTimeout = timeoutMs
                val out = sock.getOutputStream()
                val input = sock.getInputStream()

                // C0 + C1
                val c0c1 = ByteArray(1537)
                c0c1[0] = 3
                out.write(c0c1)
                out.flush()
                // S0 + S1 + S2
                if (!readFully(input, ByteArray(1537))) return@use false
                if (!readFully(input, ByteArray(1536))) return@use false
                // C2
                out.write(ByteArray(1536))
                out.flush()

                val reader = ChunkReader(input)
                // connect：成功响应为 ["_result", txn, { "code": "NetConnection.Connect.Success" }]
                sendCommand(out, 3, 0, amf0Connect(app, "$scheme://$host:$port/$app"))
                val connectOk = waitFor(reader) { vals ->
                    vals.firstOrNull() == "_result" &&
                        (hasText(vals, "NetConnection.Connect.Success") ||
                            hasText(vals, "NetConnection.Connect.Succeeded") ||
                            !vals.any { it is Map<*, *> })
                }
                if (connectOk != true) return@use false

                // createStream
                sendCommand(out, 3, 0, amf0CreateStream())
                var streamId: Int? = null
                val deadline = System.currentTimeMillis() + timeoutMs
                while (System.currentTimeMillis() < deadline) {
                    val msg = reader.readMessage() ?: break
                    if (msg.typeId != 20.toByte()) continue
                    val vals = amf0Decode(msg.data)
                    if (vals.firstOrNull() == "_error") return@use false
                    if (vals.firstOrNull() == "_result") {
                        // _result 参数为 ["_result", transactionId, null, streamId]，需取末尾的 streamId
                        streamId = vals.filterIsInstance<Double>().lastOrNull()?.toInt() ?: 1
                        break
                    }
                }
                if (streamId == null) return@use false

                // play
                sendCommand(out, 4, streamId, amf0Play(playPath))

                // 等待开播信号或真实媒体帧
                val playDeadline = System.currentTimeMillis() + timeoutMs.toLong()
                while (System.currentTimeMillis() < playDeadline) {
                    val msg = reader.readMessage() ?: return@use false
                    when (msg.typeId) {
                        8.toByte(), 9.toByte() -> return@use true // 音频 / 视频数据
                        20.toByte(), 18.toByte() -> {
                            val text = String(msg.data, Charsets.ISO_8859_1)
                            if (text.contains("NetStream.Play.Start") || text.contains("NetStream.Playing")) return@use true
                            // NetStream.Play.Reset 常见于 CDN 正常推流前的重置通知，不能判为离线
                            if (text.contains("NetStream.Play.Stop") || text.contains("NetStream.Play.UnpublishNotify") ||
                                text.contains("NetStream.Play.StreamNotFound") || text.contains("NetStream.Play.Failed")
                            ) return@use false
                        }
                    }
                }
                false
            }
        }.getOrDefault(false)
    }

    /** 递归查找 AMF0 解码结果（含嵌套 Object / ECMA Array）中的状态文本 */
    private fun hasText(value: Any?, needle: String): Boolean = when (value) {
        is String -> value.contains(needle, ignoreCase = true)
        is Map<*, *> -> value.values.any { hasText(it, needle) }
        is List<*> -> value.any { hasText(it, needle) }
        else -> false
    }

    private fun hasText(values: List<Any?>, needle: String): Boolean = values.any { hasText(it, needle) }

    private fun waitFor(reader: ChunkReader, predicate: (List<Any?>) -> Boolean): Boolean? {
        val deadline = System.currentTimeMillis() + 4500
        while (System.currentTimeMillis() < deadline) {
            val msg = reader.readMessage() ?: return false
            if (msg.typeId != 20.toByte()) continue
            val vals = amf0Decode(msg.data)
            if (vals.firstOrNull() == "_error") return false
            if (predicate(vals)) return true
        }
        return false
    }

    /** 按默认 128 字节 chunk size 发送一条 RTMP 消息，兼容所有服务器 */
    private fun sendCommand(out: OutputStream, csid: Int, streamId: Int, body: ByteArray) {
        val chunkSize = 128
        var offset = 0
        var first = true
        while (offset < body.size || first) {
            val len = minOf(chunkSize, body.size - offset)
            val basic = byteArrayOf((((0 shl 6) or (csid and 0x3F))).toByte())
            out.write(basic)
            if (first) {
                val header = ByteArray(11)
                header[0] = 0; header[1] = 0; header[2] = 0
                header[3] = ((body.size ushr 16) and 0xFF).toByte()
                header[4] = ((body.size ushr 8) and 0xFF).toByte()
                header[5] = (body.size and 0xFF).toByte()
                header[6] = 20 // AMF0 command
                header[7] = (streamId and 0xFF).toByte()
                header[8] = ((streamId ushr 8) and 0xFF).toByte()
                header[9] = ((streamId ushr 16) and 0xFF).toByte()
                header[10] = ((streamId ushr 24) and 0xFF).toByte()
                out.write(header)
                first = false
            }
            if (len > 0) {
                out.write(body, offset, len)
                offset += len
            }
        }
        out.flush()
    }

    private fun amf0Connect(app: String, tcUrl: String): ByteArray {
        val obj = linkedMapOf<String, Any?>(
            "app" to app,
            "flashVer" to "FMLE/3.0 (compatible; FMSc/1.0)",
            "tcUrl" to tcUrl,
            "fpad" to false,
            "capabilities" to 15.0,
            "audioCodecs" to 3191.0,
            "videoCodecs" to 252.0,
            "videoFunction" to 1.0
        )
        val bw = ByteArrayOutputStream()
        writeAmf0String(bw, "connect")
        writeAmf0Number(bw, 1.0)
        writeAmf0Object(bw, obj)
        return bw.toByteArray()
    }

    private fun amf0CreateStream(): ByteArray {
        val bw = ByteArrayOutputStream()
        writeAmf0String(bw, "createStream")
        writeAmf0Number(bw, 2.0)
        bw.write(0x05) // null
        return bw.toByteArray()
    }

    private fun amf0Play(playPath: String): ByteArray {
        val bw = ByteArrayOutputStream()
        writeAmf0String(bw, "play")
        writeAmf0Number(bw, 0.0)
        bw.write(0x05) // null command object
        writeAmf0String(bw, playPath)
        return bw.toByteArray()
    }

    private fun writeAmf0String(out: OutputStream, s: String) {
        val bytes = s.toByteArray(Charsets.UTF_8)
        out.write(0x02)
        out.write((bytes.size ushr 8) and 0xFF)
        out.write(bytes.size and 0xFF)
        out.write(bytes)
    }

    private fun writeAmf0Number(out: OutputStream, v: Double) {
        out.write(0x00)
        val bits = java.lang.Double.doubleToRawLongBits(v)
        for (i in 7 downTo 0) out.write(((bits ushr (i * 8)) and 0xFF).toInt())
    }

    private fun writeAmf0Object(out: OutputStream, map: Map<String, Any?>) {
        out.write(0x03)
        map.forEach { (k, v) ->
            writeAmf0String(out, k)
            when (v) {
                is String -> writeAmf0String(out, v)
                is Number -> writeAmf0Number(out, v.toDouble())
                is Boolean -> {
                    out.write(0x01); out.write(if (v) 1 else 0)
                }
                else -> out.write(0x05)
            }
        }
        out.write(0x00); out.write(0x00); out.write(0x09)
    }

    /** 极简 AMF0 解码：返回顶层命令与参数，用于识别 _result / NetConnection.Connect.Success 等 */
    private fun amf0Decode(data: ByteArray): List<Any?> {
        val out = mutableListOf<Any?>()
        var pos = 0
        fun u16(): Int {
            if (pos + 2 > data.size) throw IOException("amf0 eof")
            val v = ((data[pos].toInt() and 0xFF) shl 8) or (data[pos + 1].toInt() and 0xFF)
            pos += 2
            return v
        }
        fun parse(depth: Int): Any? {
            if (pos >= data.size || depth > 6) return null
            return when (data[pos++].toInt() and 0xFF) {
                0x00 -> {
                    if (pos + 8 > data.size) throw IOException("amf0 eof")
                    val bits = (0 until 8).fold(0L) { acc, _ -> (acc shl 8) or (data[pos++].toLong() and 0xFF) }
                    java.lang.Double.longBitsToDouble(bits)
                }
                0x01 -> {
                    if (pos >= data.size) throw IOException("amf0 eof")
                    data[pos++].toInt() != 0
                }
                0x02 -> {
                    val len = u16()
                    if (pos + len > data.size) throw IOException("amf0 eof")
                    val s = String(data, pos, len, Charsets.UTF_8)
                    pos += len
                    s
                }
                0x03 -> {
                    val map = linkedMapOf<String, Any?>()
                    while (true) {
                        val len = u16()
                        if (len == 0) {
                            if (pos + 3 <= data.size && data[pos] == 0x00.toByte() && data[pos + 1] == 0x00.toByte() && data[pos + 2] == 0x09.toByte()) pos += 3
                            break
                        }
                        if (pos + len > data.size) throw IOException("amf0 eof")
                        val key = String(data, pos, len, Charsets.UTF_8)
                        pos += len
                        map[key] = parse(depth + 1)
                    }
                    map
                }
                0x05 -> null
                0x08 -> { // ECMA array
                    pos += 4
                    val map = linkedMapOf<String, Any?>()
                    while (true) {
                        val len = u16()
                        if (len == 0) {
                            if (pos + 3 <= data.size && data[pos] == 0x00.toByte() && data[pos + 1] == 0x00.toByte() && data[pos + 2] == 0x09.toByte()) pos += 3
                            break
                        }
                        if (pos + len > data.size) throw IOException("amf0 eof")
                        val key = String(data, pos, len, Charsets.UTF_8)
                        pos += len
                        map[key] = parse(depth + 1)
                    }
                    map
                }
                0x09 -> { // object end
                    if (pos + 3 <= data.size) pos += 3
                    null
                }
                0x0A -> { // strict array
                    if (pos + 4 > data.size) throw IOException("amf0 eof")
                    val count = ((data[pos].toInt() and 0xFF) shl 24) or ((data[pos + 1].toInt() and 0xFF) shl 16) or
                        ((data[pos + 2].toInt() and 0xFF) shl 8) or (data[pos + 3].toInt() and 0xFF)
                    pos += 4
                    val list = mutableListOf<Any?>()
                    repeat(count.coerceAtMost(64)) { list.add(parse(depth + 1)) }
                    list
                }
                0x0B -> { // long string
                    if (pos + 4 > data.size) throw IOException("amf0 eof")
                    val len = ((data[pos].toInt() and 0xFF) shl 24) or ((data[pos + 1].toInt() and 0xFF) shl 16) or
                        ((data[pos + 2].toInt() and 0xFF) shl 8) or (data[pos + 3].toInt() and 0xFF)
                    pos += 4
                    if (pos + len > data.size) throw IOException("amf0 eof")
                    val s = String(data, pos, len, Charsets.UTF_8)
                    pos += len
                    s
                }
                else -> return null
            }
        }
        try {
            while (pos < data.size && out.size < 16) out.add(parse(0))
        } catch (_: IOException) {
            // 已读到的部分仍可用于命令匹配
        }
        return out
    }

    private class ChunkState(
        var length: Int = 0,
        var typeId: Byte = 0,
        var timestamp: Long = 0,
        var streamId: Int = 0
    )

    private data class Message(val typeId: Byte, val data: ByteArray)

    private class ChunkReader(private val input: InputStream) {
        private val states = HashMap<Int, ChunkState>()
        private var chunkSize = 128
        private var lastCsid = -1
        private var lastState: ChunkState? = null

        fun readMessage(): Message? {
            val b0 = readByte() ?: return null
            val fmt = (b0.toInt() ushr 6) and 0x03
            var csid = b0.toInt() and 0x3F
            if (csid == 0) csid = 64 + (readByte()?.toInt() ?: return null)
            else if (csid == 1) {
                val lo = readByte()?.toInt() ?: return null
                val hi = readByte()?.toInt() ?: return null
                csid = 64 + lo + (hi shl 8)
            }
            lastCsid = csid
            val st = states.getOrPut(csid) { ChunkState() }
            val state = st
            when (fmt) {
                0 -> {
                    val ts = readU24()
                    state.length = readU24()
                    state.typeId = (readByte() ?: return null)
                    val s0 = readByte() ?: return null
                    val s1 = readByte() ?: return null
                    val s2 = readByte() ?: return null
                    val s3 = readByte() ?: return null
                    state.streamId = (s0.toInt() and 0xFF) or ((s1.toInt() and 0xFF) shl 8) or
                        ((s2.toInt() and 0xFF) shl 16) or ((s3.toInt() and 0xFF) shl 24)
                    state.timestamp = ts.toLong()
                    if (ts == 0xFFFFFF) state.timestamp = readU32()
                }
                1 -> {
                    val delta = readU24()
                    state.length = readU24()
                    state.typeId = readByte() ?: return null
                    state.timestamp += if (delta == 0xFFFFFF) readU32() else delta.toLong()
                }
                2 -> {
                    val delta = readU24()
                    state.timestamp += if (delta == 0xFFFFFF) readU32() else delta.toLong()
                }
                3 -> {
                    if (lastState == null || lastState != state) {
                        if (state.length <= 0) return null
                    }
                }
            }
            lastState = state
            val len = state.length
            if (len <= 0 || len > 8 * 1024 * 1024) return null
            val payload = ByteArray(len)
            var off = 0
            while (off < len) {
                val n = minOf(chunkSize, len - off)
                if (!readFully(input, payload, off, n)) return null
                off += n
                if (off < len) {
                    // 后续 chunk：fmt=3 + 同一 csid
                    val next = readByte() ?: return null
                    if (((next.toInt() ushr 6) and 0x03) != 3) return null
                    var nextCsid = next.toInt() and 0x3F
                    if (nextCsid == 0) nextCsid = 64 + (readByte()?.toInt() ?: return null)
                    else if (nextCsid == 1) {
                        val lo = readByte()?.toInt() ?: return null
                        val hi = readByte()?.toInt() ?: return null
                        nextCsid = 64 + lo + (hi shl 8)
                    }
                    if (nextCsid != csid) return null
                }
            }
            if (state.typeId == 1.toByte() && len >= 4) {
                chunkSize = ((payload[0].toInt() and 0xFF) shl 24) or ((payload[1].toInt() and 0xFF) shl 16) or
                    ((payload[2].toInt() and 0xFF) shl 8) or (payload[3].toInt() and 0xFF)
                if (chunkSize < 1 || chunkSize > 1024 * 1024) chunkSize = 128
                return readMessage()
            }
            return Message(state.typeId, payload)
        }

        private fun readByte(): Byte? {
            val b = input.read()
            return if (b < 0) null else b.toByte()
        }

        private fun readU24(): Int {
            val b0 = readByte() ?: throw IOException("eof")
            val b1 = readByte() ?: throw IOException("eof")
            val b2 = readByte() ?: throw IOException("eof")
            return (b0.toInt() and 0xFF) or ((b1.toInt() and 0xFF) shl 8) or ((b2.toInt() and 0xFF) shl 16)
        }

        private fun readU32(): Long {
            var v = 0L
            repeat(4) { v = (v shl 8) or (readByte()?.toLong()?.and(0xFFL) ?: throw IOException("eof")) }
            return v
        }
    }

    private fun readFully(input: InputStream, buf: ByteArray, off: Int = 0, len: Int = buf.size): Boolean {
        var pos = off
        while (pos < off + len) {
            val n = input.read(buf, pos, off + len - pos)
            if (n < 0) return false
            pos += n
        }
        return true
    }
}
