package com.pulse.video.data

import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Socket
import javax.net.ssl.SSLSocketFactory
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

    /** 真实在线探测：HLS 校验 m3u8 清单、RTMP 完整 play 握手确认正在推流、RTSP 发 DESCRIBE 校验 SDP */
    suspend fun probeOnline(url: String, protocol: String): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            val uri = Uri.parse(url)
            val host = uri.host ?: return@withContext false
            when (protocol) {
                "HLS" -> {
                    val client = OkHttpClient.Builder()
                        .callTimeout(5, TimeUnit.SECONDS)
                        .connectTimeout(4, TimeUnit.SECONDS)
                        .build()
                    val req = Request.Builder().url(url).get().build()
                    client.newCall(req).execute().use { resp ->
                        if (resp.code !in 200..399) return@use false
                        val body = resp.body?.string().orEmpty()
                        // 只要能拉到合法 m3u8 清单即视为在线，兼容主清单与极简直播清单
                        body.trimStart().startsWith("#EXTM3U") || body.contains("#EXTM3U")
                    }
                }
                "RTMP" -> RtmpProbe.probe(url)
                "RTSP" -> {
                    val port = if (uri.port > 0) uri.port else 554
                    val secure = uri.scheme?.lowercase(Locale.US) == "rtsps"
                    val sock = if (secure) SSLSocketFactory.getDefault().createSocket() else Socket()
                    sock.use {
                        sock.connect(InetSocketAddress(host, port), 3500)
                        sock.soTimeout = 3500
                        val req = "DESCRIBE $url RTSP/1.0\r\nCSeq: 1\r\nAccept: application/sdp\r\nUser-Agent: PulsePlayer\r\n\r\n"
                        sock.getOutputStream().write(req.toByteArray(Charsets.US_ASCII))
                        sock.getOutputStream().flush()
                        val buf = ByteArray(4096)
                        val sb = StringBuilder()
                        while (true) {
                            val n = sock.getInputStream().read(buf)
                            if (n <= 0) break
                            sb.append(String(buf, 0, n, Charsets.US_ASCII))
                            if (sb.contains("m=video") || sb.contains("m=audio")) break
                            if (sb.length > 8192) break
                        }
                        sb.contains("RTSP/1.0 200") && (sb.contains("m=video") || sb.contains("m=audio"))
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
    val uri: Uri,
    val resolution: String = ""
) {
    val ext: String get() = name.substringAfterLast('.', "").uppercase(Locale.US)
}
