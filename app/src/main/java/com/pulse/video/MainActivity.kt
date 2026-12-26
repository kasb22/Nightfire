package com.pulse.video

import android.Manifest
import android.content.Context
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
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
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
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
import com.pulse.video.data.PreviewStore
import com.pulse.video.data.StreamProbe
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
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.guava.await
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicBoolean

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
    var checkingStatus by mutableStateOf(false)
        private set
    var localFolder by mutableStateOf<String?>(null)
        private set
    var landscape by mutableStateOf(false)
        private set
    var playerBrightness by mutableStateOf(0.8f)
        private set
    var playerVolume by mutableStateOf(0.7f)
        private set

    /** 全局页面栈：根页 3 秒内连按两次系统返回退出应用；二级页逐级退回；播放页返回只退出播放 */
    private val pageStack: SnapshotStateList<String> = mutableStateListOf("local")
    private var lastBackAt = 0L
    private val autoProbeRunning = AtomicBoolean(false)

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { /* 结果不影响启动，媒体库未授权时可用 SAF 选文件 */ }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        currentTheme = Prefs.theme(this)
        playerBrightness = window.attributes.screenBrightness.takeIf { it > 0f } ?: 0.8f
        runCatching {
            val am = getSystemService(Context.AUDIO_SERVICE) as AudioManager
            val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
            playerVolume = am.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat() / max
        }
        enableEdgeToEdge()
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() = handleSystemBack()
        })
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
                val r = StreamProbe.check(this@MainActivity, url, wasOnline = false)
                dao.setOnline(url, r.online)
                r.preview?.let { PreviewStore.save(this@MainActivity, url, it) }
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

    private fun applyOrientation(page: String) {
        if (page != "player") landscape = false
        requestedOrientation = when {
            page == "player" && landscape -> ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
            page == "player" -> ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            else -> ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
    }

    private fun toggleRotate() {
        landscape = !landscape
        applyOrientation("player")
        toast(if (landscape) "已切换横屏 · 支持旋转" else "已恢复竖屏")
    }

    private fun setBrightness(v: Float) {
        playerBrightness = v.coerceIn(0.15f, 1f)
        runCatching {
            val lp = window.attributes
            lp.screenBrightness = playerBrightness
            window.attributes = lp
        }
    }

    private fun setVolume(v: Float) {
        playerVolume = v.coerceIn(0f, 1f)
        runCatching {
            val am = getSystemService(Context.AUDIO_SERVICE) as AudioManager
            val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
            am.setStreamVolume(
                AudioManager.STREAM_MUSIC,
                (playerVolume * max).toInt().coerceIn(0, max),
                0
            )
        }
    }

    /** 底部导航：重置页面栈到目标根页 */
    private fun navigateTab(name: String) {
        if (pageStack.lastOrNull() == "player" && name != "player") stopPlayback()
        while (pageStack.size > 1) pageStack.removeAt(pageStack.lastIndex)
        pageStack[0] = name
        if (name != "local-folder") localFolder = null
        applyOrientation(name)
    }

    /** 进入二级页 / 播放页 */
    private fun pushPage(name: String) {
        if (pageStack.lastOrNull() == "player" && name != "player") stopPlayback()
        if (pageStack.lastOrNull() != name) pageStack.add(name)
        applyOrientation(name)
    }

    /** 系统返回：弹栈；根页面 3 秒内连按两次退出 */
    private fun handleSystemBack() {
        if (pageStack.size > 1) {
            val top = pageStack.removeAt(pageStack.lastIndex)
            if (top == "player") stopPlayback()
            if (top == "local-folder") localFolder = null
            applyOrientation(pageStack.last())
            return
        }
        val now = System.currentTimeMillis()
        if (now - lastBackAt <= 3000) {
            lastBackAt = 0L
            finish()
        } else {
            lastBackAt = now
            toast("再点一次退出应用")
        }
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

        val tab = pageStack.lastOrNull() ?: "local"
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
                if (now - lastCheck > 45_000 && autoProbeRunning.compareAndSet(false, true)) {
                    lastCheck = now
                    scope.launch(Dispatchers.IO) {
                        try {
                            val all = db.streamDao().observeAll().first()
                            all.forEach { s ->
                                val r = StreamProbe.check(context, s.url, wasOnline = s.online, timeoutMs = 6500)
                                if (!r.timedOut) {
                                    db.streamDao().setOnline(s.url, r.online)
                                    if (!r.online) PreviewStore.delete(context, s.url)
                                }
                                r.preview?.let { PreviewStore.save(context, s.url, it) }
                            }
                        } catch (_: Exception) {
                        } finally {
                            autoProbeRunning.set(false)
                        }
                    }
                }
            }
        }
        // 能成功播放即证明直播间在线，及时纠正探测偶发误判
        LaunchedEffect(playing, currentUrl) {
            if (playing && currentUrl.isNotEmpty()) {
                runCatching {
                    val u = currentUrl
                    withContext(Dispatchers.IO) {
                        val s = db.streamDao().find(u)
                        if (s != null && !s.online) db.streamDao().setOnline(u, true)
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

        fun addStream(url: String) {
            val proto = StreamTools.detectProtocol(url)
            if (proto == "UNKNOWN") { toast("无法识别协议，仅支持 m3u8 / rtmp:// / rtsp://"); return }
            val entity = StreamEntity(url, StreamTools.extractRoom(url), proto)
            scope.launch(Dispatchers.IO) {
                db.streamDao().insert(entity)
                val r = StreamProbe.check(context, url, wasOnline = false)
                db.streamDao().setOnline(url, r.online)
                r.preview?.let { PreviewStore.save(context, url, it) }
            }
        }

        fun playStream(s: StreamEntity, from: String = "stream") {
            playMedia(s.url, s.name, isLive = true)
            pushPage("player")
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

        /** 卡片「● 录制」：仅提示且按钮不变态；已在列表或离线不启动 */
        fun requestRecordFromCard(s: StreamEntity) {
            if (s.url in recList) { toast("该直播已加入录制列表"); return }
            if (!s.online) { toast("该直播已下线"); return }
            startRec(listOf(s))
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

        /** 刷新状态：按真实网络探测重测全部直播间，在线置顶 */
        fun recheckAll() {
            checkingStatus = true
            toast("正在刷新全部直播间状态…")
            scope.launch(Dispatchers.IO) {
                val all = PulseApp.db(context).streamDao().observeAll().first()
                all.forEach { s ->
                    val r = StreamProbe.check(context, s.url, wasOnline = s.online)
                    val online = if (r.timedOut) s.online else r.online
                    db.streamDao().setOnline(s.url, online)
                    if (!online) PreviewStore.delete(context, s.url)
                    r.preview?.let { PreviewStore.save(context, s.url, it) }
                }
                withContext(Dispatchers.Main) {
                    checkingStatus = false
                    toast("已刷新 ${all.size} 条直播流状态 · 在线房间已置顶")
                }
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
                if (tab != "player") {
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
                                    modifier = Modifier.clickable { navigateTab(key) }.padding(horizontal = 4.dp)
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
            }
        ) { pad ->
            Box(Modifier.fillMaxSize().padding(pad)) {
                when (tab) {
                    "local", "local-folder" -> LocalScreen(
                        accent = accent,
                        currentFolder = localFolder,
                        onFolderChange = { folder ->
                            localFolder = folder
                            if (folder != null) pushPage("local-folder")
                        },
                        onFolderBack = { handleSystemBack() },
                        onPlay = { uri, name ->
                            playMedia(uri.toString(), name, isLive = false)
                            pushPage("player")
                        }
                    )
                    "stream" -> StreamScreen(
                        streams = streams, accent = accent, autoPaste = autoPaste,
                        statusChecking = checkingStatus,
                        onAdd = { addStream(it) },
                        onPlay = { playStream(it) },
                        onToggleFav = { scope.launch { db.streamDao().setFavorite(it.url, !it.favorite) } },
                        onCopy = { label, text -> ClipboardMonitor.writeSilently(context, text); toast("已复制$label") },
                        onRecheck = { recheckAll() }, onCopyOnline = { copyOnline() },
                        onRec = { requestRecordFromCard(it) },
                        onGoFavorites = { pushPage("favorites") },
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
                                    val r = StreamProbe.check(context, url, wasOnline = false)
                                    db.streamDao().setOnline(url, r.online)
                                    r.preview?.let { PreviewStore.save(context, url, it) }
                                    withContext(Dispatchers.Main) { toast("已加入收藏") }
                                }
                            }
                        }
                    )
                    "favorites" -> FavoritesScreen(
                        favorites = favorites, accent = accent,
                        onBack = { handleSystemBack() },
                        onPlay = { playStream(it, from = "favorites") },
                        onToggleFav = { scope.launch { db.streamDao().setFavorite(it.url, false) } },
                        onCopy = { label, text -> ClipboardMonitor.writeSilently(context, text); toast("已复制$label") },
                        onRec = { requestRecordFromCard(it) }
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
                            brightness = playerBrightness,
                            volume = playerVolume,
                            onBack = { handleSystemBack() },
                            onTogglePlay = {
                                controller?.let { c -> if (c.isPlaying) c.pause() else c.play() }
                            },
                            onSeek = { p ->
                                controller?.let { c ->
                                    val d = c.duration
                                    if (d > 0 && d != Long.MAX_VALUE) c.seekTo((d * p).toLong())
                                }
                            },
                            onCopyUrl = { ClipboardMonitor.writeSilently(context, currentUrl); toast("已复制当前直播流地址") },
                            onCopyRoom = { ClipboardMonitor.writeSilently(context, currentTitle); toast("已复制房间号 $currentTitle") },
                            onInfo = {
                                toast("${if (proto == "UNKNOWN") "LOCAL" else proto} · ${if (currentIsLive) "低延迟直播" else "点播"} · $currentTitle")
                            },
                            onRecToggle = {
                                val s = streams.firstOrNull { it.url == currentUrl }
                                if (s == null) toast("当前片源不是直播流")
                                else if (activeRecs.containsKey(s.url)) stopRec(s.url)
                                else startRec(listOf(s))
                            },
                            onRotate = { toggleRotate() },
                            onBrightness = { setBrightness(it) },
                            onVolume = { setVolume(it) },
                            onCapturePreview = { bmp ->
                                if (currentUrl.isNotEmpty()) PreviewStore.save(context, currentUrl, bmp)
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
                        onGoRecord = { navigateTab("record") }
                    )
                }

                // 可选右下角录制小胶囊（默认关闭，状态默认显示在底部「录制」角标）
                if (showBanner && activeRecs.isNotEmpty() && tab != "player") {
                    val maxDur = activeRecs.values.maxOfOrNull { (now - it.startedAt).coerceAtLeast(0) } ?: 0L
                    Row(
                        Modifier.align(Alignment.BottomEnd).padding(end = 12.dp, bottom = 92.dp)
                            .clip(RoundedCornerShape(20.dp))
                            .background(Color(0xFF7F1D3D).copy(alpha = 0.94f))
                            .border(1.dp, PulseColors.Live, RoundedCornerShape(20.dp))
                            .clickable { navigateTab("record") }.padding(horizontal = 10.dp, vertical = 6.dp),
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

    override fun onDestroy() {
        controller?.release()
        controller = null
        super.onDestroy()
    }
}
