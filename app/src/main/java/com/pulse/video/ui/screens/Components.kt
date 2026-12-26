package com.pulse.video.ui.screens

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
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
            .background(if (online) Color(0xFF10B981) else Color(0xFF475569))
            .padding(horizontal = 6.dp, vertical = 2.dp)
    ) {
        Box(Modifier.size(5.dp).clip(RoundedCornerShape(50)).background(if (online) Color(0xFF03150E) else Color(0xFFE2E8F0)))
        Spacer(Modifier.width(3.dp))
        Text(if (online) "在线" else "离线", color = if (online) Color(0xFF03150E) else Color(0xFFE2E8F0),
            fontSize = 9.sp, fontWeight = FontWeight.Bold)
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
    Box(Modifier.fillMaxWidth().background(PulseColors.Surface2)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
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
        Spacer(Modifier.fillMaxWidth().height(1.dp).background(PulseColors.Line).align(Alignment.BottomCenter))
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
        Text(text, color = PulseColors.Muted, fontSize = 10.sp, lineHeight = 16.sp)
    }
}

fun formatBytes(bytes: Long): String = when {
    bytes >= 1024 * 1024 * 1024 -> String.format("%.2f GB", bytes / 1073741824.0)
    bytes >= 1024 * 1024 -> String.format("%.1f MB", bytes / 1048576.0)
    else -> "${bytes / 1024} KB"
}

fun formatDuration(ms: Long): String {
    val s = (ms / 1000).coerceAtLeast(0)
    return "%02d:%02d:%02d".format(s / 3600, (s % 3600) / 60, s % 60)
}

fun formatClock(ms: Long): String {
    val s = (ms / 1000).coerceAtLeast(0)
    return if (s >= 3600) "%02d:%02d:%02d".format(s / 3600, (s % 3600) / 60, s % 60)
    else "%02d:%02d".format(s / 60, s % 60)
}

/** 与原型一致的哈希渐变配色 */
fun thumbColors(seed: String): Pair<Color, Color> {
    val hash = seed.hashCode()
    val c1 = Color.hsv((hash and 0xFF).toFloat() / 255f * 60f + 185f, 0.55f, 0.35f)
    val c2 = Color.hsv((hash ushr 8 and 0xFF).toFloat() / 255f * 60f + 215f, 0.65f, 0.16f)
    return c1 to c2
}

/**
 * 原型缩略图组件：系统视频缩略图（取不到时渐变占位）+ 中央播放三角 + 角标（数量/时长/扩展名）。
 * 用于本地文件夹封面、文件夹内视频行、直播流卡片封面。
 */
@Composable
fun MediaThumb(
    seed: String,
    width: Dp,
    height: Dp,
    bitmap: ImageBitmap? = null,
    count: Int? = null,
    dur: String? = null,
    ext: String? = null,
    showPlay: Boolean = true,
    dim: Boolean = false,
    radius: Dp = 9.dp,
    playSize: Dp = 22.dp
) {
    val (c1, c2) = thumbColors(seed)
    Box(
        Modifier.size(width, height).clip(RoundedCornerShape(radius))
            .background(Brush.linearGradient(listOf(c1, c2)))
    ) {
        if (bitmap != null) {
            Image(bitmap, null, contentScale = ContentScale.Crop, modifier = Modifier.matchParentSize())
        }
        if (dim) {
            Box(Modifier.matchParentSize().background(Color.Black.copy(alpha = 0.12f)))
        }
        if (showPlay) {
            Box(
                Modifier.size(playSize).clip(RoundedCornerShape(50))
                    .background(Color.Black.copy(alpha = 0.46f))
                    .border(1.dp, Color.White.copy(alpha = 0.45f), RoundedCornerShape(50)),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Rounded.PlayArrow, null, tint = Color.White,
                    modifier = Modifier.size(playSize * 0.62f))
            }
        }
        if (ext != null) {
            Text(ext, color = Color(0xFFCFE8FF), fontSize = 8.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.align(Alignment.TopStart).padding(4.dp)
                    .clip(RoundedCornerShape(3.dp)).background(Color.Black.copy(alpha = 0.62f))
                    .padding(horizontal = 4.dp, vertical = 1.dp))
        }
        val badge = count?.toString() ?: dur
        if (badge != null) {
            Text(badge, color = Color.White, fontSize = 9.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.align(Alignment.BottomEnd).padding(4.dp)
                    .clip(RoundedCornerShape(4.dp)).background(Color.Black.copy(alpha = 0.72f))
                    .padding(horizontal = 5.dp, vertical = 1.dp))
        }
    }
}

/** 在线卡片的循环扫描光带（对齐原型 .scanline） */
@Composable
fun LiveScanline() {
    val progress by rememberInfiniteTransition().animateFloat(
        initialValue = 0f, targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(2800, easing = LinearEasing))
    )
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        Box(
            Modifier.fillMaxWidth().height(2.dp)
                .offset(y = maxHeight * progress)
                .background(Color.White.copy(alpha = 0.5f))
        )
    }
}

/** 直播卡片右下角「实时预览」小标签 */
@Composable
fun LivePreviewTag(accent: Color) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.clip(RoundedCornerShape(4.dp))
            .background(Color.Black.copy(alpha = 0.58f))
            .border(1.dp, Color.White.copy(alpha = 0.28f), RoundedCornerShape(4.dp))
            .padding(horizontal = 5.dp, vertical = 2.dp)
    ) {
        Box(Modifier.size(4.dp).clip(RoundedCornerShape(50)).background(PulseColors.Live))
        Spacer(Modifier.width(4.dp))
        Text("实时预览", color = Color.White, fontSize = 8.sp, fontWeight = FontWeight.Bold)
    }
}
