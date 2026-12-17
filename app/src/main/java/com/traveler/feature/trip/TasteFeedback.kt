package com.traveler.feature.trip

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.traveler.core.media.PhotoTaste
import com.traveler.core.model.MediaItem

@Composable internal fun TasteFeedback(trip:String,photo:MediaItem) {
    val context=LocalContext.current
    val subject=PhotoTaste.categories[photo.visualFeatures?.category] ?: return
    if (!remember(trip,photo.id) { PhotoTaste.learns(context) }) return
    var choice by remember(trip,photo.id) { mutableIntStateOf(PhotoTaste.hint(context,trip,photo.id)) }
    Row(Modifier.horizontalScroll(rememberScrollState()),verticalAlignment=Alignment.CenterVertically,
        horizontalArrangement=Arrangement.spacedBy(10.dp)) {
        Text("$subject 추천",color=Color.White,fontSize=13.sp)
        for (sign in listOf(1,-1)) FilterChip(choice==sign,{
            choice=if(choice==sign) 0 else sign
            PhotoTaste.respond(context,trip,photo,choice)
        },{Text(if(sign==1) "더 자주" else "덜 자주")},colors=FilterChipDefaults.filterChipColors(
                labelColor=Color.White,selectedContainerColor=Color(0xFFF4B860),selectedLabelColor=Color.Black))
    }
    if(choice!=0) Text("다음에 열 때 반영합니다. 다시 누르면 취소됩니다.",color=Color.LightGray,fontSize=12.sp)
}
