package com.traveler.feature.atlas

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.*
import androidx.compose.ui.text.font.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import coil.compose.AsyncImage
import com.traveler.core.media.PhotoTaste
import com.traveler.core.model.Trip
import com.traveler.feature.home.HomeViewModel
import com.traveler.feature.map.Atlas
import java.time.LocalDate
import java.util.Locale

@Composable
internal fun AtlasEntry(open: () -> Unit) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Atlas.deep)
        .testTag("open-atlas").clickable(onClick = open).padding(horizontal=16.dp,vertical=13.dp),
        verticalAlignment=Alignment.CenterVertically, horizontalArrangement=Arrangement.spacedBy(13.dp)) {
        Icon(Icons.Default.Public,null,tint=Atlas.brass,modifier=Modifier.size(30.dp))
        Column(Modifier.weight(1f)) {
            Text("나의 세계 지도",color=Atlas.paper,fontWeight=FontWeight.Bold,fontSize=17.sp)
            Text("지구본  ·  여행 통계  ·  연간 화보",color=Atlas.tint,fontSize=13.sp)
        }
        Icon(Icons.Default.ChevronRight,null,tint=Atlas.paper)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AtlasScreen(vm: HomeViewModel, trips: List<Trip>, back: () -> Unit, open: (String,String) -> Unit) {
    BackHandler(onBack=back)
    var tastes by rememberSaveable { mutableStateOf(false) }
    var revision by remember { mutableIntStateOf(0) }
    var year by rememberSaveable { mutableStateOf<String?>(null) }
    var globe by rememberSaveable { mutableStateOf(true) }
    var printing by rememberSaveable { mutableStateOf(false) }
    var progress by remember { mutableIntStateOf(0) }
    val archive by key(trips, revision) {
        produceState<TravelArchive?>(null) {
            progress = 0
            value = vm.archive(trips) { progress = it }
        }
    }
    MaterialTheme(colorScheme=Atlas.palette) {
        if (tastes) TasteDialog({ tastes=false }) { revision++; tastes=false }
        Scaffold(containerColor=Atlas.paper,topBar={
            TopAppBar(title={ Text("나의 세계 지도",fontWeight=FontWeight.Bold,fontSize=21.sp) },
                colors=TopAppBarDefaults.topAppBarColors(containerColor=Atlas.paper),
                navigationIcon={ IconButton(back) { Icon(Icons.AutoMirrored.Filled.ArrowBack,"서재로") } },
                actions={ TextButton({tastes=true}) { Icon(Icons.Default.Tune,null,Modifier.size(18.dp)); Text(" 사진 취향") } })
        }) { pad ->
            val all = archive
            if (all == null) {
                Column(Modifier.padding(pad).padding(24.dp)) {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                    Text("여행을 펼치고 있습니다   $progress / ${trips.size}")
                }
            } else {
                val selectedYear = year?.takeIf { it in all.years }
                val data = remember(all,selectedYear) { all.year(selectedYear) }
                var focus by remember(data) { mutableStateOf<AtlasDay?>(null) }
                var rotation by rememberSaveable(selectedYear) { mutableIntStateOf(0) }
                val memories = remember(data,rotation) { data.memories(LocalDate.now(),rotation) }
                val highlights = remember(data) { data.highlights() }
                val returns by key(all,selectedYear) {
                    produceState<List<ReturnVisit>>(emptyList()) {
                        value=kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { returnVisits(all.days,selectedYear) }
                    }
                }
                val list = rememberLazyListState()
                var center by remember { mutableIntStateOf(0) }
                LaunchedEffect(center) { if (center > 0) list.animateScrollToItem(1) }
                var reviewing by rememberSaveable(selectedYear) { mutableStateOf(false) }
                if (reviewing) MemoirEditor(data,selectedYear) { reviewing=false }
                if (printing) CollectionEditor(data.frames,highlights,selectedYear,{ printing=false })
                LazyColumn(Modifier.padding(pad).fillMaxSize().testTag("atlas-list"), state=list,
                    contentPadding=PaddingValues(start=16.dp,end=16.dp,bottom=36.dp),verticalArrangement=Arrangement.spacedBy(12.dp)) {
                    item {
                        LazyRow(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                            items(listOf<String?>(null)+all.years) { y ->
                                FilterChip(selectedYear==y,{year=y},{Text(y?.let { "${it}년" } ?: "모든 여행")})
                            }
                        }
                    }
                    item {
                        Row(verticalAlignment=Alignment.CenterVertically) {
                            Text(if (selectedYear==null) "여행의 발자취" else "${selectedYear}년의 발자취",
                                Modifier.weight(1f),fontSize=18.sp,fontWeight=FontWeight.Bold)
                            SingleMode("지도",!globe) { globe=false }
                            SingleMode("지구본",globe) { globe=true }
                        }
                        Spacer(Modifier.height(8.dp))
                        EarthMap(data,globe,focus) { focus=it }
                        if (data.start == null) Text("이 기간에는 위치가 기록된 여행이 없습니다.",Modifier.padding(top=8.dp))
                        if (data.failed > 0) Text("여행 ${data.failed}개를 불러오지 못해 집계에서 제외했습니다.", color=MaterialTheme.colorScheme.error)
                    }
                    val active = focus
                    if (active != null) item {
                        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Atlas.tint)
                            .clickable { open(active.trip,active.date) }.padding(12.dp),verticalAlignment=Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(active.title,fontWeight=FontWeight.Bold)
                                Text("${active.date}   ·   ${active.heading}",fontSize=13.sp)
                                Text("이날의 일기 열기  →",color=Atlas.pine,fontWeight=FontWeight.Bold)
                            }
                            IconButton({ focus=null }) { Icon(Icons.Default.Close,"선택 해제") }
                        }
                    }
                    item { Stats(data) }
                    if(returns.isNotEmpty()) item {
                        Section("다시 찾은 곳")
                        ReturnGallery(returns,open)
                    }
                    if (data.frames.isNotEmpty()) item {
                        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Atlas.deep)
                            .testTag("annual-edition").clickable { printing=true }.padding(14.dp),
                            verticalAlignment=Alignment.CenterVertically) {
                            highlights.firstOrNull()?.let { lead ->
                                AsyncImage(lead.photo.contentUriString,null,Modifier.size(68.dp,84.dp)
                                    .clip(RoundedCornerShape(5.dp)),contentScale=ContentScale.Crop)
                            }
                            Column(Modifier.weight(1f).padding(start=14.dp)) {
                                Text(if (selectedYear == null) "여행 화보집" else "${selectedYear} 연간 하이라이트",
                                    color=Atlas.paper,fontWeight=FontWeight.Bold,fontSize=18.sp)
                                Text("추천 ${highlights.size}장   ·   PDF, 포스터, 음악 영상",color=Atlas.brass,fontSize=13.sp)
                                Text("사진 고르고 순서 바꾸기  →",color=Atlas.tint,fontSize=13.sp)
                            }
                        }
                    }
                    if (data.days.isNotEmpty()) item {
                        OutlinedButton({reviewing=true},Modifier.fillMaxWidth()) {
                            Text(if (selectedYear==null) "내 여행 회고 쓰기" else "${selectedYear}년 여행 회고 쓰기")
                        }
                    }
                    if (memories.isNotEmpty()) item {
                        Row(verticalAlignment=Alignment.CenterVertically) {
                            Box(Modifier.weight(1f)) { Section("오늘 다시 만나는 추억") }
                            if(data.frames.count { !it.sensitive }>1) TextButton({rotation++}) { Text("다른 추억") }
                        }
                        LazyRow(horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                            items(memories) { (day,reason) ->
                                Box(Modifier.width(222.dp).height(190.dp).clip(RoundedCornerShape(16.dp))
                                    .background(Atlas.deep).clickable { open(day.trip,day.date) }) {
                                    AsyncImage(day.frames.first().photo.contentUriString,null,Modifier.matchParentSize(),contentScale=ContentScale.Crop)
                                    Box(Modifier.matchParentSize().background(Brush.verticalGradient(listOf(Color.Transparent,Color(0xe608201d)))))
                                    Column(Modifier.padding(14.dp).align(Alignment.BottomStart)) {
                                        Text(reason,color=Atlas.brass,fontSize=13.sp,fontWeight=FontWeight.Bold)
                                        Text(day.title,color=Color.White,maxLines=2,overflow=TextOverflow.Ellipsis,fontSize=18.sp,fontWeight=FontWeight.Bold)
                                        Text(day.date,color=Color.White,fontSize=12.sp)
                                    }
                                }
                            }
                        }
                    }
                    item { Section("여행별로 보기") }
                    items(data.trips.values.toList(),key={it.first().trip}) { days ->
                        val day = days.firstOrNull { it.anchor != null } ?: days.first()
                        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Atlas.card)
                            .clickable { open(day.trip,day.date) }.padding(12.dp),verticalAlignment=Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(day.title,fontWeight=FontWeight.Bold)
                                Text("${days.minOf { it.date }}  ·  ${km(days.sumOf { it.meters })} km",fontSize=13.sp,color=Atlas.secondary)
                            }
                            if (day.anchor != null) TextButton({ focus=day;center++ }) { Text("지도에서") }
                            Icon(Icons.Default.ChevronRight,"일기 열기")
                        }
                    }
                }
            }
        }
    }
}

@Composable private fun SingleMode(name:String, selected:Boolean, pick:()->Unit) {
    TextButton(pick,colors=ButtonDefaults.textButtonColors(containerColor=if (selected) Atlas.deep else Color.Transparent,
        contentColor=if(selected) Atlas.paper else Atlas.pine)) { Text(name) }
}

@Composable private fun Section(text: String) {
    Text(text,Modifier.padding(top=10.dp,bottom=8.dp),fontWeight=FontWeight.Bold,fontSize=19.sp)
}
private fun km(meters:Double) = String.format(Locale.KOREA,"%,.1f",meters/1000)

@Composable
private fun Stats(data:TravelArchive) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Atlas.card).padding(16.dp)) {
        Text("이동 거리   ·   ${data.trips.size}개 여행",fontSize=13.sp,color=Atlas.secondary)
        Text(km(data.meters)+" km",fontSize=32.sp,fontFamily=FontFamily.Serif,fontWeight=FontWeight.Bold,color=Atlas.deep)
        HorizontalDivider(Modifier.padding(vertical=10.dp))
        Row {
            for ((label,n) in listOf("기록한 날" to data.dates,"방문 횟수" to data.visits,"사진·영상" to data.media))
                Column(Modifier.weight(1f)) {
                    Text(label,color=Atlas.secondary,fontSize=12.sp)
                    Text(String.format(Locale.KOREA,"%,d",n),fontSize=20.sp,fontWeight=FontWeight.Bold)
                }
        }
        if (data.days.any { it.estimated }) Text("촬영 지점 사이의 추정 거리 포함",fontSize=12.sp,color=Atlas.copper)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TasteDialog(close:()->Unit, updated:()->Unit) {
    val context=LocalContext.current
    var picks by remember { mutableStateOf(PhotoTaste.chosen(context)) }
    var learn by remember { mutableStateOf(PhotoTaste.learns(context)) }
    var avoid by remember { mutableStateOf(PhotoTaste.avoided(context)) }
    var strength by remember { mutableIntStateOf(PhotoTaste.influence(context)) }
    val learned=remember { PhotoTaste.learned(context) }
    val profile=remember(picks,avoid,strength,learn) {
        PhotoTaste.personalize(picks,avoid,if(learn) learned else emptyMap(),strength)
    }
    AlertDialog(onDismissRequest=close,title={ Text("사진 취향") },text={
        Column(Modifier.verticalScroll(rememberScrollState())) {
            Text("여정 재생, 자동 영상과 화보 추천에서 더 자주 보고 싶은 주제를 골라 보세요. 직접 편집한 장면은 유지됩니다.")
            FlowRow(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                PhotoTaste.categories.forEach { (id,name) ->
                    FilterChip(id in picks,{ picks=if(id in picks) picks-id else picks+id; avoid=avoid-id },{Text(name)})
                }
            }
            Text("덜 보고 싶은 주제",style=MaterialTheme.typography.titleSmall)
            FlowRow(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                PhotoTaste.categories.forEach { (id,name) ->
                    FilterChip(id in avoid,{ avoid=if(id in avoid) avoid-id else avoid+id; picks=picks-id },{Text(name)})
                }
            }
            Row(verticalAlignment=Alignment.CenterVertically) {
                Text("대표 사진과 더 자주·덜 자주 선택에서 배우기",Modifier.weight(1f))
                Switch(learn,{learn=it})
            }
            if (learn) {
                Text("학습한 취향 반영 · $strength%",style=MaterialTheme.typography.titleSmall)
                Slider(value=strength.toFloat(),onValueChange={ strength=it.toInt() },valueRange=0f..100f,steps=3)
                Text("0%에서는 직접 고른 주제만 반영합니다. 대표 사진은 항상 우선합니다.",fontSize=13.sp)
            }
            Text("이 기기에 사진 주제만 기록합니다. 변경 내용은 여행을 다시 열 때 반영됩니다.",fontSize=13.sp,color=Atlas.secondary)
            val more=profile.filterValues { it>0 }.keys.mapNotNull(PhotoTaste.categories::get)
            val less=profile.filterValues { it<0 }.keys.mapNotNull(PhotoTaste.categories::get)
            if(more.isNotEmpty()) Text("자주 추천   "+more.joinToString(" · "),fontSize=13.sp)
            if(less.isNotEmpty()) Text("덜 추천   "+less.joinToString(" · "),fontSize=13.sp)
            TextButton({ PhotoTaste.clear(context); updated() }) { Text("취향 기록 지우고 학습 끄기") }
        }
    },confirmButton={Button({PhotoTaste.set(context,picks,learn,avoid,strength);updated()}) {Text("적용")}},
        dismissButton={TextButton(close) {Text("취소")}})
}
