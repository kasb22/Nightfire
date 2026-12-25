package com.pulse.video

import android.Manifest
import android.app.PictureInPictureParams
import android.content.Context
import android.content.pm.ActivityInfo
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
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.rounded.FiberManualRecord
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
import android.view.WindowManager
import android.media.AudioManager
import kotlinx.coroutines.flow.first
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaController
import com.pulse.video.data.ClipboardMonitor
import com.pulse.video.data.Prefs
import com.pulse.video.data.StreamTools
import com.pulse.video.data.db.RecordEntity
import com.pulse.video.data.db.StreamEntity
import com.pulse.video.player.PlaybackService
import com.pulse.video.recorder.RecordFileDeleter
import com.pulse.video.recorder.RecorderRegistry
import com.pulse.video.recorder.RecordService
import com.pulse.video.ui.screens.FavoritesScreen
import com.pulse.video.ui.screens.LocalScreen
import com.pulse.video.ui.screens.PlayerScreen
import com.pulse.video.ui.screens.RecordScreen
import com.pulse.video.ui.screens.SettingsScreen
import com.pulse.video.ui.screens.StreamScreen
import com.pulse.video.ui.screens.formatDuration
import com.pulse.video.ui.theme.PulseColors
import com.pulse.video.ui.theme.PulseTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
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
    var playStartedAt by mutableStateOf(0L)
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
                onSingle = { url -> clipboardImport(listOf(url)) },
                onBatch = { urls -> clipboardImport(urls) }
            )
        }
    }

    /** 剪贴板自动粘贴：只加入播放列表，不自动播放 */
    private fun clipboardImport(urls: List<String>) {
        if (!Prefs.autoPaste(this)) return
        val dao = PulseApp.db(this).streamDao()
        (application as PulseApp).appScope.launch(Dispatchers.IO) {
            var imported = 0
            urls.forEach { url ->
                val proto = StreamTools.detectProtocol(url)
                if (proto == "UNKNOWN") return@forEach
                val entity = StreamEntity(url, StreamTools.extractRoom(url), proto)
                dao.insert(entity)
                dao.setOnline(url, StreamTools.probeOnline(url, proto))
                imported++
            }
            if (imported > 0) {
                withContext(Dispatchers.Main) { toast("已从剪贴板加入 $imported 条流（未自动播放）") }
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
        playStartedAt = System.currentTimeMillis()
    }

    fun stopPlayback() {
        controller?.let {
            it.stop()
            it.clearMediaItems()
        }
        currentTitle = "未选择片源"
        currentIsLive = false
        currentUrl = ""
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
        val waiting by RecorderRegistry.waiting.collectAsState()

        var tab by remember { mutableStateOf("local") }
        var playerReturnTab by remember { mutableStateOf("stream") }
        var localFolder by remember { mutableStateOf<String?>(null) }
        var landscape by remember { mutableStateOf(false) }
        var autoPaste by remember { mutableStateOf(Prefs.autoPaste(context)) }
        var autoScan by remember { mutableStateOf(Prefs.autoScan(context)) }
        var lowLatency by remember { mutableStateOf(Prefs.lowLatency(context)) }
        var reconnect by remember { mutableStateOf(Prefs.reconnect(context)) }
        var hardware by remember { mutableStateOf(Prefs.hardwareDecode(context)) }
        var bgRecord by remember { mutableStateOf(Prefs.bgRecord(context)) }
        var autoFollow by remember { mutableStateOf(Prefs.autoFollow(context)) }
        var showBanner by remember { mutableStateOf(Prefs.showRecBanner(context)) }
        var recDir by remember { mutableStateOf(Prefs.recordDirDisplay(context)) }
        var recList by remember { mutableStateOf(Prefs.recList(context)) }
        var now by remember { mutableStateOf(System.currentTimeMillis()) }
        var player by remember { mutableStateOf<Player?>(null) }
        var playing by remember { mutableStateOf(false) }
        var positionMs by remember { mutableStateOf(0L) }
        var durationMs by remember { mutableStateOf(0L) }
        var speed by remember { mutableStateOf(1f) }
        var lastCheck by remember { mutableStateOf(0L) }

        LaunchedEffect(Unit) {
            runCatching {
                controller = MediaController.Builder(context, PlaybackService.sessionToken(context)).buildAsync().await()
                player = controller
            }
            launch(Dispatchers.IO) {
                ClipboardMonitor.startLoop(
                    context,
                    enabled = { Prefs.autoPaste(context) },
                    onSingle = { clipboardImport(listOf(it)) },
                    onBatch = { clipboardImport(it) }
                )
            }
        }
        LaunchedEffect(Unit) {
            while (true) {
                delay(1000)
                now = System.currentTimeMillis()
                controller?.let { c ->
                    playing = c.isPlaying
                    positionMs = c.currentPosition.coerceAtLeast(0)
                    val d = c.duration
                    durationMs = if (d > 0 && d != Long.MAX_VALUE) d else 0L
                }
                if (now - lastCheck > 30_000) {
                    lastCheck = now
                    scope.launch(Dispatchers.IO) {
                        runCatching {
                            PulseApp.db(context).streamDao().observeAll().first().forEach { s ->
                                db.streamDao().setOnline(s.url, StreamTools.probeOnline(s.url, s.protocol))
                            }
                        }
                    }
                }
            }
        }
        LaunchedEffect(toastText) {
            if (toastText.isNotEmpty()) {
                delay(2200)
                toastText = ""
            }
        }

        val accent = PulseColors.accent(theme)

        fun setTab(target: String) {
            if (tab == "player" && target != "player") stopPlayback()
            tab = target
            if (target != "player") {
                landscape = false
                requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            } else {
                requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR
            }
        }

        fun addStream(url: String) {
            val proto = StreamTools.detectProtocol(url)
            if (proto == "UNKNOWN") { toast("无法识别协议，仅支持 m3u8 / rtmp:// / rtsp://"); return }
            val entity = StreamEntity(url, StreamTools.extractRoom(url), proto)
            scope.launch(Dispatchers.IO) {
                db.streamDao().insert(entity)
                db.streamDao().setOnline(url, StreamTools.probeOnline(url, proto))
            }
        }

        fun playStream(s: StreamEntity, from: String = "stream") {
            playerReturnTab = from
            playMedia(s.url, s.name, isLive = true)
            setTab("player")
        }

        fun startRec(items: List<StreamEntity>) {
            if (!bgRecord) { toast("请先在设置中开启后台录制服务"); return }
            if (items.isEmpty()) return
            items.forEach { Prefs.addRecList(context, it.url) }
            recList = Prefs.recList(context)
            RecordService.start(context, items)
            toast("已加入录制列表并开始录制 ${items.size} 路")
        }

        fun stopRec(url: String) {
            RecordService.stop(context, url)
            toast("已停止录制")
        }

        fun removeFromRecList(url: String) {
            RecordService.stop(context, url)
            Prefs.removeRecList(context, url)
            recList = Prefs.recList(context)
            toast("已从录制列表移出")
        }

        fun cycleFollow(s: StreamEntity) {
            val next = Prefs.cycleFollow(context, s.url)
            RecordService.onFollowChanged(context, s)
            val desc = when (next) {
                Prefs.FOLLOW_AUTO -> "自动跟录新一场"
                Prefs.FOLLOW_ONLY -> "只录这一场"
                else -> "跟随全局默认"
            }
            toast("${s.name} 跟录：$desc · 已即时生效")
        }

        fun recTargets(): List<StreamEntity> =
            recList.mapNotNull { u -> streams.firstOrNull { it.url == u } }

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
                            "record" to "录制" to Icons.Rounded.FiberManualRecord,
                            "settings" to "设置" to Icons.Filled.Settings
                        )
                        tabs.forEach { (pair, icon) ->
                            val (key, label) = pair
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                modifier = Modifier.clickable { setTab(key) }.padding(horizontal = 4.dp)
                            ) {
                                Box {
                                    Icon(icon, null, tint = if (tab == key) accent else PulseColors.Muted,
                                        modifier = Modifier.size(19.dp))
                                    if (key == "record" && activeRecs.isNotEmpty()) {
                                        Box(
                                            Modifier.size(if (activeRecs.size > 1) 14.dp else 7.dp)
                                                .clip(RoundedCornerShape(50))
                                                .background(PulseColors.Live)
                                                .align(Alignment.TopEnd)
                                                .padding(end = 1.dp),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            if (activeRecs.size > 1) {
                                                Text("${activeRecs.size}", color = Color.White, fontSize = 8.sp,
                                                    fontWeight = FontWeight.Bold)
                                            }
                                        }
                                    }
                                }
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
                    "local" -> LocalScreen(
                        accent = accent,
                        currentFolder = localFolder,
                        onFolderChange = { localFolder = it },
                        onPlay = { uri, name ->
                            playerReturnTab = "local"
                            playMedia(uri.toString(), name, isLive = false)
                            setTab("player")
                        }
                    )
                    "stream" -> StreamScreen(
                        streams = streams, accent = accent, autoPaste = autoPaste,
                        activeRecs = activeRecs, recList = recList,
                        onAdd = { addStream(it) },
                        onPlay = { playStream(it) },
                        onToggleFav = { scope.launch { db.streamDao().setFavorite(it.url, !it.favorite) } },
                        onCopy = { label, text -> ClipboardMonitor.writeSilently(context, text); toast("已复制$label") },
                        onRecheck = { recheckAll() }, onCopyOnline = { copyOnline() },
                        onRecToggle = { s ->
                            if (activeRecs.containsKey(s.url)) stopRec(s.url) else startRec(listOf(s))
                        },
                        onGoFavorites = { setTab("favorites") },
                        onSetAutoPaste = { v -> autoPaste = v; Prefs.setAutoPaste(context, v) },
                        onBatchImport = { urls ->
                            urls.forEach { addStream(it) }
                            toast("已批量导入 ${urls.size} 条流")
                        },
                        onAddFavorite = { url ->
                            val proto = StreamTools.detectProtocol(url)
                            if (proto == "UNKNOWN") {
                                toast("无法识别协议，仅支持 m3u8 / rtmp:// / rtsp://")
                            } else {
                                scope.launch(Dispatchers.IO) {
                                    db.streamDao().insert(StreamEntity(url, StreamTools.extractRoom(url), proto))
                                    db.streamDao().setFavorite(url, true)
                                    db.streamDao().setOnline(url, StreamTools.probeOnline(url, proto))
                                    withContext(Dispatchers.Main) { toast("已加入收藏") }
                                }
                            }
                        }
                    )
                    "favorites" -> FavoritesScreen(favorites, accent,
                        onPlay = { playStream(it, from = "favorites") },
                        onDelete = { scope.launch { db.streamDao().setFavorite(it.url, false) } },
                        onCopy = { label, text -> ClipboardMonitor.writeSilently(context, text); toast("已复制$label") },
                        onGoStream = { setTab("stream") }
                    )
                    "record" -> RecordScreen(
                        streams = streams, history = history, activeRecs = activeRecs,
                        waiting = waiting, recList = recList, now = now, accent = accent,
                        onStart = { startRec(it) },
                        onStop = { stopRec(it) },
                        onStopAll = { RecordService.stopAll(context); toast("已停止全部录制") },
                        onRemoveFromList = { removeFromRecList(it) },
                        onCycleFollow = { cycleFollow(it) },
                        onResetFollow = { items ->
                            Prefs.clearFollowOverrides(context, items.map { it.url })
                            items.forEach { RecordService.onFollowChanged(context, it) }
                            toast("已恢复跟随全局默认")
                        },
                        onAutoFollowDefault = { v ->
                            autoFollow = v
                            Prefs.setAutoFollow(context, v)
                            recTargets().forEach { RecordService.onFollowChanged(context, it) }
                            toast(if (v) "全局默认已开启：新场自动跟录" else "全局默认已关闭：下线即停止")
                        },
                        onDeleteHistory = { h: RecordEntity, withFile: Boolean ->
                            val deleted = if (withFile) RecordFileDeleter.delete(context, h) else false
                            scope.launch { db.recordDao().delete(h) }
                            toast(if (withFile) "已删除文件与记录${if (!deleted) "（文件未找到）" else ""}" else "已删除记录，文件保留")
                        },
                        onClearHistory = { withFile: Boolean ->
                            if (withFile) history.forEach { RecordFileDeleter.delete(context, it) }
                            scope.launch { db.recordDao().deleteAll() }
                            toast(if (withFile) "已删除全部文件并清空记录" else "已清空记录，文件保留")
                        },
                        onToast = { toast(it) },
                        onDirChanged = { recDir = it }
                    )
                    "player" -> {
                        val proto = StreamTools.detectProtocol(currentUrl)
                        PlayerScreen(
                            player = player,
                            title = currentTitle,
                            subtitle = "${if (proto == "UNKNOWN") "LOCAL" else proto} · ${if (currentIsLive) "直播流" else "点播"}",
                            isLive = currentIsLive,
                            recording = activeRecs.containsKey(currentUrl),
                            accent = accent,
                            playing = playing,
                            positionMs = positionMs,
                            durationMs = durationMs,
                            liveElapsedMs = if (currentIsLive && playStartedAt > 0) (now - playStartedAt).coerceAtLeast(0) else 0L,
                            speed = speed,
                            onBack = { setTab(playerReturnTab) },
                            onTogglePlay = {
                                controller?.let { c -> if (c.isPlaying) c.pause() else c.play() }
                            },
                            onSeek = { p ->
                                controller?.let { c ->
                                    val d = c.duration
                                    if (d > 0 && d != Long.MAX_VALUE) c.seekTo((d * p).toLong())
                                }
                            },
                            onSpeed = {
                                val list = listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f)
                                val next = list[(list.indexOf(speed) + 1) % list.size]
                                speed = next
                                controller?.setPlaybackSpeed(next)
                                toast("播放倍速 $next×")
                            },
                            onCopyUrl = { ClipboardMonitor.writeSilently(context, currentUrl); toast("已复制当前直播流地址") },
                            onCopyRoom = { ClipboardMonitor.writeSilently(context, currentTitle); toast("已复制房间号 $currentTitle") },
                            onRecToggle = {
                                val s = streams.firstOrNull { it.url == currentUrl }
                                if (s == null) toast("当前片源不是直播流")
                                else if (activeRecs.containsKey(s.url)) stopRec(s.url)
                                else startRec(listOf(s))
                            },
                            onPip = { enterPip() },
                            onRotate = {
                                landscape = !landscape
                                requestedOrientation = if (landscape) ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
                                else ActivityInfo.SCREEN_ORIENTATION_SENSOR
                                toast(if (landscape) "已切换横屏 · 支持旋转" else "已恢复竖屏")
                            },
                            onFullscreen = {
                                landscape = !landscape
                                requestedOrientation = if (landscape) ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
                                else ActivityInfo.SCREEN_ORIENTATION_SENSOR
                                toast(if (landscape) "已全屏横屏" else "已退出全屏")
                            },
                            onBright = {
                                val lp = window.attributes
                                val cur = lp.screenBrightness.takeIf { it > 0 } ?: 0.5f
                                lp.screenBrightness = (cur + 0.15f).coerceIn(0.15f, 1f)
                                window.attributes = lp
                                toast("亮度 ${(lp.screenBrightness * 100).toInt()}%")
                            },
                            onVolume = {
                                val am = getSystemService(Context.AUDIO_SERVICE) as AudioManager
                                am.adjustSuggestedStreamVolume(AudioManager.ADJUST_RAISE, AudioManager.STREAM_MUSIC, AudioManager.FLAG_SHOW_UI)
                            }
                        )
                    }
                    "settings" -> SettingsScreen(
                        accent = accent, theme = theme,
                        autoScan = autoScan, lowLatency = lowLatency, reconnect = reconnect,
                        hardware = hardware, autoPaste = autoPaste, bgRecord = bgRecord,
                        autoFollow = autoFollow, showRecBanner = showBanner, recDir = recDir,
                        onTheme = { v -> currentTheme = v; Prefs.setTheme(context, v); toast("主题已切换") },
                        onAutoScan = { v -> autoScan = v; Prefs.setAutoScan(context, v) },
                        onLowLatency = { v -> lowLatency = v; Prefs.setLowLatency(context, v) },
                        onReconnect = { v -> reconnect = v; Prefs.setReconnect(context, v) },
                        onHardware = { v -> hardware = v; Prefs.setHardwareDecode(context, v) },
                        onAutoPaste = { v -> autoPaste = v; Prefs.setAutoPaste(context, v) },
                        onBgRecord = { v -> bgRecord = v; Prefs.setBgRecord(context, v); if (!v) RecordService.stopAll(context) },
                        onAutoFollow = { v ->
                            autoFollow = v; Prefs.setAutoFollow(context, v)
                            recTargets().forEach { RecordService.onFollowChanged(context, it) }
                        },
                        onShowRecBanner = { v -> showBanner = v; Prefs.setShowRecBanner(context, v) },
                        onGoRecord = { setTab("record") }
                    )
                }

                // 可选右下角录制小胶囊（默认关闭，状态默认显示在底部「录制」角标）
                if (showBanner && activeRecs.isNotEmpty()) {
                    val maxDur = activeRecs.values.maxOfOrNull { (now - it.startedAt).coerceAtLeast(0) } ?: 0L
                    Row(
                        Modifier.align(Alignment.BottomEnd).padding(end = 12.dp, bottom = 92.dp)
                            .clip(RoundedCornerShape(20.dp))
                            .background(Color(0xFF7F1D3D).copy(alpha = 0.94f))
                            .border(1.dp, PulseColors.Live, RoundedCornerShape(20.dp))
                            .clickable { setTab("record") }.padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(Modifier.size(6.dp).clip(RoundedCornerShape(50)).background(PulseColors.Live))
                        Spacer(Modifier.width(6.dp))
                        Text("录制中 · ${activeRecs.size} 路", color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.width(6.dp))
                        Text(formatDuration(maxDur), color = Color(0xFFFDA4AF), fontSize = 9.5.sp)
                    }
                }

                if (toastText.isNotEmpty()) {
                    Text(toastText, color = Color.White, fontSize = 11.5.sp,
                        modifier = Modifier.align(Alignment.TopCenter).padding(top = 12.dp)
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
