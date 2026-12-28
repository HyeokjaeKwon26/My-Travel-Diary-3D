package com.traveler.feature.atlas

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*

internal fun PublicRoute.card():Bitmap {
    require(lines.isNotEmpty())
    val result=Bitmap.createBitmap(1080,1080,Bitmap.Config.ARGB_8888)
    val c=Canvas(result)
    c.drawColor(0xff102e32.toInt())
    val pen=Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color=0xffa6e6ce.toInt(); strokeWidth=5f; strokeCap=Paint.Cap.ROUND
    }
    val left=lines.minOf { minOf(it.x,it.endX) }
    val right=lines.maxOf { maxOf(it.x,it.endX) }
    val top=lines.minOf { minOf(it.y,it.endY) }
    val bottom=lines.maxOf { maxOf(it.y,it.endY) }
    val scale=minOf(900.0/(right-left),690.0/(bottom-top))
    fun x(n:Double)=(540+(n-(left+right)/2)*scale).toFloat()
    fun y(n:Double)=(490+(n-(top+bottom)/2)*scale).toFloat()
    pen.textSize=32f
    c.drawText("MY TRAVEL DIARY",80f,96f,pen)
    for (s in lines) c.drawLine(x(s.x),y(s.y),x(s.endX),y(s.endY),pen)
    pen.color=0xffffd0a2.toInt()
    pen.textSize=54f
    c.drawText(java.lang.String.format(java.util.Locale.ROOT,"%.1f km",metres/1000),80f,990f,pen)
    pen.textSize=29f; pen.textAlign=Paint.Align.RIGHT
    c.drawText("VISIBLE ROUTE",1000f,985f,pen)
    return result
}

@Composable internal fun PublicCard(policy:PublicAreas) {
    val context=LocalContext.current
    val scope=rememberCoroutineScope()
    var status by remember(policy) { mutableStateOf("") }
    val render by key(policy) { produceState<Pair<PublicRoute,Bitmap?>?>(null) {
        value=withContext(Dispatchers.Default) {
            val route=policy.route()
            route to route.takeIf { it.lines.isNotEmpty() }?.card()
        }
    } }
    val card=render?.second
    // Only export the exact reviewed raster. A configuration change drops pending approval.
    var approved by remember(policy) { mutableStateOf<Bitmap?>(null) }
    val save=rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("image/png")) { uri ->
        val bitmap=approved
        approved=null
        if (uri!=null && bitmap!=null && bitmap===card) scope.launch {
            status=try {
                withContext(Dispatchers.IO) {
                    checkNotNull(context.contentResolver.openOutputStream(uri,"wt")).use {
                        check(bitmap.compress(Bitmap.CompressFormat.PNG,100,it))
                    }
                }
                "경로 카드를 저장했습니다."
            } catch (e:CancellationException) { throw e }
            catch (_:Exception) { "카드를 저장하지 못했습니다." }
        } else if (uri!=null) status="다시 확인한 뒤 저장하세요."
    }
    Column(verticalArrangement=Arrangement.spacedBy(8.dp)) {
        Text("경로 카드 · 별도 PNG",style=MaterialTheme.typography.titleMedium)
        if (card!=null) {
            Image(card.asImageBitmap(),"공개할 경로",Modifier.fillMaxWidth().aspectRatio(1f))
            Text("선분 ${render?.first?.omitted}개 제외 · 표시한 경로의 거리만 합산했습니다. 지명과 사진은 빠지지만 모양으로 장소를 짐작할 수 있습니다. 원본 영상에는 이 설정이 적용되지 않습니다.")
            OutlinedButton({ approved=card; save.launch("journey.png") },enabled=approved==null) { Text("이 카드 저장") }
        } else Text(if (render==null) "경로 확인 중" else "공개할 수 있는 경로가 없습니다.")
        if (status.isNotEmpty()) Text(status)
    }
}
