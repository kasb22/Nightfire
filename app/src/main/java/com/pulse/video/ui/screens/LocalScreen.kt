package com.pulse.video.ui.screens

import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Autorenew
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pulse.video.data.LocalVideo
import com.pulse.video.data.Prefs
import com.pulse.video.data.VideoScanner
import com.pulse.video.ui.theme.PulseColors
import kotlinx.coroutines.launch

@Composable
private fun rememberThumb(id: Long): ImageBitmap? {
    val context = LocalContext.current
    return produceState<ImageBitmap?>(initialValue = null, id) {
        value = runCatching { VideoScanner.thumbnail(context, id)?.asImageBitmap() }.getOrNull()
    }.value
}

@Composable
fun LocalScreen(
    accent: Color,
    currentFolder: String?,
    onFolderChange: (String?) -> Unit,
    onFolderBack: () -> Unit,
    onPlay: (Uri, String) -> Unit
) {
    val context = LocalContext.current
    var videos by remember { mutableStateOf(listOf<LocalVideo>()) }
    var filter by remember { mutableStateOf("全部") }
    var scanning by remember { mutableStateOf(false) }
    var scanProgress by remember { mutableStateOf(0f) }
    val scope = rememberCoroutineScope()
    val spin by rememberInfiniteTransition().animateFloat(
        initialValue = 0f, targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(700, easing = FastOutSlowInEasing))
    )
    val barAnim by animateFloatAsState(
        targetValue = scanProgress,
        animationSpec = tween(120, easing = FastOutSlowInEasing)
    )

    suspend fun doScan(manual: Boolean = false) {
        if (scanning) return
        scanning = true
        scanProgress = 0.12f
        kotlinx.coroutines.delay(90)
        scanProgress = 0.45f
        kotlinx.coroutines.delay(90)
        videos = runCatching { VideoScanner.scan(context) }.getOrDefault(emptyList())
        scanProgress = 0.85f
        kotlinx.coroutines.delay(110)
        scanProgress = 1f
        kotlinx.coroutines.delay(180)
        scanning = false
        scanProgress = 0f
        if (manual) onFolderChange(null)
    }

    LaunchedEffect(Unit) { if (Prefs.autoScan(context)) doScan() }
    DisposableEffect(Unit) {
        val observer = VideoScanner.registerObserver(context) {
            if (Prefs.autoScan(context)) scope.launch { doScan() }
        }
        onDispose { context.contentResolver.unregisterContentObserver(observer) }
    }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) onPlay(uri, queryName(context, uri) ?: "本地视频")
    }

    val exts = listOf("全部", "MP4", "MKV", "MOV", "AVI", "TS", "其他")
    val shown = when (filter) {
        "全部" -> videos
        "其他" -> videos.filter { it.ext !in listOf("MP4", "MKV", "MOV", "AVI", "TS") }
        else -> videos.filter { it.ext == filter }
    }
    val folders = shown.groupBy { v -> v.relativePath.trim('/').ifEmpty { "本机选择" } }
        .toList().sortedByDescending { it.second.size }
    val folderVideos = currentFolder?.let { f ->
        shown.filter { it.relativePath.trim('/').ifEmpty { "本机选择" } == f }
    } ?: emptyList()

    LazyColumn(
        modifier = Modifier.fillMaxWidth(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 76.dp)
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("PULSE VIDEO", color = accent, fontSize = 9.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp)
                    Text(if (currentFolder == null) "本地视频" else currentFolder!!,
                        color = PulseColors.Text, fontSize = 21.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                }
                if (currentFolder == null) {
                    Text("MEDIASTORE", color = accent, fontSize = 9.sp, fontWeight = FontWeight.Bold,
                        modifier = Modifier.clip(RoundedCornerShape(6.dp))
                            .background(accent.copy(alpha = 0.09f))
                            .border(1.dp, accent, RoundedCornerShape(6.dp))
                            .padding(horizontal = 7.dp, vertical = 4.dp))
                }
            }
            Spacer(Modifier.height(10.dp))
        }

        if (currentFolder == null) item {
            // 扫描卡片（对齐原型 scan-card）
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(PulseColors.Surface2)
                    .border(1.dp, PulseColors.Line, RoundedCornerShape(14.dp)).padding(11.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier.size(34.dp).clip(RoundedCornerShape(8.dp)).background(accent.copy(alpha = 0.12f))
                            .border(1.dp, accent.copy(alpha = 0.35f), RoundedCornerShape(8.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Rounded.Folder, null, tint = accent, modifier = Modifier.size(18.dp))
                    }
                    Spacer(Modifier.width(9.dp))
                    Column(Modifier.weight(1f)) {
                        Text(if (scanning) "正在扫描…" else "${folders.size} 个文件夹",
                            color = PulseColors.Text, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        Text(if (scanning) "检索 MediaStore 视频集合"
                            else if (videos.isEmpty()) "自动检索手机中的视频文件"
                            else "按文件夹归类 · 自动检索完成",
                            color = PulseColors.Muted, fontSize = 9.5.sp)
                    }
                    Row(
                        Modifier.clip(RoundedCornerShape(8.dp)).background(PulseColors.Surface)
                            .border(1.dp, PulseColors.Line, RoundedCornerShape(8.dp))
                            .clickable { scope.launch { doScan(true) } }
                            .padding(horizontal = 8.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Rounded.Autorenew, null, tint = accent,
                            modifier = Modifier.size(13.dp).graphicsLayer { if (scanning) rotationZ = spin })
                        Spacer(Modifier.width(3.dp))
                        Text(if (scanning) "刷新中" else "刷新", color = accent, fontSize = 10.sp)
                    }
                    Spacer(Modifier.width(6.dp))
                    Text("选文件", color = accent, fontSize = 10.sp, fontWeight = FontWeight.Bold,
                        modifier = Modifier.clip(RoundedCornerShape(8.dp))
                            .background(accent.copy(alpha = 0.12f))
                            .border(1.dp, accent.copy(alpha = 0.6f), RoundedCornerShape(8.dp))
                            .clickable { pick.launch(arrayOf("video/*")) }
                            .padding(horizontal = 9.dp, vertical = 6.dp))
                }
                if (scanning) {
                    Spacer(Modifier.height(11.dp))
                    Box(Modifier.fillMaxWidth().height(3.dp).clip(RoundedCornerShape(2.dp))
                        .background(Color.White.copy(alpha = 0.1f))) {
                        Box(Modifier.fillMaxWidth(barAnim.coerceIn(0f, 1f)).height(3.dp)
                            .background(accent))
                    }
                }
                Spacer(Modifier.height(8.dp))
                Text("支持 ${VideoScanner.SUPPORTED_EXT.joinToString(" · ") { it.uppercase() }}",
                    color = PulseColors.Muted, fontSize = 9.sp)
            }
            Spacer(Modifier.height(10.dp))
        }

        if (currentFolder == null) item {
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(7.dp)
            ) {
                exts.forEach { ext ->
                    val active = filter == ext
                    Text(ext, color = if (active) Color(0xFF04101B) else PulseColors.Muted,
                        fontSize = 10.sp, fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
                        modifier = Modifier.clip(RoundedCornerShape(8.dp))
                            .background(if (active) accent else PulseColors.Surface)
                            .border(1.dp, if (active) accent else PulseColors.Line, RoundedCornerShape(8.dp))
                            .clickable { filter = ext }
                            .padding(horizontal = 11.dp, vertical = 6.dp))
                }
            }
            Spacer(Modifier.height(8.dp))
            NoticeCard("原生端：MediaStore 自动索引 + ContentObserver 监听新增/删除，支持下拉或点击「刷新」重新扫描；未索引目录可通过「选文件」(SAF) 直接打开。支持容器格式远多于解码格式，冷门编码由 FFmpeg 软解扩展补齐。")
        }

        if (currentFolder == null) {
            item {
                SectionTitle("文件夹", trailing = {
                    Text("${shown.size} 个视频 · 点击文件夹进入", color = PulseColors.Muted, fontSize = 10.sp)
                })
            }
            if (folders.isEmpty()) {
                item {
                    Text("该格式暂无视频，试试「全部」或手动选择文件", color = PulseColors.Muted, fontSize = 10.5.sp,
                        modifier = Modifier.padding(vertical = 12.dp))
                }
            } else {
                items(folders, key = { it.first }) { (folder, list) ->
                    val first = list.first()
                    val thumb = rememberThumb(first.id)
                    Row(
                        modifier = Modifier.fillMaxWidth()
                            .clip(RoundedCornerShape(13.dp))
                            .background(PulseColors.Surface2)
                            .border(1.dp, PulseColors.Line, RoundedCornerShape(13.dp))
                            .clickable { onFolderChange(folder) }
                            .padding(9.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        MediaThumb(folder, 92.dp, 58.dp, bitmap = thumb, count = list.size,
                            showPlay = true, playSize = 24.dp, radius = 10.dp)
                        Spacer(Modifier.width(11.dp))
                        Column(Modifier.weight(1f)) {
                            Text(folder, color = PulseColors.Text, fontSize = 12.sp, maxLines = 1, fontWeight = FontWeight.Bold)
                            Spacer(Modifier.height(3.dp))
                            Text("${list.size} 个视频 · ${first.name}", color = PulseColors.Muted, fontSize = 9.5.sp, maxLines = 1)
                        }
                        Text("›", color = accent, fontSize = 18.sp)
                    }
                    Spacer(Modifier.height(8.dp))
                }
            }
        } else {
            item {
                Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("‹ 返回本地视频", color = accent, fontSize = 11.sp, fontWeight = FontWeight.Bold,
                        modifier = Modifier.clickable { onFolderBack() }.padding(vertical = 5.dp))
                    Spacer(Modifier.weight(1f))
                    Text("FOLDER", color = accent, fontSize = 9.sp, fontWeight = FontWeight.Bold,
                        modifier = Modifier.clip(RoundedCornerShape(6.dp))
                            .background(accent.copy(alpha = 0.09f))
                            .border(1.dp, accent.copy(alpha = 0.45f), RoundedCornerShape(6.dp))
                            .padding(horizontal = 7.dp, vertical = 4.dp))
                }
                Row(Modifier.fillMaxWidth().padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("FOLDER CONTENTS", color = accent, fontSize = 9.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp)
                        Text(currentFolder!!, color = PulseColors.Text, fontSize = 21.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                    }
                    Text("${folderVideos.size} 个视频", color = PulseColors.Muted, fontSize = 10.sp)
                }
            }
            if (folderVideos.isEmpty()) {
                item {
                    Text("该文件夹暂无视频", color = PulseColors.Muted, fontSize = 10.5.sp,
                        modifier = Modifier.padding(vertical = 12.dp))
                }
            } else {
                items(folderVideos, key = { it.id }) { v ->
                    val thumb = rememberThumb(v.id)
                    val meta = listOfNotNull(
                        formatBytes(v.sizeBytes),
                        formatClock(v.durationMs).takeIf { v.durationMs > 0 },
                        v.resolution.takeIf { it.isNotEmpty() }
                    ).joinToString(" · ")
                    Row(
                        modifier = Modifier.fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(PulseColors.Surface2)
                            .border(1.dp, PulseColors.Line, RoundedCornerShape(12.dp))
                            .clickable { onPlay(v.uri, v.name) }
                            .padding(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        MediaThumb(v.name, 88.dp, 52.dp, bitmap = thumb,
                            dur = formatClock(v.durationMs).takeIf { v.durationMs > 0 },
                            ext = v.ext, showPlay = true, playSize = 21.dp)
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text(v.name, color = PulseColors.Text, fontSize = 12.sp, maxLines = 1, fontWeight = FontWeight.Bold)
                            Spacer(Modifier.height(3.dp))
                            Text(meta, color = PulseColors.Muted, fontSize = 9.5.sp, maxLines = 1)
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                }
            }
        }
    }
}

private fun queryName(context: Context, uri: Uri): String? {
    val cursor = context.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)
    return cursor?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
}
