package com.traveler.feature.map.threed

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
internal fun MapMotionPicker(mode: MapMotion, select: (MapMotion) -> Unit) {
    Text("여정 재생 지도", style=MaterialTheme.typography.titleMedium)
    Column(verticalArrangement=Arrangement.spacedBy(6.dp)) {
        MapMotion.entries.chunked(2).forEach { pair ->
            Row(horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                pair.forEach { item ->
                    val chosen = mode == item
                    Surface(Modifier.weight(1f).selectable(chosen, role=Role.RadioButton) { select(item) },
                        color=if (chosen) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
                        shape=MaterialTheme.shapes.medium) {
                        Box(Modifier.heightIn(min=48.dp).padding(6.dp), contentAlignment=androidx.compose.ui.Alignment.Center) {
                            Text(item.label, fontSize=13.sp)
                        }
                    }
                }
            }
        }
    }
    Text(mode.hint, fontSize=13.sp, lineHeight=19.sp)
}
