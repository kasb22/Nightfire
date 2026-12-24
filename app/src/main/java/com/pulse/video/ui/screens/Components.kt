package com.pulse.video.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pulse.video.ui.theme.PulseColors

@Composable
fun SectionTitle(title: String, modifier: Modifier = Modifier, trailing: @Composable (() -> Unit)? = null) {
    Row(
        modifier = modifier.fillMaxWidth().padding(top = 14.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(title, color = PulseColors.Text, fontSize = 14.sp, fontWeight = FontWeight.Bold)
        trailing?.invoke()
    }
}

@Composable
fun ProtocolTag(protocol: String, accent: Color) {
    val color = when (protocol) {
        "HLS" -> accent
        "RTMP" -> PulseColors.Live
        "RTSP" -> Color(0xFFC084FC)
        else -> PulseColors.Muted
    }
    Text(
        protocol, color = color, fontSize = 9.sp, fontWeight = FontWeight.Bold,
        modifier = Modifier
            .clip(RoundedCornerShape(5.dp))
            .background(color.copy(alpha = 0.14f))
            .border(1.dp, color.copy(alpha = 0.35f), RoundedCornerShape(5.dp))
            .padding(horizontal = 5.dp, vertical = 2.dp)
    )
}

@Composable
fun OnlineBadge(online: Boolean) {
    val color = if (online) PulseColors.On else PulseColors.Off
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .clip(RoundedCornerShape(5.dp))
            .background(color.copy(alpha = 0.14f))
            .padding(horizontal = 5.dp, vertical = 2.dp)
    ) {
        Box(Modifier.size(5.dp).clip(RoundedCornerShape(50)).background(color))
        Spacer(Modifier.width(3.dp))
        Text(if (online) "在线" else "离线", color = color, fontSize = 9.sp)
    }
}

@Composable
fun SettingToggle(
    icon: ImageVector,
    title: String,
    checked: Boolean,
    accent: Color,
    onChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(PulseColors.Surface2)
            .padding(horizontal = 13.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, null, tint = accent, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(11.dp))
        Text(title, color = PulseColors.Text, fontSize = 12.5.sp, modifier = Modifier.weight(1f))
        Switch(
            checked = checked,
            onCheckedChange = onChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = accent, checkedTrackColor = accent.copy(alpha = 0.45f),
                uncheckedThumbColor = PulseColors.Muted, uncheckedTrackColor = PulseColors.Line
            )
        )
    }
}

@Composable
fun ActionChip(
    text: String,
    accent: Color,
    active: Boolean = false,
    onClick: () -> Unit
) {
    Text(
        text,
        color = if (active) accent else PulseColors.Muted,
        fontSize = 10.sp,
        fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(if (active) accent.copy(alpha = 0.12f) else PulseColors.Surface)
            .border(1.dp, if (active) accent.copy(alpha = 0.6f) else PulseColors.Line, RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 9.dp, vertical = 6.dp)
    )
}

@Composable
fun NoticeCard(text: String) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(PulseColors.Surface2)
            .border(1.dp, PulseColors.Line, RoundedCornerShape(10.dp))
            .padding(11.dp)
    ) {
        Text(text, color = PulseColors.Muted, fontSize = 10.5.sp, lineHeight = 16.sp)
    }
}

fun formatBytes(bytes: Long): String = when {
    bytes >= 1024 * 1024 * 1024 -> String.format("%.2f GB", bytes / 1073741824.0)
    bytes >= 1024 * 1024 -> String.format("%.1f MB", bytes / 1048576.0)
    else -> "${bytes / 1024} KB"
}

fun formatDuration(ms: Long): String {
    val s = ms / 1000
    return "%02d:%02d:%02d".format(s / 3600, (s % 3600) / 60, s % 60)
}
