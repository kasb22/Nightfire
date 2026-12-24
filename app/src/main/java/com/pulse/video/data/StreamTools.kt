package com.pulse.video.data

import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Socket
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit

object StreamTools {

    private val URL_REGEX = Regex(
        """(?:https?://[^\s"'<>，,;；)）\]】]*(?:\.m3u8|format=m3u8)[^\s"'<>，,;；)）\]】]*|rtmps?://[^\s"'<>，,;；)）\]】]+|rtsps?://[^\s"'<>，,;；)）\]】]+)""",
        RegexOption.IGNORE_CASE
    )

    fun parseUrls(text: String): List<String> =
        URL_REGEX.findAll(text).map { it.value.trim() }.toList().distinct()

    fun detectProtocol(url: String): String {
        val lower = url.lowercase(Locale.US)
        return when {
            lower.startsWith("rtmp://") || lower.startsWith("rtmps://") -> "RTMP"
            lower.startsWith("rtsp://") || lower.startsWith("rtsps://") -> "RTSP"
            (lower.startsWith("http://") || lower.startsWith("https://")) &&
                (lower.contains(".m3u8") || lower.contains("format=m3u8")) -> "HLS"
            else -> "UNKNOWN"
        }
    }

    /** 从流地址自动提取房间号：优先 room_12345 / live/xxx / 纯数字段，最后回退到 host:port */
    fun extractRoom(url: String): String {
        val uri = runCatching { Uri.parse(url) }.getOrNull()
        val patterns = listOf(
            Regex("""room[_\-=]?(\d+)""", RegexOption.IGNORE_CASE),
            Regex("""/live/([^/?#]+)""", RegexOption.IGNORE_CASE),
            Regex("""/(\d{4,})(?=[/?#]|$)""")
        )
        for (p in patterns) {
            p.find(url)?.groupValues?.getOrNull(1)?.let { if (it.isNotBlank()) return it }
        }
        val segments = uri?.pathSegments?.filter { it.isNotBlank() } ?: emptyList()
        if (segments.isNotEmpty()) {
            val last = segments.last().substringBefore(".").substringBefore("_")
            if (last.isNotBlank()) return last
        }
        val host = uri?.host ?: return "room"
        val port = uri.port
        return if (port > 0) "$host:$port" else host
    }

    fun timestamp(): String = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())

    fun buildFileName(room: String, fmt: String): String = "${room}_${timestamp()}.$fmt"

    /** 在线探测：HLS 请求清单、RTMP 做握手、RTSP 发 OPTIONS */
    suspend fun probeOnline(url: String, protocol: String): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            val uri = Uri.parse(url)
            val host = uri.host ?: return@withContext false
            when (protocol) {
                "HLS" -> {
                    val client = OkHttpClient.Builder()
                        .callTimeout(4, TimeUnit.SECONDS)
                        .connectTimeout(3, TimeUnit.SECONDS)
                        .build()
                    val req = Request.Builder().url(url).get().build()
                    client.newCall(req).execute().use { resp -> resp.code in 200..399 }
                }
                "RTMP" -> {
                    val port = if (uri.port > 0) uri.port else 1935
                    Socket().use { sock ->
                        sock.connect(InetSocketAddress(host, port), 2500)
                        sock.soTimeout = 2500
                        // C0 + C1：版本 3 + 1536 字节随机/零填充
                        val c0c1 = ByteArray(1537)
                        c0c1[0] = 3
                        sock.getOutputStream().write(c0c1)
                        sock.getOutputStream().flush()
                        // S0 + S1
                        val s0s1 = ByteArray(1537)
                        val input = sock.getInputStream()
                        var read = 0
                        while (read < s0s1.size) {
                            val n = input.read(s0s1, read, s0s1.size - read)
                            if (n < 0) break
                            read += n
                        }
                        read == s0s1.size && s0s1[0] == 3.toByte()
                    }
                }
                "RTSP" -> {
                    val port = if (uri.port > 0) uri.port else 554
                    Socket().use { sock ->
                        sock.connect(InetSocketAddress(host, port), 2500)
                        sock.soTimeout = 2500
                        val req = "OPTIONS * RTSP/1.0\r\nCSeq: 1\r\nUser-Agent: PulsePlayer\r\n\r\n"
                        sock.getOutputStream().write(req.toByteArray(Charsets.US_ASCII))
                        sock.getOutputStream().flush()
                        val buf = ByteArray(256)
                        val n = sock.getInputStream().read(buf)
                        n > 0 && String(buf, 0, n, Charsets.US_ASCII).contains("RTSP/1.0 200")
                    }
                }
                else -> false
            }
        }.getOrDefault(false)
    }
}

/** 本地视频条目 */
data class LocalVideo(
    val id: Long,
    val name: String,
    val sizeBytes: Long,
    val durationMs: Long,
    val mime: String,
    val relativePath: String,
    val uri: Uri
) {
    val ext: String get() = name.substringAfterLast('.', "").uppercase(Locale.US)
}
