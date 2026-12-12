package com.traveler.feature.trip

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.*
import androidx.compose.ui.unit.*
import com.traveler.core.model.MediaItem
import com.traveler.feature.map.Atlas

@Composable
internal fun DaySpread(chapter: BookChapter, play: (() -> Unit)?, edit: () -> Unit, open: (MediaItem) -> Unit) {
    val hero = chapter.spread.firstOrNull()
    val foreground = if (hero == null) Atlas.ink else Color.White
    Column(Modifier.fillMaxWidth().testTag("diary-day-" + chapter.key)) {
        Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Atlas.card)) {
            if (hero != null) {
                BookImage(hero, Modifier.matchParentSize().clickable { open(hero) }, decorative = true)
                Box(Modifier.matchParentSize().background(Brush.verticalGradient(listOf(
                    Color(0x55122620), Color.Transparent, Color(0xdd081c16)))))
            }
            Column(Modifier.fillMaxWidth().heightIn(min = if (hero != null) 204.dp else 96.dp)
                .padding(16.dp), verticalArrangement = Arrangement.SpaceBetween) {
                Text("${chapter.dayNumber}일차   /   ${chapter.key.replace('-', '.')}",
                    Modifier.background(Atlas.deep, RoundedCornerShape(8.dp)).padding(horizontal = 10.dp, vertical = 5.dp),
                    fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Atlas.card, letterSpacing = .7.sp)
                Column(Modifier.padding(top = 12.dp)) {
                    Text(chapter.heading, color = foreground, fontFamily = FontFamily.Serif,
                        fontSize = 25.sp, lineHeight = 31.sp, fontWeight = FontWeight.Bold)
                    if (chapter.stats.isNotEmpty()) Text(chapter.stats, color = foreground, fontSize = 13.sp)
                }
            }
        }
        if (chapter.edit.note.isNotBlank()) {
            Text(chapter.edit.note, Modifier.padding(start = 5.dp, end = 5.dp, top = 15.dp),
                fontSize = 17.sp, lineHeight = 28.sp, color = Atlas.ink, fontFamily = FontFamily.Serif)
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            TextButton(edit) {
                Icon(Icons.Default.Edit, null, Modifier.size(16.dp))
                Text(if (chapter.edit.note.isBlank()) " 하루 기록 쓰기" else " 기록 편집")
            }
            Spacer(Modifier.weight(1f))
            if (play != null) TextButton(play) {
                Icon(Icons.Default.PlayArrow, null, Modifier.size(18.dp))
                Text(" 이날부터 재생")
            }
        }
        HorizontalDivider(color = Atlas.rule)
    }
}
