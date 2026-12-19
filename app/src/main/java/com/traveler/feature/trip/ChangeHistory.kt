package com.traveler.feature.trip

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.traveler.core.database.TravelerDatabase

@Composable internal fun EditScope(shared:Boolean, set:(Boolean)->Unit) {
    Row(verticalAlignment=Alignment.CenterVertically) {
        Checkbox(shared,set)
        Text("같은 원본을 쓰는 다른 여행과 재가져오기에도 적용",style=MaterialTheme.typography.bodySmall)
    }
}

@Composable internal fun ChangeHistory(id:String) {
    var open by remember(id) { mutableStateOf(false) }
    TextButton(onClick={open=true}) { Text("여행 변경 이력") }
    if (!open) return
    val c=LocalContext.current
    val changes by remember(id) { TravelerDatabase.getDatabase(c).tripDao().changes(id) }.collectAsState(null)
    val format=remember { java.text.SimpleDateFormat("yyyy.MM.dd  HH:mm",java.util.Locale.getDefault()) }
    AlertDialog(onDismissRequest={open=false}, title={Text("여행 변경 이력")},text={
        Column {
            Text("이 기기에서 기록한 편집과 재구성 내역을 최근 80건까지 표시합니다.",style=MaterialTheme.typography.bodySmall)
            if (changes?.isEmpty()==true) Text("아직 기록된 변경이 없습니다.",Modifier.padding(vertical=16.dp))
            LazyColumn(Modifier.heightIn(max=380.dp)) {
                items(changes.orEmpty(),key={it.sequence}) { change ->
                    Column(Modifier.fillMaxWidth().padding(vertical=10.dp)) {
                        Text(change.event,style=MaterialTheme.typography.titleSmall)
                        Text(format.format(java.util.Date(change.atMillis)),style=MaterialTheme.typography.labelMedium)
                    }
                    HorizontalDivider()
                }
            }
        }
    },confirmButton={TextButton(onClick={open=false}) {Text("닫기")}})
}
