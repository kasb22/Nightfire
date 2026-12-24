package com.pulse.video.ui.screens

import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.foundation.rememberScrollState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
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
fun LocalScreen(
    accent: Color,
    onPlay: (Uri, String) -> Unit
) {
    val context = LocalContext.current
    var videos by remember { mutableStateOf(listOf<LocalVideo>()) }
    var filter by remember { mutableStateOf("全部") }
    var scanning by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    suspend fun doScan() {
        scanning = true
        videos = runCatching { VideoScanner.scan(context) }.getOrDefault(emptyList<LocalVideo>())
        scanning = false
    }

    LaunchedEffect(Unit) {
        if (Prefs.autoScan(context)) doScan()
    }
    DisposableEffect(Unit) {
        val observer = VideoScanner.registerObserver(context) {
            if (Prefs.autoScan(context)) scope.launch { doScan() }
        }
        onDispose { context.contentResolver.unregisterContentObserver(observer) }
    }

    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) onPlay(uri, queryName(context, uri) ?: "本地视频")
    }

    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("STREAM LIBRARY", color = accent, fontSize = 9.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp)
                Text("本地视频", color = PulseColors.Text, fontSize = 21.sp, fontWeight = FontWeight.Bold)
            }
            ActionChip(if (scanning) "扫描中…" else "刷新", accent) { scope.launch { doScan() } }
            Spacer(Modifier.width(6.dp))
            ActionChip("选文件", accent) { pick.launch(arrayOf("video/*")) }
        }
        Spacer(Modifier.height(6.dp))
        Text("自动检索 MediaStore 视频 · 支持 ${VideoScanner.SUPPORTED_EXT.joinToString("/") { it.uppercase() }}",
            color = PulseColors.Muted, fontSize = 10.sp)

        Row(
            Modifier.fillMaxWidth().padding(top = 12.dp).horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            val exts = listOf("全部") + VideoScanner.SUPPORTED_EXT.map { it.uppercase() }
            exts.forEach { ext ->
                ActionChip(ext, accent, active = filter == ext) { filter = ext }
            }
        }

        val shown = if (filter == "全部") videos else videos.filter { it.ext == filter }
        SectionTitle("共 ${shown.size} 个视频",
            trailing = { Text("点击即播", color = PulseColors.Muted, fontSize = 10.sp) })

        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(shown, key = { it.id }) { v ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(PulseColors.Surface2)
                        .border(1.dp, PulseColors.Line, RoundedCornerShape(12.dp))
                        .clickable { onPlay(v.uri, v.name) }
                        .padding(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(accent.copy(alpha = 0.14f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Rounded.PlayArrow, null, tint = accent)
                    }
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(v.name, color = PulseColors.Text, fontSize = 12.sp, maxLines = 1, fontWeight = FontWeight.Medium)
                        Spacer(Modifier.height(3.dp))
                        Text(
                            "${formatBytes(v.sizeBytes)} · ${formatDuration(v.durationMs)} · ${v.relativePath}",
                            color = PulseColors.Muted, fontSize = 9.5.sp, maxLines = 1
                        )
                    }
                    Spacer(Modifier.width(6.dp))
                    Text(v.ext, color = accent, fontSize = 9.sp, fontWeight = FontWeight.Bold,
                        modifier = Modifier.clip(RoundedCornerShape(5.dp))
                            .background(accent.copy(alpha = 0.12f)).padding(horizontal = 5.dp, vertical = 2.dp))
                }
            }
        }
    }
}

private fun queryName(context: Context, uri: Uri): String? {
    val cursor = context.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)
    return cursor?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
}
