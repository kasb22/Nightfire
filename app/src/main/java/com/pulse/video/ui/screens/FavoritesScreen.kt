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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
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
import com.pulse.video.data.db.StreamEntity
import com.pulse.video.ui.theme.PulseColors

@Composable
fun FavoritesScreen(
    favorites: List<StreamEntity>,
    accent: Color,
    onPlay: (StreamEntity) -> Unit,
    onDelete: (StreamEntity) -> Unit,
    onCopy: (String, String) -> Unit,
    onGoStream: () -> Unit
) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("FAVORITES", color = accent, fontSize = 9.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp)
                Text("收藏的流", color = PulseColors.Text, fontSize = 21.sp, fontWeight = FontWeight.Bold)
            }
            ActionChip("＋ 添加流", accent) { onGoStream() }
        }
        Spacer(Modifier.height(8.dp))
        NoticeCard("收藏的直播流独立存入 Room 数据库，与播放列表分开管理；点击即可直接播放。")
        SectionTitle("我的收藏", trailing = { Text("${favorites.size} 条", color = PulseColors.Muted, fontSize = 10.sp) })
        LazyColumn(verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp)) {
            items(favorites, key = { it.url }) { s ->
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(PulseColors.Surface2)
                        .border(1.dp, PulseColors.Line, RoundedCornerShape(12.dp))
                        .clickable { onPlay(s) }.padding(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(s.name, color = PulseColors.Text, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            Spacer(Modifier.width(6.dp))
                            ProtocolTag(s.protocol, accent)
                            Spacer(Modifier.width(4.dp))
                            OnlineBadge(s.online)
                        }
                        Text(s.url, color = PulseColors.Muted, fontSize = 9.sp, maxLines = 1)
                        Row {
                            ActionChip("复制流", accent) { onCopy("直播流地址", s.url) }
                            Spacer(Modifier.width(5.dp))
                            ActionChip("房间号", accent) { onCopy("房间号", s.name) }
                        }
                    }
                    Icon(Icons.Rounded.Close, null, tint = PulseColors.Muted,
                        modifier = Modifier.clickable { onDelete(s) })
                }
            }
        }
    }
}
