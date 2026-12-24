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
import android.provider.MediaStore
import androidx.core.app.NotificationCompat
import androidx.documentfile.provider.DocumentFile
import androidx.media3.common.util.UnstableApi
import com.pulse.video.MainActivity
import com.pulse.video.PulseApp
import com.pulse.video.data.Prefs
import com.pulse.video.data.StreamTools
import com.pulse.video.data.db.RecordEntity
import com.pulse.video.data.db.StreamEntity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import java.io.IOException
import java.io.OutputStream

/** 后台多路录制服务：每个流独立协程，断线自动重连，文件写入 SAF 授权目录 */
@UnstableApi
class RecordService : Service() {

    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private val jobs = HashMap<String, Job>()
    private val client = OkHttpClient.Builder().build()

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
                startOne(url, room, protocol)
            }
            ACTION_STOP -> {
                val url = intent.getStringExtra(EXTRA_URL) ?: return START_STICKY
                jobs.remove(url)?.cancel()
                RecorderRegistry.remove(url)
                updateNotification()
            }
            ACTION_STOP_ALL -> stopAll()
        }
        return START_STICKY
    }

    private fun startOne(url: String, room: String, protocol: String) {
        if (jobs.containsKey(url)) return
        val fmt = when (protocol) {
            "RTMP" -> "flv"   // librtmp 输出原始 FLV
            "RTSP" -> "ts"    // TsMuxer 输出 MPEG-TS
            else -> Prefs.recordFmt(this).ifEmpty { "ts" }
        }
        val fileName = StreamTools.buildFileName(room, fmt)
        val mime = when (fmt) {
            "mp4" -> "video/mp4"
            "flv" -> "video/x-flv"
            else -> "video/mp2t"
        }
        val job = scope.launch {
            val (rawOut, savedPath) = try {
                openOutput(fileName, mime)
            } catch (e: Exception) {
                RecorderRegistry.remove(url)
                updateNotification()
                return@launch
            }
            val startedAt = System.currentTimeMillis()
            var pending = 0L
            val counting = object : OutputStream() {
                override fun write(b: Int) {
                    rawOut.write(b); pending++
                    if (pending >= 512 * 1024) {
                        RecorderRegistry.addBytes(url, pending); pending = 0
                    }
                }
                override fun write(b: ByteArray, off: Int, len: Int) {
                    rawOut.write(b, off, len); pending += len
                    if (pending >= 512 * 1024) {
                        RecorderRegistry.addBytes(url, pending); pending = 0
                    }
                }
                override fun flush() = rawOut.flush()
                override fun close() = rawOut.close()
            }
            RecorderRegistry.put(
                ActiveRecording(url, room, protocol, fileName, startedAt)
            )
            updateNotification()
            try {
                val recorder: StreamRecorder = when (protocol) {
                    "HLS" -> HlsRecorder(url, client)
                    "RTMP" -> RtmpRecorder(url)
                    "RTSP" -> RtspRecorder(url)
                    else -> throw IOException("不支持的录制协议: $protocol")
                }
                recorder.run(counting)
            } catch (_: Exception) {
                // 录制被取消或异常终止
            } finally {
                if (pending > 0) RecorderRegistry.addBytes(url, pending)
                runCatching { counting.close() }
                val bytes = RecorderRegistry.active.value[url]?.bytes ?: 0
                RecorderRegistry.remove(url)
                jobs.remove(url)
                runCatching {
                    PulseApp.db(this@RecordService).recordDao().insert(
                        RecordEntity(
                            url = url, room = room, fileName = fileName,
                            path = savedPath, startedAt = startedAt,
                            endedAt = System.currentTimeMillis(), sizeBytes = bytes
                        )
                    )
                }
                updateNotification()
                if (jobs.isEmpty()) stopSelf()
            }
        }
        jobs[url] = job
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
        jobs.values.forEach { it.cancel() }
        jobs.clear()
        RecorderRegistry.clear()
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
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val stop = PendingIntent.getService(
            this, 1, Intent(this, RecordService::class.java).setAction(ACTION_STOP_ALL),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val text = if (count > 0) "正在后台录制 $count 路直播流" else "录制服务就绪"
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("PULSE 录制中心")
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
        const val EXTRA_URL = "url"
        const val EXTRA_ROOM = "room"
        const val EXTRA_PROTOCOL = "protocol"

        fun start(context: Context, items: List<StreamEntity>) {
            if (items.isEmpty()) return
            val intent = Intent(context, RecordService::class.java).setAction(ACTION_START)
            items.forEach { item ->
                intent.putExtra(EXTRA_URL, item.url)
                intent.putExtra(EXTRA_ROOM, item.name)
                intent.putExtra(EXTRA_PROTOCOL, item.protocol)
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
    }
}
