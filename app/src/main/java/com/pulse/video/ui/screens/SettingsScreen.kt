package com.pulse.video.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Autorenew
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.FiberManualRecord
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pulse.video.ui.theme.PulseColors

@Composable
fun SettingsScreen(
    accent: Color,
    theme: String,
    autoScan: Boolean,
    autoPaste: Boolean,
    bgRecord: Boolean,
    autoFollow: Boolean,
    showRecBanner: Boolean,
    recDir: String,
    onTheme: (String) -> Unit,
    onAutoScan: (Boolean) -> Unit,
    onAutoPaste: (Boolean) -> Unit,
    onBgRecord: (Boolean) -> Unit,
    onAutoFollow: (Boolean) -> Unit,
    onShowRecBanner: (Boolean) -> Unit,
    onGoRecord: () -> Unit
) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
        Text("PREFERENCES", color = accent, fontSize = 9.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp)
        Text("设置", color = PulseColors.Text, fontSize = 21.sp, fontWeight = FontWeight.Bold)

        SectionTitle("界面风格")
        Row {
            listOf("deep" to "深空蓝", "aurora" to "极光青", "neon" to "霓虹紫").forEach { (key, label) ->
                ActionChip(label, accent, active = theme == key) { onTheme(key) }
                Spacer(Modifier.width(6.dp))
            }
        }

        SectionTitle("扫描与剪贴板")
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).border(1.dp, PulseColors.Line, RoundedCornerShape(12.dp))) {
            SettingToggle(Icons.Rounded.Autorenew, "进入时自动扫描视频", autoScan, accent, onAutoScan)
            SettingToggle(Icons.Rounded.ContentPaste, "自动粘贴剪贴板流", autoPaste, accent, onAutoPaste)
        }

        SectionTitle("录制")
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).border(1.dp, PulseColors.Line, RoundedCornerShape(12.dp))) {
            Row(
                Modifier.fillMaxWidth().background(PulseColors.Surface2).clickable(onClick = onGoRecord)
                    .padding(horizontal = 13.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Rounded.Folder, null, tint = accent, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(11.dp))
                Text("录制保存地址", color = PulseColors.Text, fontSize = 12.5.sp, modifier = Modifier.weight(1f))
                Text(recDir, color = PulseColors.Muted, fontSize = 9.5.sp, maxLines = 1)
            }
            SettingToggle(Icons.Rounded.FiberManualRecord, "后台录制服务（锁屏不断）", bgRecord, accent, onBgRecord)
            SettingToggle(Icons.Rounded.Autorenew, "断线后自动跟随新场录制（全局默认）", autoFollow, accent, onAutoFollow)
            SettingToggle(Icons.Rounded.NotificationsActive, "显示录制悬浮提示（右下角小胶囊）", showRecBanner, accent, onShowRecBanner)
        }

        SectionTitle("协议与依赖", trailing = { Text("Media3 1.11.2", color = PulseColors.Muted, fontSize = 10.sp) })
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(PulseColors.Surface2)
                .border(1.dp, PulseColors.Line, RoundedCornerShape(12.dp)).padding(12.dp)
        ) {
            val lines = listOf(
                "本地扫描 · MediaStore + ContentObserver",
                "HLS (.m3u8) · media3-exoplayer-hls",
                "RTSP · media3-exoplayer-rtsp",
                "RTMP · media3-datasource-rtmp (librtmp)",
                "剪贴板 · ClipboardManager + 前台轮询",
                "后台录制 · ForegroundService + SAF 目录",
                "收藏与记录 · Room · UI · Compose Material3"
            )
            lines.forEach {
                Text(it, color = PulseColors.Muted, fontSize = 10.sp, lineHeight = 17.sp)
            }
        }
        Spacer(Modifier.height(70.dp))
    }
}
