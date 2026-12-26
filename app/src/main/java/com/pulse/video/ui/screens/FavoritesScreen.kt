package com.pulse.video.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pulse.video.data.db.StreamEntity
import com.pulse.video.ui.theme.PulseColors

/** 收藏夹（对齐原型：与直播流页卡片完全一致，无「＋ 添加流」按钮） */
@Composable
fun FavoritesScreen(
    favorites: List<StreamEntity>,
    accent: Color,
    onBack: () -> Unit,
    onPlay: (StreamEntity) -> Unit,
    onToggleFav: (StreamEntity) -> Unit,
    onCopy: (String, String) -> Unit,
    onRec: (StreamEntity) -> Unit
) {
    val rows = favorites.chunked(2)
    LazyColumn(
        modifier = Modifier.fillMaxWidth(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 76.dp)
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("‹ 返回直播流", color = accent, fontSize = 11.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.clickable { onBack() }.padding(vertical = 4.dp))
                Spacer(Modifier.weight(1f))
                Text("FAVORITES", color = accent, fontSize = 9.sp, fontWeight = FontWeight.Bold)
            }
            Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("FAVORITES", color = accent, fontSize = 9.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp)
                    Text("收藏的流", color = PulseColors.Text, fontSize = 21.sp, fontWeight = FontWeight.Bold)
                }
            }
            Spacer(Modifier.height(8.dp))
            SectionTitle("我的收藏", trailing = {
                Text("${favorites.size} 条", color = PulseColors.Muted, fontSize = 10.sp)
            })
            Spacer(Modifier.height(4.dp))
        }
        if (rows.isEmpty()) {
            item {
                Text("还没有收藏的流，去「直播流」点卡片右上角星标即可收藏",
                    color = PulseColors.Muted, fontSize = 11.sp, modifier = Modifier.padding(vertical = 26.dp))
            }
        } else {
            items(rows.size) { idx ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    rows[idx].forEach { s ->
                        androidx.compose.foundation.layout.Box(Modifier.weight(1f)) {
                            StreamCard(
                                s = s, accent = accent,
                                onPlay = { onPlay(s) }, onFav = { onToggleFav(s) },
                                onCopyUrl = { onCopy("直播流地址", s.url) },
                                onCopyRoom = { onCopy("房间号", s.name) },
                                onRec = { onRec(s) }
                            )
                        }
                    }
                    if (rows[idx].size == 1) Spacer(Modifier.weight(1f))
                }
                Spacer(Modifier.height(10.dp))
            }
        }
    }
}
