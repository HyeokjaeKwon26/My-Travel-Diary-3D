package com.traveler.feature.video.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import com.traveler.feature.map.Atlas
import com.traveler.feature.trip.BookImage
import com.traveler.feature.video.*

@Composable
internal fun ReviewPanel(issues: List<ReviewFinding>, plan: FilmPlan, at: Float, enabled: Boolean,
                         expanded: Boolean, toggle: () -> Unit,
                         toBook: Boolean, setBook: (Boolean)->Unit,
                         jump: (Float,Boolean)->Unit, apply: (FilmEdit,String)->Unit) {
    val chosen = remember(plan) { plan.selection }
    val pacing = remember(plan) { plan.pacing() }
    Column(Modifier.fillMaxWidth().background(Atlas.well,RoundedCornerShape(16.dp)).padding(10.dp),
        verticalArrangement=Arrangement.spacedBy(6.dp)) {
        Row(Modifier.fillMaxWidth().clickable(enabled=enabled, onClick=toggle).testTag("review.toggle"),
            verticalAlignment=Alignment.CenterVertically) {
            Text("여행 검토",Modifier.weight(1f),color=Atlas.deep,fontWeight=FontWeight.Bold)
            Text(if (expanded) "접기" else "확인할 곳 "+issues.size+"개  ›",color=Atlas.pine,fontSize=14.sp)
        }
        val marks=remember(plan) { plan.photos.map { it.displayStartStorySeconds to it.displayEndStorySeconds } }
        val span=plan.seconds.coerceAtLeast(.01f)
        val currentJump by rememberUpdatedState(jump)
        Canvas(Modifier.fillMaxWidth().height(44.dp).testTag("review.track")
            .pointerInput(plan,enabled) {
                if (enabled) detectTapGestures { point -> currentJump(span*(point.x/size.width).coerceIn(0f,1f),false) }
            }) {
            val px=size.width/span
            val y=size.height*.42f
            drawRect(Atlas.rule,Offset(0f,y),Size(size.width,8.dp.toPx()))
            for ((a,b) in marks) drawRect(Atlas.pine,Offset(a*px,y),Size(maxOf(2f,(b-a)*px),8.dp.toPx()))
            for (issue in issues) drawCircle(Atlas.brass,3.dp.toPx(),Offset(issue.time*px,y-6.dp.toPx()))
            drawLine(Atlas.deep,Offset(at*px,0f),Offset(at*px,size.height),2.dp.toPx())
        }
        if (expanded) {
            Text("초록은 사진, 금색 점은 검토할 곳입니다. 시간대를 누르면 지도와 영상이 함께 이동합니다.",color=Atlas.secondary,fontSize=12.sp,lineHeight=17.sp)
            if (pacing!=null) {
                Text(pacing.name+" · 사진 "+pacing.changed+"장에 어울리는 길이를 제안합니다.",fontWeight=FontWeight.Bold,color=Atlas.pine,fontSize=14.sp)
                Text("직접 정한 시간과 대표 사진, 동영상은 유지됩니다.",fontSize=12.sp,color=Atlas.secondary)
                FilledTonalButton({ apply(pacing.edit,"") },enabled=enabled,modifier=Modifier.testTag("review.pace")) { Text("추천 시간으로 미리보기") }
            }
            if (issues.isEmpty()) Text("자동 검사에서 발견한 항목이 없습니다. 공유 전 사진과 위치를 확인하세요.",fontSize=13.sp)
            LazyRow(horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                itemsIndexed(issues) { i, issue ->
                    val change = remember(chosen,issue) { issue.change(chosen) }
                    Column(Modifier.width(260.dp).background(Atlas.card,RoundedCornerShape(12.dp)).padding(10.dp)) {
                        Row(verticalAlignment=Alignment.CenterVertically) {
                            Text(issue.kind.title,Modifier.weight(1f),color=Atlas.deep,fontWeight=FontWeight.Bold)
                            Text(clockText(issue.time),color=Atlas.pine,fontSize=12.sp)
                        }
                        Text(issue.detail,color=Atlas.secondary,fontSize=13.sp,lineHeight=18.sp)
                        Row {
                            TextButton({ jump(issue.time,false) },enabled=enabled,modifier=Modifier.testTag("review.jump."+i)) { Text("장면 보기") }
                            TextButton({ jump(issue.time,true) },enabled=enabled) { Text("구간 반복") }
                        }
                        if (change!=null) {
                            val proposed = checkNotNull(issue.suggestion)
                            Row(verticalAlignment=Alignment.CenterVertically) {
                                issue.photo?.let { BookImage(it.photo,Modifier.size(44.dp).clip(RoundedCornerShape(6.dp))); Text(" → ") }
                                BookImage(proposed.photo,Modifier.size(50.dp).clip(RoundedCornerShape(6.dp)))
                                TextButton({ apply(change,proposed.mediaId) }, enabled=enabled,modifier=Modifier.testTag("review.apply."+i)) {
                                    Text(if (issue.photo==null) "이 사진 추가" else "교체")
                                }
                            }
                        }
                    }
                }
            }
            HorizontalDivider(color=Atlas.rule)
            Row(verticalAlignment=Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("사진책에도 반영",fontWeight=FontWeight.Bold,color=Atlas.deep,fontSize=14.sp)
                    Text("완료할 때 자동 구성된 날짜에만 하루 최대 3장을 저장합니다. 직접 정한 페이지와 대표 사진은 유지됩니다.",color=Atlas.secondary,fontSize=12.sp,lineHeight=17.sp)
                }
                Switch(toBook,setBook,enabled=enabled && plan.photos.isNotEmpty(),modifier=Modifier.testTag("review.book"))
            }
        }
    }
}
