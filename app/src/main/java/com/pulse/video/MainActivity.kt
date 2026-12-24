package com.pulse.video

import android.Manifest
import android.app.PictureInPictureParams
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.rounded.FiberManualRecord
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.Icon
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaController
import com.pulse.video.data.ClipboardMonitor
import com.pulse.video.data.Prefs
import com.pulse.video.data.StreamTools
import com.pulse.video.data.db.StreamEntity
import com.pulse.video.player.PlaybackService
import com.pulse.video.recorder.RecorderRegistry
import com.pulse.video.recorder.RecordService
import com.pulse.video.ui.screens.FavoritesScreen
import com.pulse.video.ui.screens.LocalScreen
import com.pulse.video.ui.screens.PlayerScreen
import com.pulse.video.ui.screens.RecordScreen
import com.pulse.video.ui.screens.SettingsScreen
import com.pulse.video.ui.screens.StreamScreen
import com.pulse.video.ui.screens.formatBytes
import com.pulse.video.ui.theme.PulseColors
import com.pulse.video.ui.theme.PulseTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.guava.await
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@UnstableApi
class MainActivity : ComponentActivity() {

    private var controller: MediaController? = null
    var currentTheme by mutableStateOf("deep")
        private set
    var currentTitle by mutableStateOf("未选择片源")
        private set
    var currentIsLive by mutableStateOf(false)
        private set
    var currentUrl by mutableStateOf("")
        private set
    var toastText by mutableStateOf("")
        private set

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { /* 结果不影响启动，媒体库未授权时可用 SAF 选文件 */ }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        currentTheme = Prefs.theme(this)
        enableEdgeToEdge()
        requestPermissionsIfNeeded()
        setContent {
            PulseTheme(currentTheme) { MainScreen(theme = currentTheme) }
        }
    }

    private fun requestPermissionsIfNeeded() {
        val list = mutableListOf<String>()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            list += Manifest.permission.POST_NOTIFICATIONS
            list += Manifest.permission.READ_MEDIA_VIDEO
        } else {
            list += Manifest.permission.READ_EXTERNAL_STORAGE
        }
        val missing = list.filter { ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED }
        if (missing.isNotEmpty()) permissionLauncher.launch(missing.toTypedArray())
    }

    override fun onResume() {
        super.onResume()
        if (Prefs.autoPaste(this)) {
            ClipboardMonitor.checkNow(
                this,
                onSingle = { url -> clipboardImport(listOf(url), autoPlay = true) },
                onBatch = { urls -> clipboardImport(urls, autoPlay = false) }
            )
        }
    }

    private fun clipboardImport(urls: List<String>, autoPlay: Boolean) {
        if (!Prefs.autoPaste(this)) return
        val dao = PulseApp.db(this).streamDao()
        (application as PulseApp).appScope.launch(Dispatchers.IO) {
            var first: StreamEntity? = null
            urls.forEach { url ->
                val proto = StreamTools.detectProtocol(url)
                if (proto == "UNKNOWN") return@forEach
                val entity = StreamEntity(url, StreamTools.extractRoom(url), proto)
                dao.insert(entity)
                val online = StreamTools.probeOnline(url, proto)
                dao.setOnline(url, online)
                if (first == null) first = entity
            }
            if (autoPlay && first != null) {
                withContext(Dispatchers.Main) {
                    playMedia(first!!.url, first!!.name, isLive = true)
                    toast("自动粘贴：已播放房间号 ${first!!.name}")
                }
            } else {
                withContext(Dispatchers.Main) { toast("已从剪贴板批量导入 ${urls.size} 条流") }
            }
        }
    }

    fun playMedia(uriOrUrl: String, title: String, isLive: Boolean) {
        val item = MediaItem.Builder()
            .setUri(Uri.parse(uriOrUrl))
            .setMediaMetadata(MediaMetadata.Builder().setTitle(title).setIsBrowsable(false).build())
            .build()
        controller?.let {
            it.setMediaItem(item)
            it.prepare()
            it.play()
        }
        currentTitle = title
        currentIsLive = isLive
        currentUrl = uriOrUrl
    }

    fun toast(message: String) {
        runOnUiThread { toastText = message }
    }

    @Composable
    fun MainScreen(theme: String) {
        val context = LocalContext.current
        val scope = rememberCoroutineScope()
        val db = PulseApp.db(context)
        val streams by db.streamDao().observeAll().collectAsState(initial = emptyList())
        val favorites by db.streamDao().observeFavorites().collectAsState(initial = emptyList())
        val history by db.recordDao().observeAll().collectAsState(initial = emptyList())
        val activeRecs by RecorderRegistry.active.collectAsState()

        var tab by remember { mutableStateOf("local") }
        var autoPaste by remember { mutableStateOf(Prefs.autoPaste(context)) }
        var autoScan by remember { mutableStateOf(Prefs.autoScan(context)) }
        var bgRecord by remember { mutableStateOf(Prefs.bgRecord(context)) }
        var recDir by remember { mutableStateOf(Prefs.recordDirDisplay(context)) }
        var player by remember { mutableStateOf<Player?>(null) }

        LaunchedEffect(Unit) {
            runCatching {
                controller = MediaController.Builder(context, PlaybackService.sessionToken(context)).buildAsync().await()
                player = controller
            }
            launch(Dispatchers.IO) {
                ClipboardMonitor.startLoop(
                    context,
                    enabled = { Prefs.autoPaste(context) },
                    onSingle = { clipboardImport(listOf(it), autoPlay = true) },
                    onBatch = { clipboardImport(it, autoPlay = false) }
                )
            }
        }
        LaunchedEffect(toastText) {
            if (toastText.isNotEmpty()) {
                kotlinx.coroutines.delay(2200)
                toastText = ""
            }
        }

        val accent = PulseColors.accent(theme)

        fun addStream(url: String) {
            val proto = StreamTools.detectProtocol(url)
            if (proto == "UNKNOWN") { toast("无法识别协议，仅支持 m3u8 / rtmp:// / rtsp://"); return }
            val entity = StreamEntity(url, StreamTools.extractRoom(url), proto)
            scope.launch(Dispatchers.IO) {
                db.streamDao().insert(entity)
                db.streamDao().setOnline(url, StreamTools.probeOnline(url, proto))
            }
        }

        fun playStream(s: StreamEntity) {
            playMedia(s.url, s.name, isLive = true)
            tab = "player"
        }

        fun recheckAll() {
            toast("正在检测直播间在线状态…")
            scope.launch(Dispatchers.IO) {
                streams.forEach { s ->
                    db.streamDao().setOnline(s.url, StreamTools.probeOnline(s.url, s.protocol))
                }
                withContext(Dispatchers.Main) { toast("在线状态已更新，在线房间已置顶") }
            }
        }

        fun copyOnline() {
            val urls = streams.filter { it.online }.map { it.url }
            if (urls.isEmpty()) { toast("当前没有在线的直播流"); return }
            ClipboardMonitor.writeSilently(context, urls.joinToString("\n"))
            toast("已复制 ${urls.size} 条在线直播流地址")
        }

        Scaffold(
            containerColor = PulseColors.Bg,
            bottomBar = {
                Column(Modifier.fillMaxWidth().background(PulseColors.Surface)) {
                Spacer(Modifier.height(1.dp).background(PulseColors.Line))
                Row(
                    Modifier.fillMaxWidth().padding(vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly
                ) {
                    val tabs = listOf(
                        "local" to "本地" to Icons.Filled.Folder,
                        "stream" to "直播流" to Icons.Filled.Videocam,
                        "favorites" to "收藏" to Icons.Filled.Star,
                        "record" to "录制" to Icons.Rounded.FiberManualRecord,
                        "player" to "播放" to Icons.Rounded.PlayCircle,
                        "settings" to "设置" to Icons.Filled.Settings
                    )
                    tabs.forEach { (pair, icon) ->
                        val (key, label) = pair
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier.clickable { tab = key }.padding(horizontal = 4.dp)
                        ) {
                            Icon(icon, null, tint = if (tab == key) accent else PulseColors.Muted, modifier = Modifier.size(19.dp))
                            Spacer(Modifier.height(2.dp))
                            Text(label, color = if (tab == key) accent else PulseColors.Muted,
                                fontSize = 9.sp, fontWeight = if (tab == key) FontWeight.Bold else FontWeight.Normal)
                        }
                    }
                }
                }
            }
        ) { pad ->
            Box(Modifier.fillMaxSize().padding(pad)) {
                when (tab) {
                    "local" -> LocalScreen(accent) { uri, name -> playMedia(uri.toString(), name, isLive = false); tab = "player" }
                    "stream" -> StreamScreen(
                        streams = streams, accent = accent, autoPaste = autoPaste, activeRecs = activeRecs,
                        onAdd = { addStream(it) }, onPlay = { playStream(it) },
                        onToggleFav = { scope.launch { db.streamDao().setFavorite(it.url, !it.favorite) } },
                        onCopy = { label, text -> ClipboardMonitor.writeSilently(context, text); toast("已复制$label") },
                        onRecheck = { recheckAll() }, onCopyOnline = { copyOnline() }, onRecToggle = { s -> if (activeRecs.containsKey(s.url)) RecordService.stop(context, s.url) else if (bgRecord) RecordService.start(context, listOf(s)) else toast("请先开启后台录制服务") },
                        onGoFavorites = { tab = "favorites" },
                        onSetAutoPaste = { v -> autoPaste = v; Prefs.setAutoPaste(context, v) },
                        onBatchImport = { urls ->
                            urls.forEach { addStream(it) }
                            toast("已批量导入 ${urls.size} 条流")
                        }
                    )
                    "favorites" -> FavoritesScreen(favorites, accent,
                        onPlay = { playStream(it) },
                        onDelete = { scope.launch { db.streamDao().setFavorite(it.url, false) } },
                        onCopy = { label, text -> ClipboardMonitor.writeSilently(context, text); toast("已复制$label") },
                        onGoStream = { tab = "stream" }
                    )
                    "record" -> RecordScreen(
                        streams = streams, history = history, activeRecs = activeRecs, accent = accent,
                        onStart = { items ->
                            if (bgRecord) RecordService.start(context, items) else toast("请先开启后台录制服务")
                        },
                        onStop = { RecordService.stop(context, it) },
                        onStopAll = { RecordService.stopAll(context) },
                        onDeleteHistory = { scope.launch { db.recordDao().delete(it) } },
                        onToast = { toast(it) },
                        onDirChanged = { recDir = it }
                    )
                    "player" -> PlayerScreen(
                        player = player, title = currentTitle, isLive = currentIsLive,
                        recording = activeRecs.containsKey(currentUrl), accent = accent,
                        onBack = { tab = "stream" },
                        onCopyUrl = { ClipboardMonitor.writeSilently(context, currentUrl); toast("已复制当前直播流地址") },
                        onCopyRoom = { ClipboardMonitor.writeSilently(context, currentTitle); toast("已复制房间号 $currentTitle") },
                        onRecToggle = {
                            val s = streams.firstOrNull { it.url == currentUrl }
                            if (s == null) toast("当前片源不是直播流")
                            else if (activeRecs.containsKey(s.url)) RecordService.stop(context, s.url)
                            else RecordService.start(context, listOf(s))
                        },
                        onPip = { enterPip() }
                    )
                    "settings" -> SettingsScreen(
                        accent = accent, theme = theme,
                        autoScan = autoScan, autoPaste = autoPaste, bgRecord = bgRecord, recDir = recDir,
                        onTheme = { v -> currentTheme = v; Prefs.setTheme(context, v); toast("主题已切换") },
                        onAutoScan = { v -> autoScan = v; Prefs.setAutoScan(context, v) },
                        onAutoPaste = { v -> autoPaste = v; Prefs.setAutoPaste(context, v) },
                        onBgRecord = { v -> bgRecord = v; Prefs.setBgRecord(context, v); if (!v) RecordService.stopAll(context) },
                        onGoRecord = { tab = "record" }
                    )
                }

                // 后台录制常驻提示条
                if (activeRecs.isNotEmpty()) {
                    val totalBytes = activeRecs.values.sumOf { it.bytes }
                    Row(
                        Modifier.align(Alignment.TopCenter).padding(start = 12.dp, end = 12.dp, top = 6.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(Color(0xFF7F1D3D).copy(alpha = 0.95f))
                            .border(1.dp, PulseColors.Live, RoundedCornerShape(10.dp))
                            .clickable { tab = "record" }.padding(horizontal = 12.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(Modifier.size(7.dp).clip(RoundedCornerShape(50)).background(PulseColors.Live))
                        Spacer(Modifier.width(7.dp))
                        Text("后台录制中 · ${activeRecs.size} 路", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.width(10.dp))
                        Text(formatBytes(totalBytes), color = Color(0xFFFDA4AF), fontSize = 10.sp)
                        Spacer(Modifier.width(4.dp))
                        Text("›", color = Color(0xFFFDA4AF), fontSize = 14.sp)
                    }
                }

                if (toastText.isNotEmpty()) {
                    Text(toastText, color = Color.White, fontSize = 11.5.sp,
                        modifier = Modifier.align(Alignment.TopCenter).padding(top = if (activeRecs.isNotEmpty()) 46.dp else 12.dp)
                            .clip(RoundedCornerShape(18.dp)).background(Color(0xFF182642).copy(alpha = 0.96f))
                            .padding(horizontal = 14.dp, vertical = 7.dp))
                }
            }
        }
    }

    private fun enterPip() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            enterPictureInPictureMode(PictureInPictureParams.Builder().build())
        }
    }

    override fun onDestroy() {
        controller?.release()
        controller = null
        super.onDestroy()
    }
}
