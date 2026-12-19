package com.traveler.feature.atlas

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.traveler.core.common.geo.*
import com.traveler.feature.map.Atlas
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlin.math.roundToInt

@kotlinx.serialization.Serializable
internal data class VisitPrint(val point:GeoPoint,val label:String,val placeId:String?,val image:Plate)
internal data class ReturnVisit(val before:VisitPrint,val after:VisitPrint,val days:Long,val metres:Double,val count:Int)

/** Link actual photographs of a stop, never a different stop's day cover. Use a fixed
 * first observation as the spatial reference so a chain of visits cannot drift. */
internal fun returnVisits(days:List<AtlasDay>, year:String?=null):List<ReturnVisit> {
    val groups=mutableMapOf<String,MutableList<MutableList<VisitPrint>>>()
    val spaces=Regex("""[\s\p{Punct}]+""")
    for(day in days.sortedBy { it.date }) {
        if(runCatching { LocalDate.parse(day.date) }.isFailure) continue
        for(print in day.prints) {
            if(print.image.sensitive) continue
            val normalized=print.label.lowercase().replace(spaces,"")
            if(normalized in setOf("unknown","inferredhome","inferredwork","home","work","집","회사","")) continue
            val clusters=groups.getOrPut(normalized) { mutableListOf() }
            val group=clusters.firstOrNull { list ->
                val first=list.first()
                val same=first.placeId!=null && first.placeId==print.placeId
                val conflict=first.placeId!=null && print.placeId!=null && !same
                !conflict && GeodesicUtils.distanceMeters(first.point,print.point) <= if(same) 400.0 else 150.0
            }
            if(group==null) clusters.add(mutableListOf(print))
            else if(group.none { it.image.trip==print.image.trip } && group.last().image.day!=day.date)
                group.add(print)
        }
    }
    return groups.values.flatten().mapNotNull { group ->
        val first=group.first()
        val last=group.lastOrNull { year==null || it.image.day.startsWith(year) } ?: return@mapNotNull null
        val gap=ChronoUnit.DAYS.between(LocalDate.parse(first.image.day), LocalDate.parse(last.image.day))
        if(gap<14 || first.image.key==last.image.key) return@mapNotNull null
        ReturnVisit(first,last,gap,GeodesicUtils.distanceMeters(first.point,last.point),group.indexOf(last)+1)
    }.sortedWith(compareByDescending<ReturnVisit> { it.after.image.day }.thenByDescending { it.days }).take(18)
}

@Composable internal fun ReturnGallery(pairs:List<ReturnVisit>,open:(String,String)->Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val cardWidth=maxWidth.coerceAtMost(440.dp) * if(pairs.size>1) .93f else 1f
        LazyRow(horizontalArrangement=Arrangement.spacedBy(12.dp)) {
            items(pairs) { pair ->
                Column(Modifier.width(cardWidth).clip(RoundedCornerShape(20.dp)).background(Atlas.deep).padding(14.dp),
                    verticalArrangement=Arrangement.spacedBy(10.dp)) {
                    Text(pair.after.label,color=Atlas.card,fontSize=20.sp,fontWeight=FontWeight.Bold,maxLines=2,overflow=TextOverflow.Ellipsis)
                    Text("${pair.days}일 사이  ·  ${pair.count}번의 여행  ·  두 지점 간 ${pair.metres.roundToInt()}m",color=Atlas.brass,fontSize=12.sp)
                    Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                        for(print in listOf(pair.before,pair.after)) Column(Modifier.weight(1f).clickable { open(print.image.trip,print.image.day) }) {
                            AsyncImage(print.image.photo.contentUriString,"${print.image.day} 기록 열기",
                                Modifier.fillMaxWidth().aspectRatio(.82f).clip(RoundedCornerShape(10.dp)),contentScale=ContentScale.Crop)
                            Text(print.image.day.replace("-",".")+"  ↗",Modifier.padding(top=6.dp),color=Atlas.paper,fontSize=13.sp)
                        }
                    }
                }
            }
        }
    }
}
