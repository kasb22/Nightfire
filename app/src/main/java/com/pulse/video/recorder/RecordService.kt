package com.pulse.video.recorder

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Environment
import android.os.IBinder
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import androidx.core.app.NotificationCompat
import androidx.documentfile.provider.DocumentFile
import androidx.media3.common.util.UnstableApi
import com.pulse.video.MainActivity
import com.pulse.video.PulseApp
import com.pulse.video.data.Prefs
import com.pulse.video.data.PreviewStore
import com.pulse.video.data.StreamProbe
import com.pulse.video.data.StreamTools
import com.pulse.video.data.db.RecordEntity
import com.pulse.video.data.db.StreamEntity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import java.io.IOException
import java.io.OutputStream
import kotlin.math.max

/**
 * 后台多路录制服务（按 RTMP 连接场次管理）：
 * - 一次 RTMP 连接＝一场＝一个独立文件；连接断开立即归档本场。
 * - 主播暂停但连接保持＝继续写同一文件，不切分。
 * - 下线后是否跟录新一场由「全局默认 + 单流跟录」决定，规则变更即时生效。
 */
@UnstableApi
class RecordService : Service() {

    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private val jobs = HashMap<String, Job>()
    private val watchJobs = HashMap<String, Job>()
    private val sessionSeq = HashMap<String, Int>()
    private val manualStopped = HashSet<String>()
    private val client = OkHttpClient.Builder()
        .connectTimeout(5, java.util.concurrent.TimeUnit.SECONDS)
        .readTimeout(15, java.util.concurrent.TimeUnit.SECONDS)
        .callTimeout(60, java.util.concurrent.TimeUnit.SECONDS)
        .build()

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        createChannel()
        startForeground(NOTIFY_ID, buildNotification())
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> {
                val url = intent.getStringExtra(EXTRA_URL) ?: return START_STICKY
                val room = intent.getStringExtra(EXTRA_ROOM) ?: StreamTools.extractRoom(url)
                val protocol = intent.getStringExtra(EXTRA_PROTOCOL) ?: StreamTools.detectProtocol(url)
                manualStopped.remove(url)
                startOne(url, room, protocol)
            }
            ACTION_STOP -> {
                val url = intent.getStringExtra(EXTRA_URL) ?: return START_STICKY
                manualStopped.add(url)
                watchJobs.remove(url)?.cancel()
                RecorderRegistry.unmarkWaiting(url)
                jobs.remove(url)?.cancel()
                updateNotification()
            }
            ACTION_FOLLOW_CHANGED -> {
                val url = intent.getStringExtra(EXTRA_URL) ?: return START_STICKY
                val room = intent.getStringExtra(EXTRA_ROOM) ?: StreamTools.extractRoom(url)
                val protocol = intent.getStringExtra(EXTRA_PROTOCOL) ?: StreamTools.detectProtocol(url)
                onFollowChanged(url, room, protocol)
            }
            ACTION_STOP_ALL -> stopAll()
        }
        return START_STICKY
    }

    /** 单流跟录规则变更：关闭则立即停止等待；开启且该流处于等待态则立即探测并续录 */
    private fun onFollowChanged(url: String, room: String, protocol: String) {
        // 仅调整已在录制或正在等待新场的流，避免单纯改设置时凭空启动等待
        if (!jobs.containsKey(url) && !watchJobs.containsKey(url)) {
            updateNotification()
            return
        }
        if (!Prefs.effFollow(this, url) || !Prefs.bgRecord(this)) {
            watchJobs.remove(url)?.cancel()
            RecorderRegistry.unmarkWaiting(url)
        } else {
            manualStopped.remove(url)
            if (!jobs.containsKey(url)) startWatcher(url, room, protocol)
        }
        updateNotification()
    }

    private fun startOne(url: String, room: String, protocol: String) {
        if (jobs.containsKey(url)) return
        watchJobs.remove(url)?.cancel()
        RecorderRegistry.unmarkWaiting(url)
        val session = ((sessionSeq[url] ?: 0) + 1).also { sessionSeq[url] = it }
        // 严格按用户所选格式执行（开始录制后锁定）：RTMP 支持 MP4 / TS / FLV，
        // HLS 与 RTSP 按源容器输出以保证文件可正常播放。
        val fmt = when (protocol) {
            "RTMP" -> Prefs.recordFmt(this).ifEmpty { "mp4" }
            "RTSP" -> "ts"
            "HLS" -> if (Prefs.recordFmt(this) == "mp4" && hlsIsFmp4(url)) "mp4" else "ts"
            else -> Prefs.recordFmt(this).ifEmpty { "mp4" }
        }
        val fileName = StreamTools.buildFileName(room, fmt)
        val mime = when (fmt) {
            "mp4" -> "video/mp4"
            "flv" -> "video/x-flv"
            else -> "video/mp2t"
        }
        val job = scope.launch {
            var pfd: ParcelFileDescriptor? = null
            var counting: CountingOut? = null
            var remux: FlvRemuxOutputStream? = null
            val opened: Pair<OutputStream, String> = try {
                when {
                    // MP4 直写目标文件 FD：录制中文件真实增长，停止写完 moov 索引即可播放
                    protocol == "RTMP" && fmt == "mp4" -> {
                        val direct = runCatching { openOutputFd(fileName, mime) }.getOrNull()
                        if (direct != null) {
                            pfd = direct.first
                            val r = FlvRemuxOutputStream(direct.first, "mp4")
                            remux = r
                            (r as OutputStream) to direct.second
                        } else {
                            val (raw, path) = openOutput(fileName, mime)
                            val c = CountingOut(raw, url)
                            counting = c
                            val r = FlvRemuxOutputStream(this@RecordService, c, fmt)
                            remux = r
                            (r as OutputStream) to path
                        }
                    }
                    protocol == "RTMP" && fmt == "ts" -> {
                        val (raw, path) = openOutput(fileName, mime)
                        val c = CountingOut(raw, url)
                        counting = c
                        val r = FlvRemuxOutputStream(this@RecordService, c, fmt)
                        remux = r
                        (r as OutputStream) to path
                    }
                    else -> {
                        val (raw, path) = openOutput(fileName, mime)
                        val c = CountingOut(raw, url)
                        counting = c
                        (c as OutputStream) to path
                    }
                }
            } catch (e: Exception) {
                runCatching { pfd?.close() }
                RecorderRegistry.remove(url)
                updateNotification()
                return@launch
            }
            val out: OutputStream = opened.first
            val savedPath = opened.second
            val startedAt = System.currentTimeMillis()
            RecorderRegistry.put(
                ActiveRecording(url, room, protocol, fileName, startedAt, session = session)
            )
            updateNotification()
            // 每秒同步真实落盘字节数（替代原先只在关闭时才计入的累计值）
            val sizeTicker = launch {
                while (isActive) {
                    delay(1000)
                    val size = remux?.writtenBytes() ?: counting?.totalBytes() ?: 0L
                    if (size > 0) RecorderRegistry.setBytes(url, size)
                }
            }
            try {
                val recorder: StreamRecorder = when (protocol) {
                    "HLS" -> HlsRecorder(url, client)
                    "RTMP" -> RtmpRecorder(url)
                    "RTSP" -> RtspRecorder(url)
                    else -> throw IOException("不支持的录制协议: $protocol")
                }
                recorder.run(out)
            } catch (_: Exception) {
                // 录制被取消或异常终止
            } finally {
                sizeTicker.cancel()
                runCatching { out.close() }
                val bytes = maxOf(
                    RecorderRegistry.active.value[url]?.bytes ?: 0L,
                    remux?.writtenBytes() ?: 0L,
                    counting?.totalBytes() ?: 0L
                )
                val manual = manualStopped.contains(url) || !isActive
                val reason = if (manual) "手动停止" else "直播间下线"
                RecorderRegistry.setBytes(url, bytes)
                RecorderRegistry.remove(url)
                jobs.remove(url)
                runCatching {
                    PulseApp.db(this@RecordService).recordDao().insert(
                        RecordEntity(
                            url = url, room = room, fileName = fileName,
                            path = savedPath, startedAt = startedAt,
                            endedAt = System.currentTimeMillis(), sizeBytes = bytes,
                            reason = reason
                        )
                    )
                }
                runCatching { pfd?.close() }
                if (!manual && Prefs.effFollow(this@RecordService, url) && Prefs.bgRecord(this@RecordService)) {
                    startWatcher(url, room, protocol)
                }
                updateNotification()
                if (jobs.isEmpty() && watchJobs.isEmpty()) stopSelf()
            }
        }
        jobs[url] = job
    }

    /** 统计原始写入字节并实时同步到录制列表 */
    private inner class CountingOut(private val raw: OutputStream, private val url: String) : OutputStream() {
        private var total = 0L
        private var reported = 0L
        fun totalBytes(): Long = total
        override fun write(b: Int) {
            raw.write(b); total++
            report()
        }
        override fun write(b: ByteArray, off: Int, len: Int) {
            raw.write(b, off, len); total += len
            report()
        }
        private fun report() {
            if (total - reported >= 512 * 1024) {
                reported = total
                RecorderRegistry.setBytes(url, total)
            }
        }
        override fun flush() = raw.flush()
        override fun close() = raw.close()
    }

    /** 下线后等待新一场开播：每 4 秒探测一次，上线即自动开新场（新文件） */
    private fun startWatcher(url: String, room: String, protocol: String) {
        if (watchJobs.containsKey(url)) return
        RecorderRegistry.markWaiting(url)
        val job = scope.launch {
            while (isActive) {
                if (!Prefs.effFollow(this@RecordService, url) || !Prefs.bgRecord(this@RecordService)) {
                    break
                }
                val r = StreamProbe.check(this@RecordService, url, wasOnline = false, timeoutMs = 6500)
                if (r.online) {
                    r.preview?.let { PreviewStore.save(this@RecordService, url, it) }
                    RecorderRegistry.unmarkWaiting(url)
                    startOne(url, room, protocol)
                    break
                }
                delay(4000)
            }
            watchJobs.remove(url)
            RecorderRegistry.unmarkWaiting(url)
            if (jobs.isEmpty() && watchJobs.isEmpty()) stopSelf()
        }
        watchJobs[url] = job
        updateNotification()
    }

    /** 快速判断 HLS 是否为 fMP4 分片（EXT-X-MAP） */
    private fun hlsIsFmp4(url: String): Boolean = runCatching {
        val req = okhttp3.Request.Builder().url(url).get().build()
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return@use false
            val body = resp.body?.string().orEmpty()
            body.contains("#EXT-X-MAP") && !body.contains("#EXT-X-STREAM-INF")
        }
    }.getOrDefault(false)

    /** 为 MP4 直写打开可随机写的文件描述符；SAF 不支持时返回 null，由上层降级为缓存临时文件模式 */
    private fun openOutputFd(fileName: String, mime: String): Pair<ParcelFileDescriptor, String>? {
        val treeUri = Prefs.recordDirUri(this)
        if (treeUri != null) {
            val root = DocumentFile.fromTreeUri(this, treeUri)
            if (root != null && root.canWrite()) {
                val file = root.createFile(mime, fileName) ?: throw IOException("在授权目录中创建文件失败")
                val pfd = contentResolver.openFileDescriptor(file.uri, "rw") ?: return null
                return pfd to "${Prefs.recordDirDisplay(this)}$fileName"
            }
        }
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, fileName)
            put(MediaStore.Downloads.MIME_TYPE, mime)
            put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/PulseRecord")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
        }
        val uri = contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            ?: throw IOException("创建下载目录文件失败")
        val pfd = contentResolver.openFileDescriptor(uri, "rw") ?: return null
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            values.clear()
            values.put(MediaStore.Downloads.IS_PENDING, 0)
            contentResolver.update(uri, values, null, null)
        }
        return pfd to "Downloads/PulseRecord/$fileName"
    }

    /** 优先写入用户授权的 SAF 目录；未授权时回退到 Downloads/PulseRecord */
    private fun openOutput(fileName: String, mime: String): Pair<OutputStream, String> {
        val treeUri = Prefs.recordDirUri(this)
        if (treeUri != null) {
            val root = DocumentFile.fromTreeUri(this, treeUri)
            if (root != null && root.canWrite()) {
                val file = root.createFile(mime, fileName)
                    ?: throw IOException("在授权目录中创建文件失败")
                val out = contentResolver.openOutputStream(file.uri)
                    ?: throw IOException("打开授权目录输出流失败")
                return out to "${Prefs.recordDirDisplay(this)}$fileName"
            }
        }
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, fileName)
            put(MediaStore.Downloads.MIME_TYPE, mime)
            put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/PulseRecord")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
        }
        val uri = contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            ?: throw IOException("创建下载目录文件失败")
        val out = contentResolver.openOutputStream(uri) ?: throw IOException("打开文件输出流失败")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            values.clear()
            values.put(MediaStore.Downloads.IS_PENDING, 0)
            contentResolver.update(uri, values, null, null)
        }
        return out to "Downloads/PulseRecord/$fileName"
    }

    private fun stopAll() {
        (jobs.keys + watchJobs.keys).forEach { manualStopped.add(it) }
        jobs.values.forEach { it.cancel() }
        jobs.clear()
        watchJobs.values.forEach { it.cancel() }
        watchJobs.clear()
        RecorderRegistry.clear()
        RecorderRegistry.clearWaiting()
        updateNotification()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val ch = NotificationChannel(CHANNEL_ID, "直播流后台录制", NotificationManager.IMPORTANCE_LOW)
            getSystemService(NotificationManager::class.java).createNotificationChannel(ch)
        }
    }

    private fun buildNotification(): Notification {
        val count = RecorderRegistry.active.value.size
        val waiting = RecorderRegistry.waiting.value.size
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val stop = PendingIntent.getService(
            this, 1, Intent(this, RecordService::class.java).setAction(ACTION_STOP_ALL),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val text = when {
            count > 0 -> "正在后台录制 $count 路直播流" + if (waiting > 0) " · 等待新场 $waiting 路" else ""
            waiting > 0 -> "等待新一场开播 · $waiting 路"
            else -> "录制服务就绪"
        }
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("夜焰录制中心")
            .setContentText(text)
            .setOngoing(true)
            .setContentIntent(open)
            .addAction(android.R.drawable.ic_delete, "全部停止", stop)
            .build()
    }

    private fun updateNotification() {
        runCatching { getSystemService(NotificationManager::class.java).notify(NOTIFY_ID, buildNotification()) }
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL_ID = "pulse_record_channel"
        private const val NOTIFY_ID = 1002
        const val ACTION_START = "com.pulse.video.record.START"
        const val ACTION_STOP = "com.pulse.video.record.STOP"
        const val ACTION_STOP_ALL = "com.pulse.video.record.STOP_ALL"
        const val ACTION_FOLLOW_CHANGED = "com.pulse.video.record.FOLLOW_CHANGED"
        const val EXTRA_URL = "url"
        const val EXTRA_ROOM = "room"
        const val EXTRA_PROTOCOL = "protocol"

        fun start(context: Context, items: List<StreamEntity>) {
            if (items.isEmpty()) return
            items.forEach { item ->
                val intent = Intent(context, RecordService::class.java).setAction(ACTION_START)
                    .putExtra(EXTRA_URL, item.url)
                    .putExtra(EXTRA_ROOM, item.name)
                    .putExtra(EXTRA_PROTOCOL, item.protocol)
                context.startForegroundService(intent)
            }
        }

        fun stop(context: Context, url: String) {
            val intent = Intent(context, RecordService::class.java).setAction(ACTION_STOP)
                .putExtra(EXTRA_URL, url)
            context.startService(intent)
        }

        fun stopAll(context: Context) {
            context.startService(Intent(context, RecordService::class.java).setAction(ACTION_STOP_ALL))
        }

        fun onFollowChanged(context: Context, item: StreamEntity) {
            val intent = Intent(context, RecordService::class.java).setAction(ACTION_FOLLOW_CHANGED)
                .putExtra(EXTRA_URL, item.url)
                .putExtra(EXTRA_ROOM, item.name)
                .putExtra(EXTRA_PROTOCOL, item.protocol)
            context.startService(intent)
        }
    }
}
