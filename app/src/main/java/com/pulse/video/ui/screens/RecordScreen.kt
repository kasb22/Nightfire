package com.pulse.video.ui.screens

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Autorenew
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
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
    waiting: Set<String>,
    recList: Set<String>,
    now: Long,
    accent: Color,
    onStart: (List<StreamEntity>) -> Unit,
    onStop: (String) -> Unit,
    onStopAll: () -> Unit,
    onRemoveFromList: (String) -> Unit,
    onCycleFollow: (StreamEntity) -> Unit,
    onResetFollow: (List<StreamEntity>) -> Unit,
    onAutoFollowDefault: (Boolean) -> Unit,
    onDeleteHistory: (RecordEntity, Boolean) -> Unit,
    onClearHistory: (Boolean) -> Unit,
    onToast: (String) -> Unit,
    onDirChanged: (String) -> Unit = {}
) {
    val context = LocalContext.current
    var selected by remember { mutableStateOf(setOf<String>()) }
    var dirDisplay by remember { mutableStateOf(Prefs.recordDirDisplay(context)) }
    var fmt by remember { mutableStateOf(Prefs.recordFmt(context)) }
    var slice by remember { mutableStateOf(Prefs.recordSliceMin(context)) }
    var autoFollow by remember { mutableStateOf(Prefs.autoFollow(context)) }
    var addDialog by remember { mutableStateOf(false) }
    var delTarget by remember { mutableStateOf<RecordEntity?>(null) }
    var clearDialog by remember { mutableStateOf(false) }

    val listItems = recList.mapNotNull { u -> streams.firstOrNull { it.url == u } }
    val hasOverride = listItems.any { Prefs.followState(context, it.url) != Prefs.FOLLOW_DEFAULT }

    val pickDir = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                )
            }
            val display = DocumentFile.fromTreeUri(context, uri)?.name ?: "自定义目录"
            Prefs.setRecordDir(context, uri, "$display/")
            dirDisplay = "$display/"
            onDirChanged("$display/")
            onToast("保存目录已设为 $display/")
        }
    }

    Column(
        Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)
    ) {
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
        NoticeCard("后台服务独立录制，切换页面或锁屏不中断；仅展示手动加入录制列表的直播流，房间号自动命名。")

        Spacer(Modifier.height(8.dp))
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(PulseColors.Surface2)
                .border(1.dp, accent.copy(alpha = 0.35f), RoundedCornerShape(12.dp)).padding(11.dp)
        ) {
            Text("自动录制 · 一场直播一个文件", color = accent, fontSize = 11.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(4.dp))
            Text("点一次「录制」即可：主播暂停/恢复（连接保持）自动续写同一文件；直播间下线自动结束并归档本场。",
                color = PulseColors.Muted, fontSize = 10.sp, lineHeight = 15.sp)
            Spacer(Modifier.height(8.dp))
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(9.dp))
                    .background(accent.copy(alpha = 0.08f))
                    .border(1.dp, accent.copy(alpha = 0.28f), RoundedCornerShape(9.dp))
                    .padding(horizontal = 10.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                androidx.compose.material3.Icon(Icons.Rounded.Autorenew, null, tint = accent, modifier = Modifier.size(15.dp))
                Spacer(Modifier.width(8.dp))
                Text("下线后自动跟录新一场（全局默认）", color = PulseColors.Text, fontSize = 11.sp,
                    fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                Switch(
                    checked = autoFollow,
                    onCheckedChange = { v ->
                        autoFollow = v; Prefs.setAutoFollow(context, v); onAutoFollowDefault(v)
                    },
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = accent, checkedTrackColor = accent.copy(alpha = 0.45f),
                        uncheckedThumbColor = PulseColors.Muted, uncheckedTrackColor = PulseColors.Line
                    )
                )
            }
            Text((if (autoFollow) "已开启：下线即归档本场；重新开播自动录新一场（两场＝两个独立文件）"
                else "已关闭：只录当前这一场，下线即停止，不再自动跟录新的一场") + " · 仅对「跟录:默认」的流生效",
                color = PulseColors.Muted, fontSize = 9.5.sp, lineHeight = 14.sp)
            Text("这是全局默认值，作用范围为「跟录＝默认」的流；下方每条流都可单独覆盖，单独设过的流不受此开关影响。",
                color = PulseColors.Muted, fontSize = 9.5.sp, lineHeight = 14.sp)
            var foldOpen by remember { mutableStateOf(false) }
            Spacer(Modifier.height(5.dp))
            Text(if (foldOpen) "效果演示（仅预览用，正式使用无需操作）⌄"
                else "效果演示（仅预览用，正式使用无需操作）›",
                color = accent, fontSize = 9.5.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.clickable { foldOpen = !foldOpen })
            if (foldOpen) {
                Spacer(Modifier.height(6.dp))
                Text("开启自动跟录：下线 → 新场开播 ＝ 2 个文件；关闭：下线即停止，只留本场 1 个文件。\n主播中途暂停但连接保持：始终写入同一文件，不切分。\n演示按钮仅用于网页原型预览，安卓端全部由后台服务自动判断执行。",
                    color = PulseColors.Muted, fontSize = 9.sp, lineHeight = 14.sp)
            }
        }

        Spacer(Modifier.height(8.dp))
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(PulseColors.Surface2)
                .border(1.dp, PulseColors.Line, RoundedCornerShape(12.dp)).padding(11.dp)
        ) {
            Text("录制文件保存地址（原生端支持系统目录授权 / 自定义路径）", color = PulseColors.Muted, fontSize = 10.sp)
            Spacer(Modifier.height(5.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.weight(1f).clip(RoundedCornerShape(8.dp)).background(PulseColors.Surface)
                        .border(1.dp, PulseColors.Line, RoundedCornerShape(8.dp))
                        .clickable { pickDir.launch(null) }
                        .padding(horizontal = 8.dp, vertical = 7.dp)
                ) {
                    Text(dirDisplay, color = PulseColors.Text, fontSize = 10.sp, maxLines = 1)
                }
                Spacer(Modifier.width(6.dp))
                ActionChip("选择目录", accent) { pickDir.launch(null) }
            }
            Spacer(Modifier.height(9.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                Text("录制格式", color = PulseColors.Muted, fontSize = 10.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.align(Alignment.CenterVertically))
                listOf("mp4" to "MP4", "ts" to "TS 分片", "flv" to "FLV").forEach { (f, label) ->
                    ActionChip(label, accent, active = fmt == f) {
                        fmt = f; Prefs.setRecordFmt(context, f)
                        onToast("录制格式已设为 ${label}，之后开始录制按此格式生成文件")
                    }
                }
                Spacer(Modifier.width(4.dp))
                listOf(0, 30, 60).forEach { m ->
                    ActionChip(if (m == 0) "不分片" else "${m} 分钟分片", accent, active = slice == m) {
                        slice = m; Prefs.setRecordSliceMin(context, m)
                    }
                }
            }
            Spacer(Modifier.height(6.dp))
            Text("格式开始录制后锁定 · MP4/TS 边录边转封装（不重编码），正常停止即完成索引，文件可直接播放",
                color = PulseColors.Muted, fontSize = 9.sp, lineHeight = 13.sp)
        }

        SectionTitle("录制列表", trailing = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("已添加 ${listItems.size} 路", color = PulseColors.Muted, fontSize = 10.sp)
                if (hasOverride) {
                    Text("全部恢复默认", color = accent, fontSize = 10.sp,
                        modifier = Modifier.clickable { onResetFollow(listItems) })
                }
            }
        })
        Text("只显示手动添加的流：在「直播流」页点「● 录制」即加入并开始录制；录制中可随时点「跟录」切换 默认 / 自动 / 仅本场，调整后立即生效。",
            color = PulseColors.Muted, fontSize = 9.sp, lineHeight = 13.sp)
        Spacer(Modifier.height(7.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
            ActionChip("＋ 添加直播流", accent, active = true) { addDialog = true }
            ActionChip("全选在线", accent) { selected = listItems.filter { it.online }.map { it.url }.toSet() }
            ActionChip("全选", accent) { selected = listItems.map { it.url }.toSet() }
            ActionChip("清空选择", accent) { selected = emptySet() }
        }
        Spacer(Modifier.height(6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
            ActionChip("批量开始录制", PulseColors.Live, active = true) {
                val targets = listItems.filter { it.url in selected || (selected.isEmpty() && it.online) }
                if (targets.isNotEmpty()) onStart(targets) else onToast("录制列表中没有可开始录制的流")
            }
            ActionChip("全部停止", PulseColors.Muted) { onStopAll() }
        }
        Spacer(Modifier.height(8.dp))

        Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
            if (listItems.isEmpty()) {
                Text("录制列表为空：在「直播流」页点「● 录制」，或点上方「＋ 添加直播流」",
                    color = PulseColors.Muted, fontSize = 10.sp, modifier = Modifier.padding(vertical = 12.dp))
            }
            listItems.forEach { s ->
                val rec = activeRecs[s.url]
                val isWaiting = s.url in waiting
                val followState = Prefs.followState(context, s.url)
                val followLabel = when (followState) {
                    Prefs.FOLLOW_AUTO -> "跟录:自动"
                    Prefs.FOLLOW_ONLY -> "跟录:仅本场"
                    else -> "跟录:默认"
                }
                val followColor = when (followState) {
                    Prefs.FOLLOW_AUTO -> accent
                    Prefs.FOLLOW_ONLY -> Color(0xFFFBBF24)
                    else -> PulseColors.Muted
                }
                val meta = when {
                    rec != null -> (if (rec.paused) "PAUSED · 连接保持 · 第${rec.session}场 · " else "REC · 第${rec.session}场 · ") + rec.fileName
                    isWaiting -> if (Prefs.effFollow(context, s.url)) "等待新一场开播 · 自动续录" else "本场已停止 · 不再续录"
                    else -> "待录制 · $dirDisplay"
                }
                Column(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
                        .background(if (rec != null) PulseColors.Surface3 else PulseColors.Surface2)
                        .border(
                            1.dp,
                            when {
                                rec != null -> PulseColors.Live.copy(alpha = 0.5f)
                                isWaiting && Prefs.effFollow(context, s.url) -> PulseColors.Muted.copy(alpha = 0.4f)
                                else -> PulseColors.Line
                            },
                            RoundedCornerShape(10.dp)
                        ).padding(9.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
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
                        Text(s.name, color = PulseColors.Text, fontSize = 11.5.sp, fontWeight = FontWeight.Bold,
                            maxLines = 1, modifier = Modifier.weight(1f))
                        Spacer(Modifier.width(5.dp))
                        Text(followLabel, color = followColor, fontSize = 8.5.sp, fontWeight = FontWeight.Bold,
                            modifier = Modifier.clip(RoundedCornerShape(6.dp))
                                .background(followColor.copy(alpha = 0.11f))
                                .border(1.dp, followColor.copy(alpha = 0.35f), RoundedCornerShape(6.dp))
                                .clickable { onCycleFollow(s) }
                                .padding(horizontal = 5.dp, vertical = 4.dp),
                            maxLines = 1)
                        Spacer(Modifier.width(4.dp))
                        ActionChip(if (rec != null) "■ 停止" else "● 录制",
                            if (rec != null) PulseColors.Live else accent, active = rec != null) {
                            if (rec != null) onStop(s.url) else onStart(listOf(s))
                        }
                        Spacer(Modifier.width(3.dp))
                        Text("×", color = PulseColors.Muted, fontSize = 15.sp,
                            modifier = Modifier.clickable { onRemoveFromList(s.url) }.padding(horizontal = 2.dp))
                    }
                    Spacer(Modifier.height(4.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Spacer(Modifier.width(25.dp))
                        Text(meta, color = PulseColors.Muted, fontSize = 8.5.sp, maxLines = 1, modifier = Modifier.weight(1f))
                        if (rec != null) {
                            Spacer(Modifier.width(6.dp))
                            Text(formatDuration((now - rec.startedAt).coerceAtLeast(0)),
                                color = PulseColors.Live, fontSize = 9.5.sp, fontWeight = FontWeight.Bold)
                            Spacer(Modifier.width(6.dp))
                            Text(formatBytes(rec.bytes), color = PulseColors.Muted, fontSize = 9.sp)
                        }
                    }
                }
            }
        }

        SectionTitle("录制记录", trailing = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("${history.size} 个文件", color = PulseColors.Muted, fontSize = 10.sp)
                if (history.isNotEmpty()) {
                    Text("清空记录", color = accent, fontSize = 10.sp,
                        modifier = Modifier.clickable { clearDialog = true })
                }
            }
        })
        Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
            history.forEach { h ->
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(PulseColors.Surface2)
                        .border(1.dp, PulseColors.Line, RoundedCornerShape(10.dp)).padding(9.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(h.fileName, color = PulseColors.Text, fontSize = 10.5.sp, maxLines = 1)
                        Text("${h.path} · ${formatBytes(h.sizeBytes)} · ${h.reason}",
                            color = PulseColors.Muted, fontSize = 8.5.sp, maxLines = 1)
                    }
                    ActionChip("删除", PulseColors.Muted) { delTarget = h }
                }
            }
        }
        Spacer(Modifier.height(76.dp))
    }

    if (addDialog) {
        val candidates = streams.filter { it.url !in recList }
        AlertDialog(
            onDismissRequest = { addDialog = false },
            title = { Text("添加直播流到录制列表", color = PulseColors.Text, fontSize = 15.sp) },
            text = {
                Column(Modifier.heightIn(max = 320.dp).verticalScroll(rememberScrollState())) {
                    if (candidates.isEmpty()) {
                        Text("播放列表中的流都已加入录制列表", color = PulseColors.Muted, fontSize = 11.sp)
                    } else {
                        Text("仅在线流可「加入并录制」并立即开始录制；离线流按钮置灰",
                            color = PulseColors.Muted, fontSize = 10.sp)
                        Spacer(Modifier.height(8.dp))
                        candidates.forEach { s ->
                            val online = s.online
                            Row(
                                Modifier.fillMaxWidth().padding(vertical = 5.dp)
                                    .clip(RoundedCornerShape(8.dp)).background(PulseColors.Surface)
                                    .clickable(enabled = online) { onStart(listOf(s)); addDialog = false }
                                    .padding(horizontal = 9.dp, vertical = 7.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(s.name, color = PulseColors.Text, fontSize = 11.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                                        Spacer(Modifier.width(5.dp))
                                        OnlineBadge(online)
                                    }
                                    Text(s.url, color = PulseColors.Muted, fontSize = 8.5.sp, maxLines = 1)
                                }
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    if (online) "加入并录制" else "离线不可录制",
                                    color = if (online) accent else PulseColors.Off,
                                    fontSize = 9.5.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { addDialog = false }) { Text("关闭", color = accent) } }
        )
    }

    delTarget?.let { h ->
        AlertDialog(
            onDismissRequest = { delTarget = null },
            title = { Text("删除录制记录", color = PulseColors.Text, fontSize = 15.sp) },
            text = { Text("${h.fileName}\n${h.path} · ${formatBytes(h.sizeBytes)}", color = PulseColors.Muted, fontSize = 11.sp) },
            confirmButton = {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    TextButton(onClick = { onDeleteHistory(h, true); delTarget = null }) {
                        Text("删除文件和记录", color = PulseColors.Live)
                    }
                    TextButton(onClick = { onDeleteHistory(h, false); delTarget = null }) {
                        Text("仅删除记录（保留文件）", color = accent)
                    }
                    TextButton(onClick = { delTarget = null }) {
                        Text("取消", color = PulseColors.Muted)
                    }
                }
            }
        )
    }

    if (clearDialog) {
        AlertDialog(
            onDismissRequest = { clearDialog = false },
            title = { Text("清空录制记录", color = PulseColors.Text, fontSize = 15.sp) },
            text = { Text("共 ${history.size} 条记录。请选择是否同时删除保存目录中的对应文件：", color = PulseColors.Muted, fontSize = 11.sp) },
            confirmButton = {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    TextButton(onClick = { onClearHistory(true); clearDialog = false }) {
                        Text("删除全部文件和记录", color = PulseColors.Live)
                    }
                    TextButton(onClick = { onClearHistory(false); clearDialog = false }) {
                        Text("仅清空记录（保留文件）", color = accent)
                    }
                    TextButton(onClick = { clearDialog = false }) {
                        Text("取消", color = PulseColors.Muted)
                    }
                }
            }
        )
    }
}
