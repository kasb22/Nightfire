package com.pulse.video.ui.screens

import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pulse.video.data.StreamTools
import com.pulse.video.data.db.StreamEntity
import com.pulse.video.recorder.ActiveRecording
import com.pulse.video.ui.theme.PulseColors

@Composable
fun StreamScreen(
    streams: List<StreamEntity>,
    accent: Color,
    autoPaste: Boolean,
    activeRecs: Map<String, ActiveRecording>,
    recList: Set<String>,
    onAdd: (String) -> Unit,
    onPlay: (StreamEntity) -> Unit,
    onToggleFav: (StreamEntity) -> Unit,
    onCopy: (String, String) -> Unit,
    onRecheck: () -> Unit,
    onCopyOnline: () -> Unit,
    onRecToggle: (StreamEntity) -> Unit,
    onGoFavorites: () -> Unit,
    onSetAutoPaste: (Boolean) -> Unit,
    onBatchImport: (List<String>) -> Unit
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    var input by remember { mutableStateOf(TextFieldValue("")) }
    var pasteDialog by remember { mutableStateOf(false) }
    var pasteText by remember { mutableStateOf("") }
    val proto = StreamTools.detectProtocol(input.text)
    val room = if (input.text.isNotBlank()) StreamTools.extractRoom(input.text) else ""
    val onlineCount = streams.count { it.online }

    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("STREAM INPUT", color = accent, fontSize = 9.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp)
                Text("直播流", color = PulseColors.Text, fontSize = 21.sp, fontWeight = FontWeight.Bold)
            }
            ActionChip("收藏夹 ›", accent) { onGoFavorites() }
        }
        Spacer(Modifier.height(10.dp))

        // 输入卡片
        Column(
            Modifier.fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(PulseColors.Surface2)
                .border(1.dp, PulseColors.Line, RoundedCornerShape(14.dp))
                .padding(12.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("粘贴直播流地址", color = PulseColors.Text, fontSize = 11.5.sp, fontWeight = FontWeight.Medium)
                Spacer(Modifier.width(8.dp))
                ProtocolTag(if (proto == "UNKNOWN") "待输入" else proto, accent)
            }
            Spacer(Modifier.height(8.dp))
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(9.dp)).background(PulseColors.Surface)
                    .border(1.dp, PulseColors.Line, RoundedCornerShape(9.dp)).padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                BasicTextField(
                    value = input, onValueChange = { input = it },
                    modifier = Modifier.weight(1f).padding(vertical = 10.dp),
                    singleLine = true,
                    textStyle = androidx.compose.ui.text.TextStyle(color = PulseColors.Text, fontSize = 10.5.sp),
                    decorationBox = { inner ->
                        if (input.text.isEmpty()) Text("m3u8 / rtmp:// / rtsp:// 直接播放", color = PulseColors.Muted, fontSize = 10.5.sp)
                        inner()
                    }
                )
                Spacer(Modifier.width(6.dp))
                Text("播放", color = accent, fontSize = 11.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.clip(RoundedCornerShape(7.dp)).background(accent.copy(alpha = 0.16f))
                        .clickable {
                            val url = input.text.trim()
                            if (url.isNotBlank()) { onAdd(url); onPlay(StreamEntity(url, room, proto)) }
                        }.padding(horizontal = 10.dp, vertical = 6.dp))
            }
            if (room.isNotEmpty()) {
                Spacer(Modifier.height(6.dp))
                Text("识别房间号：$room", color = accent, fontSize = 10.sp)
            }
            Spacer(Modifier.height(9.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                ActionChip("自动粘贴：${if (autoPaste) "开" else "关"}", accent, active = autoPaste) {
                    onSetAutoPaste(!autoPaste)
                }
                ActionChip("剪贴板批量导入", accent) {
                    val text = readClipboard(context)
                    val urls = StreamTools.parseUrls(text.orEmpty())
                    if (urls.isNotEmpty()) onBatchImport(urls) else pasteDialog = true
                }
                ActionChip("粘贴文本导入", accent) { pasteDialog = true }
            }
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                ActionChip("HLS 示例", accent) { input = TextFieldValue("https://test-streams.mux.dev/x36xhzz/x36xhzz.m3u8") }
                ActionChip("RTMP 示例", accent) { input = TextFieldValue("rtmp://live.example.com/live/room_88213") }
                ActionChip("RTSP 示例", accent) { input = TextFieldValue("rtsp://192.168.1.8:554/live/cam_40921") }
            }
        }

        SectionTitle("播放列表", trailing = {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("复制在线($onlineCount)", color = accent, fontSize = 10.sp,
                    modifier = Modifier.clickable { onCopyOnline() })
                Text("刷新状态", color = PulseColors.Muted, fontSize = 10.sp,
                    modifier = Modifier.clickable { onRecheck() })
            }
        })
        Text("$onlineCount 在线 · ${streams.size - onlineCount} 离线/检测 · 在线优先排列",
            color = PulseColors.Muted, fontSize = 9.5.sp)

        Spacer(Modifier.height(8.dp))
        LazyVerticalGrid(
            columns = GridCells.Fixed(2),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 90.dp),
            verticalArrangement = Arrangement.spacedBy(9.dp),
            horizontalArrangement = Arrangement.spacedBy(9.dp),
            modifier = Modifier.fillMaxWidth().weight(1f)
        ) {
            items(streams, key = { it.url }) { s ->
                StreamCard(
                    s = s, accent = accent, recording = activeRecs.containsKey(s.url),
                    inRecList = s.url in recList,
                    onPlay = { onPlay(s) }, onFav = { onToggleFav(s) },
                    onCopyUrl = { onCopy("直播流地址", s.url) },
                    onCopyRoom = { onCopy("房间号", s.name) },
                    onRec = { onRecToggle(s) }
                )
            }
        }
    }

    if (pasteDialog) {
        AlertDialog(
            onDismissRequest = { pasteDialog = false },
            title = { Text("从剪贴板 / 文本批量导入", color = PulseColors.Text, fontSize = 15.sp) },
            text = {
                Column {
                    Text("粘贴一条或多条地址，支持 m3u8 / rtmp:// / rtsp://，自动去重并识别房间号",
                        color = PulseColors.Muted, fontSize = 10.5.sp)
                    Spacer(Modifier.height(8.dp))
                    BasicTextField(
                        value = pasteText, onValueChange = { pasteText = it },
                        modifier = Modifier.fillMaxWidth().height(130.dp).clip(RoundedCornerShape(8.dp))
                            .background(PulseColors.Surface).border(1.dp, PulseColors.Line, RoundedCornerShape(8.dp))
                            .padding(9.dp),
                        textStyle = androidx.compose.ui.text.TextStyle(color = PulseColors.Text, fontSize = 10.5.sp),
                        decorationBox = { inner ->
                            if (pasteText.isEmpty()) Text("在此按 Ctrl+V 粘贴…", color = PulseColors.Muted, fontSize = 10.5.sp)
                            inner()
                        }
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val urls = StreamTools.parseUrls(pasteText)
                    if (urls.isNotEmpty()) onBatchImport(urls)
                    pasteText = ""; pasteDialog = false
                }) { Text("批量导入", color = accent) }
            },
            dismissButton = {
                TextButton(onClick = {
                    val text = readClipboard(context)
                    if (text != null) pasteText = text
                }) { Text("读取剪贴板", color = PulseColors.Muted) }
            }
        )
    }
}

@Composable
private fun StreamCard(
    s: StreamEntity,
    accent: Color,
    recording: Boolean,
    inRecList: Boolean,
    onPlay: () -> Unit,
    onFav: () -> Unit,
    onCopyUrl: () -> Unit,
    onCopyRoom: () -> Unit,
    onRec: () -> Unit
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val hash = s.url.hashCode()
    val c1 = Color.hsv((hash and 0xFF).toFloat() / 255f * 60f + 185f, 0.55f, 0.35f)
    val c2 = Color.hsv((hash ushr 8 and 0xFF).toFloat() / 255f * 60f + 215f, 0.65f, 0.16f)
    Column(
        Modifier.fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(PulseColors.Surface2)
            .border(1.dp, if (recording) PulseColors.Live.copy(alpha = 0.6f) else PulseColors.Line, RoundedCornerShape(12.dp))
    ) {
        Box(
            Modifier.fillMaxWidth().height(76.dp)
                .background(Brush.linearGradient(listOf(c1, c2)))
                .clickable(onClick = onPlay)
        ) {
            Row(Modifier.align(Alignment.TopStart).padding(6.dp), verticalAlignment = Alignment.CenterVertically) {
                OnlineBadge(s.online)
                Spacer(Modifier.width(4.dp))
                if (recording) {
                    Text("REC", color = Color.White, fontSize = 8.sp, fontWeight = FontWeight.Bold,
                        modifier = Modifier.clip(RoundedCornerShape(4.dp)).background(PulseColors.Live).padding(horizontal = 4.dp, vertical = 1.dp))
                }
            }
            Icon(Icons.Rounded.Star, null, tint = if (s.favorite) Color(0xFFFBBF24) else Color.White.copy(alpha = 0.75f),
                modifier = Modifier.align(Alignment.TopEnd).padding(6.dp).size(17.dp).clickable(onClick = onFav))
            Text(s.name, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold,
                maxLines = 1, modifier = Modifier.align(Alignment.Center).padding(horizontal = 8.dp))
        }
        Column(Modifier.padding(horizontal = 7.dp, vertical = 6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                ProtocolTag(s.protocol, accent)
                Spacer(Modifier.width(4.dp))
                Text("房间号", color = PulseColors.Muted, fontSize = 8.5.sp, maxLines = 1)
                val fs = com.pulse.video.data.Prefs.followState(context, s.url)
                if (fs != com.pulse.video.data.Prefs.FOLLOW_DEFAULT) {
                    val tagColor = if (fs == com.pulse.video.data.Prefs.FOLLOW_AUTO) accent else Color(0xFFFBBF24)
                    Spacer(Modifier.width(4.dp))
                    Text(if (fs == com.pulse.video.data.Prefs.FOLLOW_AUTO) "自动" else "仅本场",
                        color = tagColor, fontSize = 8.sp, fontWeight = FontWeight.Bold,
                        modifier = Modifier.clip(RoundedCornerShape(4.dp))
                            .background(tagColor.copy(alpha = 0.12f)).padding(horizontal = 3.dp, vertical = 1.dp))
                }
            }
            Text(s.url, color = PulseColors.Muted, fontSize = 7.5.sp, maxLines = 1)
            Spacer(Modifier.height(5.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                MiniBtn("复制流", false, accent, onCopyUrl, Modifier.weight(1f))
                MiniBtn("房间号", false, accent, onCopyRoom, Modifier.weight(1f))
                MiniBtn(if (recording) "■ 停止" else if (inRecList) "● 继续录" else "● 录制",
                    recording || inRecList, PulseColors.Live, onRec, Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun MiniBtn(
    text: String, active: Boolean, color: Color, onClick: () -> Unit, modifier: Modifier = Modifier
) {
    Text(text, color = if (active) color else PulseColors.Muted, fontSize = 8.5.sp, fontWeight = FontWeight.Medium,
        modifier = modifier.clip(RoundedCornerShape(6.dp))
            .background(if (active) color.copy(alpha = 0.14f) else PulseColors.Surface)
            .clickable(onClick = onClick)
            .padding(vertical = 4.dp, horizontal = 2.dp),
        maxLines = 1)
}

private fun readClipboard(context: android.content.Context): String? =
    runCatching {
        val cm = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
        cm.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.text?.toString()
    }.getOrNull()
