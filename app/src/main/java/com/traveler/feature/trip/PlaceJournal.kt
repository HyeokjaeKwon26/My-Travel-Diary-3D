package com.traveler.feature.trip

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import com.traveler.core.common.geo.OfflineCityResolver
import com.traveler.core.media.*
import com.traveler.core.model.*
import com.traveler.feature.map.Atlas
import kotlinx.coroutines.*

internal data class VisitSpread(val title:String, val day:String, val frames:List<PlaceFrame>,val inferred:Int,val guide:StopGuide?)

internal fun spreads(trip:Trip):List<VisitSpread> {
    val planner=PlaceStories()
    val shield=com.traveler.feature.atlas.PhotoShield(trip)
    return trip.days.flatMap { day ->
        day.items.mapIndexedNotNull { index, item ->
            if(item !is TripDayItem.VisitItem || item.photos.none { !it.isVideo }) return@mapIndexedNotNull null
            val leg=day.items.getOrNull(index-1) as? TripDayItem.MovementItem
            val approach=leg?.takeIf { !it.segment.isRecordingGap && item.visit.startTimestampEpochMs-it.segment.endTimestampEpochMs in 0..3600000L }
            val v=item.visit
            val frames=planner.frames(item,approach?.photos.orEmpty())
            VisitSpread(OfflineCityResolver.getEffectivePlaceName(v.placeName,v.isUserOverride,v.location,v.placeAddress).displayName,
                day.dateIso, frames,
                item.photos.count { it.locationConfidence==LocationConfidenceLevel.VISIT_INFERRED && it.location==null },
                if(shield.hidden(v)) null else StopGuide.find(v,frames))
        }
    }
}

@Composable internal fun PlaceJournal(trip:Trip, refresh:()->Unit, open:(MediaItem)->Unit, edit:(String,Writing)->Unit) {
    var show by rememberSaveable(trip.id) { mutableStateOf(false) }
    var settings by rememberSaveable(trip.id) { mutableStateOf(false) }
    val photos=remember(trip) { trip.memoryPhotos() }
    if(photos.none { !it.isVideo }) return
    val recognized=remember(photos) { photos.count { it.visualFeatures?.subjectCandidate!=null && it.visualFeatures.category!="food" } }
    Surface({ show=true },color=Atlas.deep,shape=RoundedCornerShape(16.dp)) {
        Row(Modifier.fillMaxWidth().padding(16.dp),verticalAlignment=Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("장소별 사진 이야기",fontSize=18.sp,fontWeight=FontWeight.Bold,color=Color.White)
                Text(if(recognized>0) "명소 후보 ${recognized}장  ·  장면별로 보기" else "풍경과 추억 보기  ·  명소 인식 설정",
                    color=Atlas.tint,fontSize=13.sp)
            }
            Text("→",color=Atlas.brass,fontSize=23.sp)
        }
    }
    if (!show) return
    var lang by rememberSaveable { mutableStateOf(Writing.KO) }
    val context=LocalContext.current
    val pages by produceState<List<VisitSpread>?>(null,trip) { value=withContext(Dispatchers.Default) { spreads(trip) } }
    Dialog({ show=false },properties=DialogProperties(usePlatformDefaultWidth=false)) {
        Surface(Modifier.padding(10.dp).widthIn(max=640.dp).fillMaxWidth().fillMaxHeight(.94f),
            color=Atlas.paper,shape=RoundedCornerShape(22.dp)) {
            Column {
                Row(Modifier.fillMaxWidth().padding(start=18.dp,end=6.dp,top=6.dp),verticalAlignment=Alignment.CenterVertically) {
                    Text("장소별 이야기",Modifier.weight(1f),fontSize=19.sp,color=Atlas.deep,fontWeight=FontWeight.Bold)
                    TextButton({settings=true}) { Text("명소 인식") }
                    TextButton({show=false}) { Text("닫기") }
                }
                LazyColumn(contentPadding=PaddingValues(16.dp),verticalArrangement=Arrangement.spacedBy(20.dp)) {
                    item { WriterLanguages(lang) { lang=it } }
                    if(pages==null) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
                    if(pages?.isEmpty()==true) item {
                        Text("사진이 연결된 방문지가 없습니다. 사진 편집에서 날짜와 장소를 지정하면 여기에 모입니다.",color=Atlas.secondary)
                    }
                    items(pages.orEmpty()) { page ->
                        Column(verticalArrangement=Arrangement.spacedBy(8.dp)) {
                            Text(page.day.replace("-","  /  "),fontSize=12.sp,color=Atlas.copper,letterSpacing=1.sp)
                            Text(lang.place(page.title),fontSize=23.sp,color=Atlas.deep,fontFamily=FontFamily.Serif,lineHeight=29.sp)
                            if(page.inferred>0) Text("앞뒤 사진으로 방문지 추정  ·  ${page.inferred}장",color=Atlas.secondary,fontSize=12.sp)
                            page.frames.firstOrNull()?.let { Frame(it,Modifier.fillMaxWidth(),open,true,lang) }
                            for(pair in page.frames.drop(1).chunked(2)) Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                                pair.forEach { Frame(it,Modifier.weight(1f).aspectRatio(if(pair.size==1) 2f else 1f),open,false,lang) }
                            }
                            page.guide?.let { guide ->
                                Text(guide.describe(lang),fontSize=14.sp,color=Atlas.pine,lineHeight=21.sp)
                                TextButton({
                                    val url=android.net.Uri.Builder().scheme("https").authority(lang.name.lowercase()+".wikipedia.org")
                                        .appendPath("w").appendPath("index.php").appendQueryParameter("search",guide.searchTitle).build()
                                    try { context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW,url)) }
                                    catch(_:android.content.ActivityNotFoundException) {
                                        android.widget.Toast.makeText(context,"브라우저를 찾지 못했습니다.",android.widget.Toast.LENGTH_SHORT).show()
                                    }
                                }) { Text(lang.text("위키백과에서 지명 검색 ↗","Look up on Wikipedia ↗","Wikipedia で調べる ↗")) }
                            }
                            OutlinedButton({show=false;edit(page.day,lang)},Modifier.fillMaxWidth()) {
                                Text(lang.text("이날 일기 초안 쓰기","Draft this day’s entry","この日の下書き"))
                            }
                        }
                    }
                    item { Text("촬영 순서와 직접 고른 대표 사진은 유지합니다. 장소 추정은 사진 편집에서 바꿀 수 있습니다.",color=Atlas.secondary,fontSize=13.sp) }
                }
            }
        }
    }
    if (settings) ModelManager(trip,{settings=false}) { settings=false;show=false;refresh() }
}

@Composable private fun Frame(frame:PlaceFrame, modifier:Modifier, open:(MediaItem)->Unit, lead:Boolean, lang:Writing) {
    val scene=frame.scene
    var ratio by remember(frame.photo.id) { mutableFloatStateOf(1.46f) }
    val layout=if(lead) modifier.aspectRatio(ratio) else modifier
    val caption=when(scene.role) {
        SceneRole.VIEW -> lang.text(scene.role.title,"The view","この場所の風景")
        SceneRole.PEOPLE -> lang.text(scene.role.title,"Portraits","人物")
        SceneRole.EXPERIENCE -> lang.text(scene.role.title,"Food & activities","グルメと体験")
        SceneRole.ROAD -> lang.text(scene.role.title,"On the way","移動中")
        SceneRole.DETAIL -> lang.text(scene.role.title,"From that day","その日の記録")
    }
    Box(layout.clip(RoundedCornerShape(14.dp)).background(Atlas.midnight).clickable { open(frame.photo) }) {
        AsyncImage(frame.photo.contentUriString,caption,Modifier.matchParentSize(),
            contentScale=if(lead) ContentScale.Fit else ContentScale.Crop,
            onSuccess={ state ->
                val d=state.result.drawable
                if(lead && d.intrinsicHeight>0) ratio=(d.intrinsicWidth.toFloat()/d.intrinsicHeight).coerceIn(.68f,2.1f)
            })
        Column(Modifier.align(Alignment.BottomStart).fillMaxWidth()
            .background(Brush.verticalGradient(listOf(Color.Transparent,Color.Black.copy(alpha=.84f))))
            .padding(12.dp,26.dp,12.dp,12.dp)) {
            Text(caption,color=Color.White,fontWeight=FontWeight.Bold,fontSize=14.sp)
            if(scene.subject!=null) Text((if(scene.corroborated) lang.text("주변과 일치 · ","Map match · ","地名と一致 · ") else lang.text("사진 속 후보 · ","Possible subject · ","写真の候補 · "))+lang.place(scene.subject),
                color=Atlas.brass,fontSize=12.sp,maxLines=2)
            else if(scene.matchingTags) Text(lang.text("근처 · ","Nearby · ","周辺 · ")+scene.nearby,color=Atlas.brass,fontSize=12.sp,maxLines=2)
        }
    }
}

@Composable private fun ModelManager(trip:Trip,close:()->Unit,apply:()->Unit) {
    val context=LocalContext.current
    val scope=rememberCoroutineScope()
    val suggested=remember(trip) { trip.landmarkPlan().values.toSet() }
    val jobs by com.traveler.core.tasks.TravelTasks.state.collectAsState()
    val running = jobs.any { it.kind in listOf(com.traveler.core.tasks.REANALYZE,com.traveler.core.tasks.SINGLE_ANALYSIS) && it.active }
    var active by remember { mutableStateOf<RegionModel?>(null) }
    var progress by remember { mutableFloatStateOf(0f) }
    var state by remember { mutableStateOf(RegionModel.entries.filter { it.installed(context) }) }
    var error by remember { mutableStateOf("") }
    LaunchedEffect(running) { state = RegionModel.entries.filter { it.installed(context) } }
    AlertDialog(onDismissRequest=close,title={Text("사진 속 명소 찾기")},text={
        Column(Modifier.verticalScroll(rememberScrollState())) {
            Text("필요한 대륙만 받으세요. Google Landmarks 모델을 Kaggle에서 내려받고 사진은 기기에서 분석합니다. 추천 지역은 대략적인 위치 기준입니다.",fontSize=13.sp)
            if (running) Text("전체 여행을 분석 중입니다. 작업이 끝나면 모델을 변경할 수 있습니다.")
            for(region in RegionModel.entries.sortedByDescending { it in suggested }) {
                Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(region.title,fontWeight=FontWeight.SemiBold)
                        Text((if(region in suggested) "추천  ·  " else "")+"${region.size/1000000} MB",fontSize=12.sp)
                    }
                    TextButton(enabled=active==null && !running,onClick={
                        active=region;progress=0f;error=""
                        scope.launch {
                            try {
                                if(region in state) region.remove(context)
                                else region.install(context) { progress=it }
                                state=RegionModel.entries.filter { it.installed(context) }
                            } catch(e:CancellationException) { throw e }
                              catch(_:Exception) { error="처리하지 못했습니다. 연결과 저장 공간을 확인하고 다시 시도하세요." }
                            finally { active=null }
                        }
                    }) { Text(when { active==region -> "${(progress*100).toInt()}%"; region in state -> "삭제"; else -> "받기" }) }
                }
            }
            if(active!=null) LinearProgressIndicator({progress},Modifier.fillMaxWidth())
            if(error.isNotEmpty()) Text(error,color=MaterialTheme.colorScheme.error)
            Text("모델을 바꾼 후 이 여행을 다시 분석하세요. 삭제해도 이전 분석 기록은 다시 분석할 때까지 남습니다. 인식 결과는 후보이며 원본과 지명을 바꾸지 않습니다.",fontSize=12.sp)
            Text("장소 자료  ·  GeoNames (geonames.org), CC BY 4.0, 발췌·가공\nGoogle Landmarks v1  ·  Apache 2.0",fontSize=11.sp)
        }
    },confirmButton={Button(apply,enabled=active==null && !running){Text("이 여행 다시 분석")}},
        dismissButton={TextButton(close){Text(if(active==null) "닫기" else "취소")}})
}
