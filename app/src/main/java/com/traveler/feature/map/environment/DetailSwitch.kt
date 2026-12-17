package com.traveler.feature.map.environment

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.sp

@Composable internal fun DetailSwitch(online: Boolean, offline: Boolean, enable: () -> Unit) {
    val prefs = LocalContext.current.getSharedPreferences("vector_detail",0)
    var optedIn by remember { mutableStateOf(prefs.getBoolean("allow",false)) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("인터넷 상세 지도", Modifier.weight(1f))
        Switch(checked = optedIn && online && !offline, enabled = !offline, onCheckedChange = {
            if (it && !online) enable()
            optedIn = it
            prefs.edit().putBoolean("allow",it).apply()
        })
    }
    Text("기본 지도와 테마가 같은 좌표를 씁니다. OpenFreeMap에 현재 지도 구역과 IP 주소가 전달됩니다. 도로·물길·건물 자료는 최대 64MB까지 저장하며, 오프라인과 영상 제작 시에는 저장된 자료만 씁니다.",fontSize=12.sp)
}
