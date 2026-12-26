package com.pulse.video.ui.screens

import android.view.ViewGroup
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitPointerEventScope
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.FiberManualRecord
import androidx.compose.material.icons.rounded.HighQuality
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.ScreenRotation
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.awaitPointerEvent
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.pulse.video.ui.theme.PulseColors
import kotlinx.coroutines.delay
import kotlin.math.abs

/**
 * 全屏播放页（对齐原型 v13）：
 * - 原始比例铺满，无独立底栏；进度条与播放/清晰度/旋转悬浮覆盖在画面上
 * - 无全屏按钮；点「旋转」切换横竖屏
 * - 任意点击唤醒控件，3 秒无操作自动隐藏顶部名称与右侧操作、底部悬浮控件、中央播放键
 * - 左半屏上下滑调亮度，右半屏上下滑调音量；单击暂停/继续
 */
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
    brightness: Float,
    volume: Float,
    onBack: () -> Unit,
    onTogglePlay: () -> Unit,
    onSeek: (Float) -> Unit,
    onQuality: (String) -> Unit,
    onCopyUrl: () -> Unit,
    onCopyRoom: () -> Unit,
    onInfo: () -> Unit,
    onRecToggle: () -> Unit,
    onRotate: () -> Unit,
    onBrightness: (Float) -> Unit,
    onVolume: (Float) -> Unit
) {
    var uiVisible by remember { mutableStateOf(true) }
    var lastInteraction by remember { mutableStateOf(0L) }
    var hud by remember { mutableStateOf<String?>(null) }
    var qualityOpen by remember { mutableStateOf(false) }
    val brightState = rememberUpdatedState(brightness)
    val volState = rememberUpdatedState(volume)

    fun wake() {
        uiVisible = true
        lastInteraction = System.currentTimeMillis()
    }

    LaunchedEffect(lastInteraction, qualityOpen) {
        uiVisible = true
        if (!qualityOpen) {
            delay(3000)
            uiVisible = false
        }
    }
    LaunchedEffect(hud) {
        if (hud != null) {
            delay(850)
            hud = null
        }
    }

    val uiAlpha by animateFloatAsState(
        targetValue = if (uiVisible) 1f else 0f,
        animationSpec = tween(250),
        label = "playerUiAlpha"
    )

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        // 画面层：保持原始比例（RESIZE_MODE_FIT）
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
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Column(
                Modifier.fillMaxSize(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = androidx.compose.foundation.layout.Arrangement.Center
            ) {
                Text("NIGHTFIRE ENGINE", color = accent, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(8.dp))
                Text("等待接入片源", color = PulseColors.Text, fontSize = 16.sp)
                Spacer(Modifier.height(4.dp))
                Text("从本地视频或直播流中选择一个片源开始播放", color = PulseColors.Muted, fontSize = 11.sp)
            }
        }

        // 手势层：左半屏亮度 / 右半屏音量 / 单击播放暂停
        Box(
            Modifier.matchParentSize().pointerInput(Unit) {
                val br = brightState
                val vr = volState
                awaitPointerEventScope {
                    while (true) {
                        val down = awaitFirstDown(requireUnconsumed = true)
                        wake()
                        val adjustBright = down.position.x < size.width / 2f
                        val startY = down.position.y
                        val startB = br.value
                        val startV = vr.value
                        var dragging = false
                        while (true) {
                            val ev = awaitPointerEvent()
                            val change = ev.changes.firstOrNull { it.pressed } ?: break
                            val dy = startY - change.position.y
                            if (abs(dy) > 10f) dragging = true
                            if (dragging) {
                                change.consume()
                                wake()
                                if (adjustBright) {
                                    val next = (startB + dy / 240f).coerceIn(0.15f, 1f)
                                    onBrightness(next)
                                    hud = "亮度 ${(next * 100).toInt()}%"
                                } else {
                                    val next = (startV + dy / 220f).coerceIn(0.05f, 1f)
                                    onVolume(next)
                                    hud = "音量 ${(next * 100).toInt()}%"
                                }
                            }
                            if (ev.changes.all { !it.pressed }) break
                        }
                        if (!dragging) {
                            wake()
                            onTogglePlay()
                        }
                    }
                }
            }
        )

        // 顶部栏：返回 + 名称 + 右侧操作（LIVE / 录制 / 复制 / 信息）
        Row(
            Modifier.fillMaxWidth().align(Alignment.TopStart).graphicsLayer { alpha = uiAlpha }
                .background(
                    Brush.verticalGradient(
                        listOf(Color.Black.copy(alpha = 0.8f), Color.Transparent)
                    )
                )
                .padding(start = 8.dp, end = 8.dp, top = 10.dp, bottom = 20.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("‹", color = Color.White, fontSize = 22.sp,
                modifier = Modifier.clip(RoundedCornerShape(8.dp))
                    .clickable(enabled = uiVisible) { wake(); onBack() }.padding(horizontal = 8.dp))
            Column(Modifier.weight(1f)) {
                Text(title, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                Text(subtitle, color = PulseColors.Muted, fontSize = 9.5.sp, maxLines = 1)
            }
            if (isLive) {
                Row(
                    Modifier.clip(RoundedCornerShape(5.dp)).background(PulseColors.Live)
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(Modifier.size(5.dp).clip(RoundedCornerShape(50)).background(Color(0xFF18060C)))
                    Spacer(Modifier.width(3.dp))
                    Text("LIVE", color = Color(0xFF18060C), fontSize = 8.sp, fontWeight = FontWeight.Bold)
                }
                Spacer(Modifier.width(4.dp))
                PlayerIcon(if (recording) PulseColors.Live else Color.White, Icons.Rounded.FiberManualRecord) {
                    wake(); onRecToggle()
                }
                Spacer(Modifier.width(2.dp))
                PlayerIcon(Color.White, Icons.Rounded.ContentCopy) {
                    wake(); if (isLive) onCopyUrl() else onCopyRoom()
                }
                Spacer(Modifier.width(2.dp))
            }
            PlayerIcon(Color.White, Icons.Rounded.Info) { wake(); onInfo() }
        }

        // 中央播放键（暂停时显示）
        if (!playing && player != null) {
            Box(
                Modifier.size(64.dp).clip(RoundedCornerShape(50))
                    .background(Color(0xFF08101E).copy(alpha = 0.6f))
                    .border(1.dp, Color.White.copy(alpha = 0.35f), RoundedCornerShape(50))
                    .align(Alignment.Center)
                    .graphicsLayer { alpha = uiAlpha }
                    .clickable(enabled = uiVisible) { wake(); onTogglePlay() },
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Rounded.PlayArrow, null, tint = Color.White, modifier = Modifier.size(30.dp))
            }
        }

        // 手势 HUD（亮度 / 音量）
        hud?.let { text ->
            Box(
                Modifier.align(Alignment.Center).clip(RoundedCornerShape(13.dp))
                    .background(Color(0xFF0A1220).copy(alpha = 0.82f))
                    .border(1.dp, Color.White.copy(alpha = 0.22f), RoundedCornerShape(13.dp))
                    .padding(horizontal = 16.dp, vertical = 10.dp)
            ) {
                Text(text, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            }
        }

        // 清晰度选项面板（悬浮在底部控件上方）
        if (qualityOpen) {
            Column(
                Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 118.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(Color(0xFF121C30).copy(alpha = 0.96f))
                    .border(1.dp, PulseColors.Line, RoundedCornerShape(14.dp))
                    .padding(horizontal = 12.dp, vertical = 10.dp)
            ) {
                Text("清晰度", color = PulseColors.Muted, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("自动", "1080P", "720P", "480P").forEach { q ->
                        Box(
                            Modifier.clip(RoundedCornerShape(9.dp))
                                .background(PulseColors.Surface2)
                                .border(1.dp, PulseColors.Line, RoundedCornerShape(9.dp))
                                .clickable { wake(); onQuality(q); qualityOpen = false }
                                .padding(horizontal = 10.dp, vertical = 6.dp)
                        ) {
                            Text(q, color = PulseColors.Text, fontSize = 11.sp)
                        }
                    }
                }
            }
        }

        // 底部悬浮控件：直接叠加在视频上，不占用独立区域
        Column(
            Modifier.fillMaxWidth().align(Alignment.BottomStart).graphicsLayer { alpha = uiAlpha }
                .background(
                    Brush.verticalGradient(
                        listOf(
                            Color.Transparent,
                            Color(0xFF03060D).copy(alpha = 0.92f),
                            Color(0xFF03060D).copy(alpha = 0.98f)
                        )
                    )
                )
                .padding(start = 14.dp, end = 14.dp, top = 30.dp, bottom = 18.dp)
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
                SeekBar(progress = progress, accent = accent, enabled = !isLive, onSeek = { p ->
                    wake(); onSeek(p)
                })
                Spacer(Modifier.width(9.dp))
                Text(if (isLive) "LIVE" else formatClock(durationMs),
                    color = if (isLive) PulseColors.Live else PulseColors.Muted,
                    fontSize = 10.sp, fontWeight = FontWeight.Bold)
            }
            Spacer(Modifier.height(10.dp))
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Box(
                    Modifier.size(50.dp).clip(RoundedCornerShape(50)).background(accent)
                        .clickable(enabled = uiVisible) { wake(); onTogglePlay() },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, null,
                        tint = Color(0xFF04101B), modifier = Modifier.size(23.dp))
                }
                PlayerIcon(Color.White, Icons.Rounded.HighQuality) { wake(); qualityOpen = true }
                PlayerIcon(Color.White, Icons.Rounded.ScreenRotation) { wake(); onRotate() }
            }
            Spacer(Modifier.height(9.dp))
            Text("左侧上下滑调亮度 · 右侧上下滑调音量 · 单击暂停 · 点旋转切换横竖屏 · 无操作 3 秒自动隐藏",
                color = Color(0xFF63779C), fontSize = 9.5.sp, modifier = Modifier.fillMaxWidth(),
                textAlign = TextAlign.Center)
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
