package com.traveler.feature.home

import android.content.Context
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.*
import androidx.compose.ui.text.font.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import coil.compose.AsyncImage
import com.traveler.core.model.*
import com.traveler.feature.trip.BookPhotoPicker
import com.traveler.feature.map.ReadingPosition
import kotlinx.coroutines.*
import java.util.Locale

internal data class DayTile(val date: String, val number: Int, val name: String, val image: MediaItem?)
internal data class Album(val cover: MediaItem?, val days: List<DayTile>, val photosOnly: Boolean = false)
private enum class LayoutMode(val label: String) { FEATURE("표지"), GRID("앨범"), LIST("목록") }

internal fun filterAlbums(trips: List<Trip>, year: String?, country: String?, month: Int?): List<Trip> =
    trips.filter { trip ->
        (year == null || year in trip.startDateIso.take(4)..trip.endDateIso.take(4)) &&
            (country == null || country in trip.countries) &&
            (month == null || trip.startDateIso.drop(5).take(2).toIntOrNull() == month)
    }

@Composable
private fun CoverArt(item: MediaItem?, modifier: Modifier) {
    Box(modifier.background(Brush.linearGradient(listOf(Color(0xff5a8978), Color(0xff183f3a))))) {
        Icon(Icons.Default.Landscape, null, Modifier.align(Alignment.Center).size(76.dp), tint = Color.White.copy(alpha=.25f))
        if (item != null) AsyncImage(item.contentUriString, null, Modifier.fillMaxSize(), contentScale=ContentScale.Crop)
    }
}

@Composable
private fun ChangeCover(id: String, vm: HomeViewModel, close: () -> Unit) {
    val scope = rememberCoroutineScope()
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf(false) }
    val choices by produceState<Pair<String?, List<MediaItem>>?>(null, id) {
        try { value = vm.coverChoices(id) }
        catch (e: CancellationException) { throw e }
        catch (_: Exception) { error = true }
    }
    val loaded=choices
    if (error || loaded == null || loaded.second.isEmpty() || saving) {
        AlertDialog(onDismissRequest = { if (!saving) close() },
            title = { Text("여행 표지") },
            text = { when {
                error -> Text("표지를 변경하지 못했습니다. 사진 보관 상태를 확인해 주세요.")
                saving || loaded == null -> LinearProgressIndicator(Modifier.fillMaxWidth())
                else -> Text("표지로 고를 사진이 없습니다.")
            } }, confirmButton = { if (!saving) TextButton(onClick=close) { Text("닫기") } })
    } else BookPhotoPicker(loaded.second, listOfNotNull(loaded.first), 1, close) { ids ->
        saving = true
        scope.launch {
            try { vm.saveCover(id, ids.firstOrNull()); close() }
            catch (e: CancellationException) { throw e }
            catch (_: Exception) { saving=false; error=true }
        }
    }
}

@Composable
private fun AlbumMenu(trip: Trip, cover: () -> Unit, remove: () -> Unit, film: () -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { expanded=true }, modifier=Modifier.testTag("album-menu-"+trip.id)) {
            Icon(Icons.Default.MoreHoriz, "여행 관리", tint=Color.White, modifier=Modifier
                .background(Color(0xaa102b25),RoundedCornerShape(16.dp)).padding(5.dp).size(22.dp))
        }
        DropdownMenu(expanded,{expanded=false}) {
            DropdownMenuItem({Text("표지 바꾸기")},{ expanded=false;cover() }, leadingIcon={Icon(Icons.Default.Photo,null)})
            DropdownMenuItem({Text("영상 만들기")},{ expanded=false;film() }, leadingIcon={Icon(Icons.Default.Movie,null)})
            DropdownMenuItem({Text("휴지통으로 이동")},{ expanded=false;remove() }, leadingIcon={Icon(Icons.Default.DeleteOutline,null)})
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun AlbumLibrary(vm: HomeViewModel, trips: List<Trip>, sort: TripSort, ascending: Boolean,
                          open: (String)->Unit, launch: (String,String)->Unit,
                          atlas: ()->Unit, shelf: ()->Unit, remove: (Trip)->Unit, migration: ()->Unit) {
    val context=LocalContext.current
    val prefs=remember { context.getSharedPreferences("library_views",Context.MODE_PRIVATE) }
    var style by rememberSaveable { mutableStateOf(prefs.getString("layout",null)) }
    val mode=LayoutMode.entries.find { it.name==style } ?: LayoutMode.FEATURE
    var year by rememberSaveable { mutableStateOf<String?>(null) }
    var country by rememberSaveable { mutableStateOf<String?>(null) }
    var month by rememberSaveable { mutableStateOf<Int?>(null) }
    var choose by rememberSaveable { mutableStateOf<String?>(null) }
    var options by remember { mutableStateOf(false) }
    val years=remember(trips) { trips.flatMap { trip ->
        val start=trip.startDateIso.take(4).toIntOrNull() ?: return@flatMap emptyList()
        val end=trip.endDateIso.take(4).toIntOrNull() ?: start
        (start..end.coerceIn(start,start+100)).map { it.toString() }
    }.distinct().sortedDescending() }
    val countries=remember(trips) { trips.flatMap { it.countries }.filter { it.isNotBlank() }.distinct().sorted() }
    val rows=remember(trips,year,country,month) { filterAlbums(trips,year,country,month) }
    val selected=listOfNotNull(year,country,month?.let { "${it}월" }).joinToString(" · ")
    val grid=rememberLazyGridState()
    val scope=rememberCoroutineScope()
    val revision by vm.albumRevision.collectAsState()
    val position=remember { ReadingPosition(context) }
    val lastId = prefs.getString("lastTrip",null)
    val recent = remember(rows,lastId) { rows.firstOrNull { it.id == lastId } }
    choose?.let { id -> ChangeCover(id,vm) { choose=null } }
    if (options) {
        AlertDialog(onDismissRequest={options=false},title={ Text("서재 보기") },text={
            Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(6.dp)) {
                @Composable fun group(title:String, entries:List<String>, active:String?, pick:(String)->Unit) {
                    Text(title,fontWeight=FontWeight.Bold)
                    LazyRow(horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                        items(entries) { text -> FilterChip(active==text, {pick(text)}, {Text(text)}) }
                    }
                }
                group("화면", LayoutMode.entries.map{it.label},mode.label) { label ->
                    style=LayoutMode.entries.first{it.label==label}.name
                    prefs.edit().putString("layout",style).apply()
                }
                group("정렬",TripSort.entries.map{it.label},sort.label) { label ->vm.setSort(TripSort.entries.first{it.label==label},ascending) }
                TextButton({vm.setSort(sort,!ascending)}) { Text(if (ascending) "↑ 오름차순" else "↓ 내림차순") }
                if(years.isNotEmpty()) group("여행 연도",years,year) {year=if(year==it)null else it}
                if(countries.isNotEmpty()) group("방문 국가",countries,country) {country=if(country==it)null else it}
                group("출발한 달",(1..12).map{"${it}월"},month?.let{"${it}월"}) { val n=it.dropLast(1).toInt();month=if(month==n)null else n }
            }
        },confirmButton={TextButton({options=false;scope.launch{grid.scrollToItem(0)}}){Text("${rows.size}개 보기")}},
            dismissButton={TextButton({year=null;month=null;country=null}){Text("필터 초기화")}})
    }
    val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
    val columns = when (mode) {
        LayoutMode.GRID -> GridCells.Adaptive(148.dp * scale.coerceAtMost(1.65f))
        LayoutMode.FEATURE -> GridCells.Adaptive(352.dp * scale.coerceAtMost(1.4f))
        LayoutMode.LIST -> GridCells.Fixed(1)
    }
    LazyVerticalGrid(columns=columns,
        state=grid,contentPadding=PaddingValues(start=16.dp,end=16.dp,bottom=18.dp),
        horizontalArrangement=Arrangement.spacedBy(10.dp),verticalArrangement=Arrangement.spacedBy(12.dp)) {
        item(span={GridItemSpan(maxLineSpan)},key="tools") {
            Column {
                FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("여행 서재",Modifier.align(Alignment.CenterVertically),fontSize=21.sp,fontWeight=FontWeight.Bold,letterSpacing=(-.6).sp)
                    Row(verticalAlignment=Alignment.CenterVertically) {
                    TextButton(shelf,contentPadding=PaddingValues(horizontal=8.dp)) {
                        Icon(Icons.Default.Search,null,Modifier.size(18.dp));Text(" 기록 찾기",fontSize=13.sp)
                    }
                    IconButton({ options=true }) { Icon(Icons.Default.Tune,"서재 보기와 정렬") }
                    }
                }
                if (recent != null && rows.size > 1) {
                    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        TextButton({open(recent.id)}) {
                            Text("최근 본 여행  ·  "+recent.title, maxLines=1,overflow=TextOverflow.Ellipsis)
                        }
                        if (position.read(recent.id)>0f) TextButton({launch(recent.id,"play")}) { Text("이어보기") }
                        TextButton({launch(recent.id,"film")}) { Text("영상 만들기") }
                    }
                }
                com.traveler.feature.atlas.AtlasEntry(atlas)
                Spacer(Modifier.height(8.dp))
                LibraryAnalysisCard(trips)
                if(selected.isNotEmpty()) InputChip(true,{year=null;month=null;country=null},{Text(selected)},trailingIcon={Icon(Icons.Default.Close,"필터 해제")})
            }
        }
        if(rows.isEmpty()) item(span={GridItemSpan(maxLineSpan)}) {
            Column {
                Text("조건에 맞는 여행이 없습니다.")
                TextButton({year=null;month=null;country=null}) { Text("검색 조건 지우기") }
            }
        }
        items(rows,key={it.id},contentType={mode}) { trip ->
            if(mode==LayoutMode.LIST) {
                TripCard(trip,{open(trip.id)},{remove(trip)})
            } else {
                val album by produceState<Album?>(null,trip,revision) { value=vm.album(trip.id) ?: Album(null, emptyList()) }
                val current=album
                val progress=remember(trip) { position.read(trip.id) }
                val gridMode=mode==LayoutMode.GRID
                Column(verticalArrangement=Arrangement.spacedBy(6.dp)) {
                    Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp))
                        .testTag("trip-card-"+trip.id).clickable { open(trip.id) }) {
                        CoverArt(current?.cover,Modifier.matchParentSize())
                        Box(Modifier.matchParentSize().background(Brush.verticalGradient(listOf(Color.Transparent,
                            Color(0x9712241f),Color(0xe009211d)))))
                        Column(Modifier.fillMaxWidth().heightIn(min=if(gridMode) 194.dp else 256.dp)
                            .padding(if(gridMode) 13.dp else 19.dp),verticalArrangement=Arrangement.Bottom) {
                            Spacer(Modifier.height(40.dp))
                            Text(if(gridMode) trip.startDateIso else trip.startDateIso.replace('-','.')+"   —   "+trip.endDateIso.replace('-','.'),
                                color=Color.White,fontSize=12.sp,letterSpacing=.6.sp)
                            Text(copyTitle(trip),color=Color.White,fontFamily=FontFamily.Serif,fontWeight=FontWeight.Bold,
                                fontSize=if(gridMode) 18.sp else 25.sp,lineHeight=if(gridMode) 23.sp else 33.sp,maxLines=2,overflow=TextOverflow.Ellipsis)
                            if(!gridMode) {
                                val distance=String.format(Locale.KOREA,"%,.1f km",trip.totalDistanceMeters/1000.0)
                                Text(listOfNotNull(trip.visitSummary.representativeNames.firstOrNull(),distance,"사진·영상 ${trip.totalMediaCount}개").joinToString("  ·  "),
                                    color=Color.White,fontSize=13.sp,maxLines=2,overflow=TextOverflow.Ellipsis)
                                Spacer(Modifier.height(12.dp))
                                Button({launch(trip.id,if(current?.photosOnly==true)"film" else "play")},modifier=Modifier.heightIn(min=48.dp).testTag("album-play-"+trip.id),
                                    colors=ButtonDefaults.buttonColors(containerColor=Color(0xfffff7e5),contentColor=Color(0xff123b31))) {
                                    Icon(Icons.Default.PlayArrow,null,Modifier.size(19.dp))
                                    Text(if(current?.photosOnly==true)" 사진 영상 만들기" else if(progress>0f)" 이어보기  ·  ${(progress*100).toInt()}%" else " 여정 재생",fontWeight=FontWeight.Bold)
                                }
                            }
                        }
                        Box(Modifier.align(Alignment.TopEnd)) {
                            AlbumMenu(trip,{choose=trip.id},{remove(trip)},{launch(trip.id,"film")})
                        }
                    }
                    if (!gridMode && current == null && trip.totalMediaCount > 0) {
                        Spacer(Modifier.fillMaxWidth().height(48.dp))
                        BoxWithConstraints(Modifier.fillMaxWidth()) {
                            val width = if (trip.startDateIso == trip.endDateIso) maxWidth.coerceAtMost(340.dp)
                                else (maxWidth * .43f).coerceIn(132.dp, 208.dp)
                            Spacer(Modifier.width(width).height((width * .6f).coerceAtMost(142.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(12.dp)))
                        }
                        Spacer(Modifier.height(54.dp))
                    }
                    if(!gridMode && current!=null && current.days.isNotEmpty()){
                        Row(verticalAlignment=Alignment.CenterVertically) {
                            Text("날짜별로 보기",Modifier.weight(1f),fontWeight=FontWeight.Bold)
                            TextButton({open(trip.id)}) {Icon(Icons.Default.Map,null,Modifier.size(17.dp));Text(if(current.photosOnly)" 일기 보기" else " 지도에서 보기")}
                        }
                        BoxWithConstraints(Modifier.fillMaxWidth()) {
                            val tileWidth = if (current.days.size == 2) ((maxWidth - 10.dp) / 2).coerceAtMost(280.dp)
                                else if (current.days.size == 1) maxWidth.coerceAtMost(340.dp)
                                else (maxWidth * .43f).coerceIn(132.dp, 208.dp)
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                items(current.days, key = { it.date }) { day ->
                                    Column(Modifier.width(tileWidth).clip(RoundedCornerShape(12.dp))
                                        .testTag("album-day-" + day.number).clickable { launch(trip.id, "day-" + day.date) }) {
                                        CoverArt(day.image, Modifier.fillMaxWidth().height((tileWidth * .6f).coerceAtMost(142.dp))
                                            .clip(RoundedCornerShape(12.dp)))
                                        Text(day.number.toString() + "일차  ·  " + day.date.takeLast(5).replace('-', '.'),
                                            color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp,
                                            modifier = Modifier.padding(top = 6.dp))
                                        Text(day.name, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                }
                            }
                        }
                        Spacer(Modifier.height(6.dp))
                    }
                }
            }
        }
        item(span={GridItemSpan(maxLineSpan)},key="migration") {MigrationButton(onImport=migration)}
    }
}
