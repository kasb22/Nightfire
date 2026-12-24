package com.pulse.video.ui.screens

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.documentfile.provider.DocumentFile
import com.pulse.video.data.Prefs
import com.pulse.video.data.db.RecordEntity
import com.pulse.video.data.db.StreamEntity
import com.pulse.video.recorder.ActiveRecording
import com.pulse.video.ui.theme.PulseColors

@Composable
fun RecordScreen(
    streams: List<StreamEntity>,
    history: List<RecordEntity>,
    activeRecs: Map<String, ActiveRecording>,
    accent: Color,
    onStart: (List<StreamEntity>) -> Unit,
    onStop: (String) -> Unit,
    onStopAll: () -> Unit,
    onDeleteHistory: (RecordEntity) -> Unit,
    onToast: (String) -> Unit,
    onDirChanged: (String) -> Unit = {}
) {
    val context = LocalContext.current
    var selected by remember { mutableStateOf(setOf<String>()) }
    var dirDisplay by remember { mutableStateOf(Prefs.recordDirDisplay(context)) }
    var fmt by remember { mutableStateOf(Prefs.recordFmt(context)) }
    var slice by remember { mutableStateOf(Prefs.recordSliceMin(context)) }

    val pickDir = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            context.contentResolver.takePersistableUriPermission(
                uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            )
            val display = DocumentFile.fromTreeUri(context, uri)?.name ?: "自定义目录"
            Prefs.setRecordDir(context, uri, "$display/")
            dirDisplay = "$display/"
            onDirChanged("$display/")
            onToast("保存目录已设为 $display/")
        }
    }

    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("BACKGROUND RECORDER", color = accent, fontSize = 9.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp)
                Text("录制中心", color = PulseColors.Text, fontSize = 21.sp, fontWeight = FontWeight.Bold)
            }
            Text(if (activeRecs.isEmpty()) "就绪" else "${activeRecs.size} 路录制中",
                color = if (activeRecs.isEmpty()) PulseColors.Muted else PulseColors.Live,
                fontSize = 10.sp, fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.height(8.dp))
        NoticeCard("后台服务独立录制，切换页面或锁屏不中断；勾选多路一键批量录制。RTMP 输出 FLV，RTSP 输出 TS，HLS 沿用所选格式。")

        Spacer(Modifier.height(8.dp))
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(PulseColors.Surface2)
                .border(1.dp, PulseColors.Line, RoundedCornerShape(12.dp)).padding(11.dp)
        ) {
            Text("录制保存地址", color = PulseColors.Muted, fontSize = 10.sp)
            Spacer(Modifier.height(5.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(dirDisplay, color = PulseColors.Text, fontSize = 10.5.sp, modifier = Modifier.weight(1f), maxLines = 1)
                ActionChip("选择目录", accent) { pickDir.launch(null) }
            }
            Spacer(Modifier.height(9.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                Text("格式", color = PulseColors.Muted, fontSize = 10.sp, modifier = Modifier.align(Alignment.CenterVertically))
                listOf("ts", "mp4", "flv").forEach { f ->
                    ActionChip(f.uppercase(), accent, active = fmt == f) {
                        fmt = f; Prefs.setRecordFmt(context, f)
                    }
                }
                Spacer(Modifier.width(4.dp))
                listOf(0, 30, 60).forEach { m ->
                    ActionChip(if (m == 0) "不分片" else "${m}分", accent, active = slice == m) {
                        slice = m; Prefs.setRecordSliceMin(context, m)
                    }
                }
            }
        }

        SectionTitle("批量录制", trailing = { Text("已选 ${selected.size} 路", color = PulseColors.Muted, fontSize = 10.sp) })
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
            ActionChip("全选在线", accent) { selected = streams.filter { it.online }.map { it.url }.toSet() }
            ActionChip("全选", accent) { selected = streams.map { it.url }.toSet() }
            ActionChip("清空选择", accent) { selected = emptySet() }
            ActionChip("批量开始", PulseColors.Live, active = true) {
                val targets = streams.filter { it.url in selected || (selected.isEmpty() && it.online) }
                if (targets.isNotEmpty()) onStart(targets) else onToast("没有可开始录制的流")
            }
            ActionChip("全部停止", PulseColors.Muted) { onStopAll() }
        }
        Spacer(Modifier.height(8.dp))

        LazyColumn(verticalArrangement = Arrangement.spacedBy(7.dp)) {
            items(streams, key = { it.url }) { s ->
                val rec = activeRecs[s.url]
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
                        .background(if (rec != null) PulseColors.Surface3 else PulseColors.Surface2)
                        .border(1.dp, if (rec != null) PulseColors.Live.copy(alpha = 0.5f) else PulseColors.Line, RoundedCornerShape(10.dp))
                        .padding(9.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        Modifier.size(17.dp).clip(RoundedCornerShape(5.dp))
                            .background(if (s.url in selected) accent else Color.Transparent)
                            .border(1.dp, if (s.url in selected) accent else PulseColors.Line, RoundedCornerShape(5.dp))
                            .clickable {
                                selected = if (s.url in selected) selected - s.url else selected + s.url
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        if (s.url in selected) Text("✓", color = Color(0xFF04101B), fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    }
                    Spacer(Modifier.width(8.dp))
                    Column(Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(s.name, color = PulseColors.Text, fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                            Spacer(Modifier.width(5.dp))
                            ProtocolTag(s.protocol, accent)
                            Spacer(Modifier.width(4.dp))
                            OnlineBadge(s.online)
                        }
                        Text(rec?.fileName ?: "$dirDisplay${s.name}_时间戳.$fmt",
                            color = PulseColors.Muted, fontSize = 8.5.sp, maxLines = 1)
                    }
                    if (rec != null) {
                        Column(horizontalAlignment = Alignment.End) {
                            Text("REC", color = PulseColors.Live, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                            Text(formatBytes(rec.bytes), color = PulseColors.Muted, fontSize = 8.5.sp)
                        }
                        Spacer(Modifier.width(6.dp))
                        ActionChip("■ 停止", PulseColors.Live, active = true) { onStop(s.url) }
                    } else {
                        ActionChip("● 录制", accent) { onStart(listOf(s)) }
                    }
                }
            }
            item {
                SectionTitle("录制记录", trailing = { Text("${history.size} 个文件", color = PulseColors.Muted, fontSize = 10.sp) })
            }
            items(history, key = { it.id }) { h ->
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(PulseColors.Surface2)
                        .border(1.dp, PulseColors.Line, RoundedCornerShape(10.dp)).padding(9.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(h.fileName, color = PulseColors.Text, fontSize = 10.5.sp, maxLines = 1)
                        Text("${h.path} · ${formatBytes(h.sizeBytes)}", color = PulseColors.Muted, fontSize = 8.5.sp, maxLines = 1)
                    }
                    ActionChip("删除", PulseColors.Muted) { onDeleteHistory(h) }
                }
            }
            item { Spacer(Modifier.height(60.dp)) }
        }
    }
}
