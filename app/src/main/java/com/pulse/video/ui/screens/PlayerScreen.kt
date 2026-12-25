package com.pulse.video.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.FiberManualRecord
import androidx.compose.material.icons.rounded.PictureInPicture
import androidx.compose.material.icons.rounded.ScreenRotation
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
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.compose.material3.Player as Media3Player
import com.pulse.video.ui.theme.PulseColors

@OptIn(UnstableApi::class)
@Composable
fun PlayerScreen(
    player: androidx.media3.common.Player?,
    title: String,
    isLive: Boolean,
    recording: Boolean,
    accent: Color,
    onBack: () -> Unit,
    onCopyUrl: () -> Unit,
    onCopyRoom: () -> Unit,
    onRecToggle: () -> Unit,
    onPip: () -> Unit,
    onRotate: () -> Unit
) {
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        if (player != null) {
            Media3Player(player = player, modifier = Modifier.fillMaxSize())
        } else {
            Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
                Text("PULSE VIDEO ENGINE", color = accent, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(8.dp))
                Text("等待接入片源", color = PulseColors.Text, fontSize = 16.sp)
                Spacer(Modifier.height(4.dp))
                Text("从本地视频或直播流中选择一个片源开始播放", color = PulseColors.Muted, fontSize = 11.sp)
            }
        }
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
                Text(if (isLive) "LIVE 直播流" else "本地视频", color = PulseColors.Muted, fontSize = 9.5.sp)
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
            PlayerIcon(Color.White, Icons.Rounded.ContentCopy) {
                if (isLive) onCopyUrl() else onCopyRoom()
            }
            Spacer(Modifier.width(2.dp))
            PlayerIcon(Color.White, Icons.Rounded.PictureInPicture, onPip)
            Spacer(Modifier.width(2.dp))
            PlayerIcon(Color.White, Icons.Rounded.ScreenRotation, onRotate)
        }
    }
}

@Composable
private fun PlayerIcon(tint: Color, icon: androidx.compose.ui.graphics.vector.ImageVector, onClick: () -> Unit) {
    Icon(icon, null, tint = tint, modifier = Modifier.size(20.dp).clickable(onClick = onClick).padding(2.dp))
}
