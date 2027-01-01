package com.traveler.feature.map

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import com.traveler.core.common.geo.GeoPoint
import com.traveler.core.model.GeometryProvenance
import com.traveler.feature.map.renderer.TravelPlaybackState
import com.traveler.feature.map.story.StoryEpisode
import com.traveler.feature.map.story.TravelStoryTimeline
import kotlin.math.*

private val forest=Color(0xff153d35)
private val amber=Color(0xffffcc78)
private val paper=Color(0xfffaf8f1)

internal fun TravelStoryTimeline.jumpTo(index:Int):Float {
    val episode=episodes.getOrNull(index) ?: return 0f
    val span=totalStoryDurationSeconds.coerceAtLeast(.001f)
    val start=progressFor(episode.stableId,episode.startTimestampEpochMs)
    return (start+minOf(.016f, episode.durationStorySeconds * .1f)/span).coerceIn(0f,1f)
}

/** A north-up route diagram. Each leg is drawn independently; no false line across a gap. */
@Composable private fun RouteDiagram(t:TravelStoryTimeline, indices:List<Int>, state:TravelPlaybackState) {
    val path=remember(t,indices) {
        val center=state.currentPosition
        val scale=cos(Math.toRadians(center.latitude)).coerceAtLeast(.02)
        fun point(p:GeoPoint)=Offset((Math.IEEEremainder(p.longitude-center.longitude,360.0)*scale).toFloat(),
            (center.latitude-p.latitude).toFloat())
        indices.map { i->
            val ep=t.episodes[i]
            val points=when(ep) {
                is StoryEpisode.VisitEpisode -> if(ep.visit.placeName=="Private place") emptyList() else listOf(point(ep.visit.location))
                is StoryEpisode.MovementEpisode -> if(ep.segment.isRecordingGap) emptyList() else {
                    val p=ep.pathPoints
                    val n=min(90,p.size)
                    List(n){ point(p[it*(p.size-1)/max(1,n-1)]) }
                }
            }
            i to points
        }
    }
    Canvas(Modifier.fillMaxWidth().height(120.dp).clip(RoundedCornerShape(16.dp)).background(forest)) {
        val all=path.flatMap{it.second}
        if(all.isEmpty()) return@Canvas
        val here=state.episodeIndex in indices && !state.isRecordingGap && state.currentVisit?.placeName!="Private place"
        val x0=min(if(here) 0f else Float.MAX_VALUE,all.minOf{it.x})
        val x1=max(if(here) 0f else -Float.MAX_VALUE,all.maxOf{it.x})
        val y0=min(if(here) 0f else Float.MAX_VALUE,all.minOf{it.y})
        val y1=max(if(here) 0f else -Float.MAX_VALUE,all.maxOf{it.y})
        val k=min((size.width-40.dp.toPx())/max(.001f,x1-x0),(size.height-40.dp.toPx())/max(.001f,y1-y0))
        fun pos(p:Offset)=center+(p-Offset((x1+x0)/2,(y1+y0)/2))*k
        val dash=PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(),5.dp.toPx()))
        for((i,points) in path) {
            val ep=t.episodes[i] as? StoryEpisode.MovementEpisode ?: continue
            val observed=ep.segment.geometryProvenance in setOf(GeometryProvenance.OBSERVED,GeometryProvenance.SIMPLIFIED_OBSERVED)
            for(j in 1 until points.size) if(abs(points[j].x-points[j-1].x)<180)
                drawLine(if(i==state.episodeIndex) amber else Color(0xff95c5b5),
                    pos(points[j-1]),pos(points[j]),2.dp.toPx(),pathEffect=if(observed) null else dash)
        }
        for((i,points) in path) if(t.episodes[i] is StoryEpisode.VisitEpisode && points.isNotEmpty())
            drawCircle(paper,4.dp.toPx(),pos(points.first()))
        if(here) {
            drawCircle(forest,10.dp.toPx(),pos(Offset.Zero))
            drawCircle(amber,7.dp.toPx(),pos(Offset.Zero))
        }
    }
}

@Composable internal fun RouteDirectory(t:TravelStoryTimeline,state:TravelPlaybackState,close:()->Unit,go:(Float)->Unit) {
    val app=androidx.compose.ui.platform.LocalContext.current.applicationContext
    val chapter by key(t) {
        produceState(remember(t){PlaceChapters(t)}, t) {
            value=kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { PlaceResolver.prepareChapters(app,t) }
        }
    }
    val day=chapter.days.getOrNull(state.episodeIndex) ?: if(state.isEndCardActive) chapter.days.lastOrNull() else chapter.days.firstOrNull()
    var single by remember { mutableStateOf(day!=null) }
    val visible=remember(t,single,day,chapter) { t.episodes.indices.filter { !single || chapter.days[it]==day } }
    val photos=remember(t){t.photoMoments.groupBy { it.parentEpisodeIndex }}
    Dialog(onDismissRequest=close,properties=DialogProperties(usePlatformDefaultWidth=false)) {
        Surface(Modifier.safeDrawingPadding().padding(14.dp).widthIn(max=540.dp).fillMaxWidth()
            .heightIn(max=710.dp).testTag("route-directory"),shape=RoundedCornerShape(23.dp),color=paper,contentColor=forest) {
            Column(Modifier.padding(horizontal=18.dp,vertical=10.dp)) {
                Row(verticalAlignment=Alignment.CenterVertically) {
                    Text("여정 둘러보기",Modifier.weight(1f),fontSize=19.sp,fontWeight=FontWeight.Bold)
                    TextButton(onClick=close){Text("닫기",color=forest)}
                }
                LazyColumn(Modifier.weight(1f,fill=false)) {
                    item {
                        if(day!=null) Row(verticalAlignment=Alignment.CenterVertically){
                            Text(if(single) day.toString() else "여행 전체",Modifier.weight(1f),fontWeight=FontWeight.Bold)
                            TextButton(onClick={ single=!single }) { Text(if(single) "전체 경로 보기" else "이날만 보기",color=forest) }
                        }
                        RouteDiagram(t,visible,state)
                        Text("금색은 현재 위치 · 점선은 추정 경로",Modifier.padding(vertical=8.dp),fontSize=12.sp)
                        Text("기록을 누르면 그 장면부터 재생합니다.",fontSize=13.sp)
                        if(visible.isEmpty()) Text("표시할 위치 기록이 없습니다.",Modifier.padding(vertical=14.dp))
                    }
                    items(visible,key={it}) { i ->
                        val ep=t.episodes[i]
                        val visit=(ep as? StoryEpisode.VisitEpisode)?.visit
                        val segment=(ep as? StoryEpisode.MovementEpisode)?.segment
                        val hidden=visit?.placeName=="Private place"
                        val gap=segment?.isRecordingGap==true
                        val frames=photos[i].orEmpty()
                        val photo=frames.firstOrNull { !it.photo.isVideo }?.photo
                        val title=when {
                            hidden -> "비공개 장소"
                            gap -> "기록 없는 구간"
                            visit!=null -> chapter.caption(visit) ?: "머문 곳"
                            else -> chapter.leg(i) ?: "이동 구간"
                        }
                        val badge=when {
                            hidden || gap -> "위치 숨김"
                            visit?.isUserOverride==true -> "직접 기록"
                            visit!=null -> if(visit.confidence<.75f || visit.publicCaption()==null) "추정 방문지" else "방문 기록"
                            segment?.geometryProvenance==GeometryProvenance.OBSERVED ||
                                segment?.geometryProvenance==GeometryProvenance.SIMPLIFIED_OBSERVED -> "관측 경로"
                            else -> "추정 경로"
                        }
                        Row(Modifier.padding(vertical=4.dp).fillMaxWidth().clip(RoundedCornerShape(12.dp))
                            .background(if(i==state.episodeIndex) Color(0xffdaebe2) else Color.White)
                            .clickable(enabled=!hidden && !gap,onClickLabel="이 장면으로 이동") { go(t.jumpTo(i)) }
                            .testTag("chapter-$i").padding(12.dp),verticalAlignment=Alignment.CenterVertically) {
                            if(photo!=null && !hidden && !gap) AsyncImage(photo.contentUriString,null,
                                Modifier.padding(end=10.dp).size(52.dp).clip(RoundedCornerShape(8.dp)),contentScale=ContentScale.Crop)
                            Column(Modifier.weight(1f)){
                                Text(title,fontWeight=FontWeight.Bold,maxLines=2,overflow=TextOverflow.Ellipsis)
                                Text(listOfNotNull(if(!single) chapter.days[i].toString() else null,badge,
                                    if(!hidden && !gap && frames.isNotEmpty()) "사진·영상 ${frames.size}" else null,
                                    if(i==state.episodeIndex) "현재" else null).joinToString(" · "),fontSize=12.sp)
                            }
                            if(!hidden && !gap) Text("  ›",fontSize=22.sp)
                        }
                    }
                }
            }
        }
    }
}
