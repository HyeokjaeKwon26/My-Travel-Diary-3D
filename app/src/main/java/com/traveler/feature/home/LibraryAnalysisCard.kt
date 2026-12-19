package com.traveler.feature.home

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.traveler.core.model.Trip
import com.traveler.core.tasks.*
import com.traveler.feature.map.Atlas

@Composable
internal fun LibraryAnalysisCard(trips: List<Trip>, manual: Boolean = false) {
    val context = LocalContext.current
    remember(context) { TravelTasks.initialize(context); true }
    val tasks by TravelTasks.state.collectAsState()
    val task = tasks.firstOrNull { it.kind == REANALYZE && it.active }
        ?: tasks.firstOrNull { it.kind == REANALYZE }
    if (trips.isEmpty() || (!manual && !showAnalysisPrompt(task, TravelTasks.alreadyAnalyzed(context)))) return
    val running = task?.active == true
    val retry = task != null && task.status in setOf("FAILED", "CANCELLED", "INTERRUPTED")
    var error by remember { mutableStateOf<String?>(null) }
    fun submit(action: () -> Unit) {
        error = null
        try { action() } catch (e: Exception) { error = e.message ?: "작업을 시작하지 못했습니다." }
    }
    fun start() = submit {
        TravelTasks.enqueue(context, TravelTask(kind = REANALYZE, label = "전체 여행 재분석",
            trips = trips.map { it.id }.distinct(), workSizes=trips.associate { it.id to it.totalMediaCount }, message = "전체 여행 재분석 대기 중"))
    }
    Surface(color = Atlas.paper, shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Icon(Icons.Default.AutoAwesome, null, tint = Atlas.pine, modifier = Modifier.size(20.dp))
                Column(Modifier.weight(1f)) {
                    Text("전체 여행 재분석", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = Atlas.deep)
                    Text(if (running) task!!.message else "여행 ${trips.size}개 · 필요한 명소 모델 자동 받기",
                        color = Atlas.secondary, fontSize = 12.sp, lineHeight = 17.sp)
                }
                if (running) {
                    TextButton(onClick = { submit { TravelTasks.cancel(context, task!!) } }) { Text("중단", color = Atlas.pine) }
                } else {
                    Button(onClick = { if (retry) submit { TravelTasks.retry(context, task!!) } else start() },
                        colors = ButtonDefaults.buttonColors(containerColor = Atlas.pine),
                        modifier = Modifier.testTag("library-reanalyze"),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp)) {
                        Text(if (retry) "이어하기" else "시작")
                    }
                }
            }
            if (running) {
                LinearProgressIndicator(progress = { task!!.progress }, modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp), color = Atlas.pine)
            } else {
                Text("기존 분석 결과 재사용 · 새 모델은 대륙당 약 23~51MB", color = Atlas.secondary, fontSize = 12.sp)
                if (task != null && !task.finishedAnalysis) Text(task.message, color = Atlas.pine, fontSize = 13.sp, lineHeight = 18.sp)
                if (retry) TextButton(onClick = { start() }) { Text("전체 여행 처음부터 다시 분석", color = Atlas.pine) }
            }
            error?.let { Text(it, color = MaterialTheme.colorScheme.error, fontSize = 13.sp) }
        }
    }
}
