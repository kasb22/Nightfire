package com.pulse.video.ui.screens

import android.view.ViewGroup
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Brightness6
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.FiberManualRecord
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.HighQuality
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PictureInPicture
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.ScreenRotation
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.awaitFirstDown
import androidx.compose.ui.input.pointer.awaitPointerEvent
import androidx.compose.ui.input.pointer.awaitPointerEventScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.pulse.video.ui.theme.PulseColors

@OptIn(UnstableApi::class)
@Composable
fun PlayerScreen(
    player: Player?,
    title: String,
    subtitle: String,
    isLive: Boolean,
    recording: Boolean,
    accent: Color,
    playing: Boolean,
    positionMs: Long,
    durationMs: Long,
    liveElapsedMs: Long,
    speed: Float,
    onBack: () -> Unit,
    onTogglePlay: () -> Unit,
    onSeek: (Float) -> Unit,
    onSpeed: () -> Unit,
    onCopyUrl: () -> Unit,
    onCopyRoom: () -> Unit,
    onRecToggle: () -> Unit,
    onPip: () -> Unit,
    onRotate: () -> Unit,
    onFullscreen: () -> Unit,
    onBright: () -> Unit,
    onVolume: () -> Unit
) {
    val context = LocalContext.current
    Column(Modifier.fillMaxSize().background(Color.Black)) {
        Box(Modifier.fillMaxWidth().weight(1f)) {
            if (player != null) {
                AndroidView(
                    factory = { ctx ->
                        PlayerView(ctx).apply {
                            useController = false
                            resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                            layoutParams = ViewGroup.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                ViewGroup.LayoutParams.MATCH_PARENT
                            )
                        }
                    },
                    update = { view -> view.player = player },
                    modifier = Modifier.fillMaxSize().clickable(onClick = onTogglePlay)
                )
            } else {
                Column(
                    Modifier.fillMaxSize().clickable(onClick = onTogglePlay),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = androidx.compose.foundation.layout.Arrangement.Center
                ) {
                    Text("PULSE VIDEO ENGINE", color = accent, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(8.dp))
                    Text("等待接入片源", color = PulseColors.Text, fontSize = 16.sp)
                    Spacer(Modifier.height(4.dp))
                    Text("从本地视频或直播流中选择一个片源开始播放", color = PulseColors.Muted, fontSize = 11.sp)
                }
            }

            // 顶部栏（对齐原型 player-top）
            Row(
                Modifier.fillMaxWidth().align(Alignment.TopStart)
                    .background(Color.Black.copy(alpha = 0.55f))
                    .padding(horizontal = 8.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("‹", color = Color.White, fontSize = 22.sp,
                    modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable(onClick = onBack).padding(horizontal = 8.dp))
                Column(Modifier.weight(1f)) {
                    Text(title, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                    Text(subtitle, color = PulseColors.Muted, fontSize = 9.5.sp, maxLines = 1)
                }
                if (isLive) {
                    Row(Modifier.clip(RoundedCornerShape(5.dp)).background(PulseColors.Live).padding(horizontal = 6.dp, vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(5.dp).clip(RoundedCornerShape(50)).background(Color.White))
                        Spacer(Modifier.width(3.dp))
                        Text("LIVE", color = Color.White, fontSize = 8.sp, fontWeight = FontWeight.Bold)
                    }
                    Spacer(Modifier.width(6.dp))
                }
                PlayerIcon(if (recording) PulseColors.Live else Color.White, Icons.Rounded.FiberManualRecord, onRecToggle)
                Spacer(Modifier.width(2.dp))
                PlayerIcon(Color.White, Icons.Rounded.ContentCopy) { if (isLive) onCopyUrl() else onCopyRoom() }
                Spacer(Modifier.width(2.dp))
                PlayerIcon(Color.White, Icons.Rounded.PictureInPicture, onPip)
                Spacer(Modifier.width(2.dp))
                PlayerIcon(Color.White, Icons.Rounded.ScreenRotation, onRotate)
            }

            // 中央播放按钮（暂停时显示，对齐原型 center-play）
            if (!playing && player != null) {
                Box(
                    Modifier.size(64.dp).clip(RoundedCornerShape(50))
                        .background(Color(0xFF08101E).copy(alpha = 0.6f))
                        .border(1.dp, Color.White.copy(alpha = 0.35f), RoundedCornerShape(50))
                        .align(Alignment.Center).clickable(onClick = onTogglePlay),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Rounded.PlayArrow, null, tint = Color.White, modifier = Modifier.size(30.dp))
                }
            }
        }

        // 底部控制区（对齐原型 player-bottom）
        Column(
            Modifier.fillMaxWidth().background(Color(0xFF03060D))
                .padding(start = 14.dp, end = 14.dp, top = 12.dp, bottom = 14.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                val progress = if (isLive) {
                    ((liveElapsedMs / 1000) % 60) / 60f
                } else if (durationMs > 0) {
                    (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
                } else 0f
                Text(if (isLive) formatDuration(liveElapsedMs) else formatClock(positionMs),
                    color = PulseColors.Muted, fontSize = 10.sp)
                Spacer(Modifier.width(9.dp))
                SeekBar(progress = progress, accent = accent, enabled = !isLive, onSeek = onSeek)
                Spacer(Modifier.width(9.dp))
                Text(if (isLive) "LIVE" else formatClock(durationMs),
                    color = if (isLive) PulseColors.Live else PulseColors.Muted,
                    fontSize = 10.sp, fontWeight = FontWeight.Bold)
            }
            Spacer(Modifier.height(10.dp))
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = androidx.compose.foundation.layout.Arrangement.SpaceBetween
            ) {
                PlayerIcon(Color.White, Icons.Rounded.VolumeUp, onVolume)
                PlayerIcon(Color.White, Icons.Rounded.Brightness6, onBright)
                if (!isLive) PlayerIcon(Color.White, Icons.Rounded.Speed) { onSpeed() }
                else Spacer(Modifier.size(34.dp))
                Box(
                    Modifier.size(50.dp).clip(RoundedCornerShape(50)).background(accent)
                        .clickable(onClick = onTogglePlay),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, null,
                        tint = Color(0xFF04101B), modifier = Modifier.size(23.dp))
                }
                PlayerIcon(Color.White, Icons.Rounded.HighQuality) { onSpeed() }
                PlayerIcon(Color.White, Icons.Rounded.PictureInPicture, onPip)
                PlayerIcon(Color.White, Icons.Rounded.Fullscreen, onFullscreen)
            }
            Spacer(Modifier.height(9.dp))
            Text(if (isLive) "左侧上下滑调亮度 · 右侧调音量 · 双击全屏"
                else "左侧上下滑调亮度 · 右侧调音量 · 左右滑快进 · 双击全屏",
                color = Color(0xFF63779C), fontSize = 9.5.sp, modifier = Modifier.fillMaxWidth(),
                textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        }
    }
}

@Composable
private fun RowScope.SeekBar(progress: Float, accent: Color, enabled: Boolean, onSeek: (Float) -> Unit) {
    BoxWithConstraints(
        Modifier.weight(1f).height(18.dp)
            .pointerInput(enabled) {
                awaitPointerEventScope {
                    while (true) {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        if (!enabled) continue
                        onSeek((down.position.x / size.width.toFloat()).coerceIn(0f, 1f))
                        var pressed = true
                        while (pressed) {
                            val ev = awaitPointerEvent()
                            val p = ev.changes.firstOrNull()?.position
                            if (p != null) onSeek((p.x / size.width.toFloat()).coerceIn(0f, 1f))
                            pressed = ev.changes.any { it.pressed }
                        }
                    }
                }
            },
        contentAlignment = Alignment.CenterStart
    ) {
        Box(Modifier.fillMaxWidth().height(3.dp).clip(RoundedCornerShape(2.dp))
            .background(Color.White.copy(alpha = 0.2f)))
        val p = progress.coerceIn(0f, 1f)
        Box(Modifier.fillMaxWidth(p).height(3.dp).clip(RoundedCornerShape(2.dp))
            .background(if (enabled) accent else PulseColors.Live))
        Box(
            Modifier.offset(x = maxWidth * p - 5.5.dp).size(11.dp).clip(RoundedCornerShape(50))
                .background(if (enabled) accent else PulseColors.Live)
        )
    }
}

@Composable
private fun PlayerIcon(tint: Color, icon: ImageVector, onClick: () -> Unit) {
    Box(Modifier.size(34.dp).clickable(onClick = onClick), contentAlignment = Alignment.Center) {
        Icon(icon, null, tint = tint, modifier = Modifier.size(20.dp))
    }
}
