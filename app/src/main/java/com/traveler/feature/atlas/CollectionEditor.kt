package com.traveler.feature.atlas

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.*
import coil.compose.AsyncImage
import com.traveler.core.media.TripMediaFiles
import com.traveler.core.media.allMedia
import com.traveler.core.model.Trip
import com.traveler.feature.map.Atlas
import kotlinx.coroutines.*
import java.io.File

@Composable
internal fun PhotoOnlyMovie(trip:Trip,close:()->Unit) {
    val context = LocalContext.current
    val frames by produceState<List<Plate>?>(null,trip) {
        value=withContext(Dispatchers.IO) {
            val shield = PhotoShield(trip)
            trip.allMedia().filterNot { it.isVideo }.sortedBy { it.timestampEpochMs ?: Long.MAX_VALUE }.map {
                Plate(trip.id,it.assignedDayIso.orEmpty(),TripMediaFiles.resolveMedia(context,trip.id,it),0, sensitive = shield.hidden(it))
            }
        }
    }
    val rows=frames
    MaterialTheme(colorScheme=Atlas.palette) {
        if (rows!=null) CollectionEditor(rows, emptyList(), null,close,photoTrip=true)
        else Dialog(close) { CircularProgressIndicator() }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun CollectionEditor(frames:List<Plate>, picks:List<Plate>,year:String?,close:()->Unit,strict:Boolean=false,photoTrip:Boolean=false) {
    val context=LocalContext.current
    val scope=rememberCoroutineScope()
    var reveal by rememberSaveable { mutableStateOf(false) }
    val visible=remember(frames,reveal) { if (reveal) frames else frames.filterNot { it.sensitive } }
    val protected=remember(frames) { frames.count { it.sensitive } }
    val index=remember(visible) { visible.associateBy { it.key } }
    var keys by rememberSaveable { mutableStateOf(ArrayList(picks.map { it.key })) }
    val order = remember(keys,index) { keys.mapNotNull(index::get) }
    var stock by rememberSaveable { mutableStateOf(Stock.LINEN) }
    var message by remember { mutableStateOf<String?>(null) }
    var saved by remember { mutableStateOf<Pair<android.net.Uri,String>?>(null) }
    LaunchedEffect(keys,stock) { saved=null; message=null }
    var job by remember { mutableStateOf<Job?>(null) }
    val view=LocalView.current
    val bars=remember(view,LocalConfiguration.current) {
        androidx.core.view.ViewCompat.getRootWindowInsets(view)?.getInsets(
            androidx.core.view.WindowInsetsCompat.Type.systemBars() or
                androidx.core.view.WindowInsetsCompat.Type.displayCutout())
    }
    val height=with(LocalDensity.current) {
        (view.rootView.height-(bars?.top ?: 0)-(bars?.bottom ?: 0)).coerceAtLeast(1).toDp()
    }
    val viewport=Modifier.heightIn(max=height).fillMaxSize()
        .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
    DisposableEffect(view,job) {
        val previous=view.keepScreenOn
        if (job!=null) view.keepScreenOn=true
        onDispose { view.keepScreenOn=previous }
    }
    var progress by remember { mutableFloatStateOf(0f) }
    var inspect by rememberSaveable { mutableStateOf<String?>(null) }
    fun toggle(key:String) {
        keys=when {
            key in keys -> ArrayList(keys-key)
            keys.size<60 -> ArrayList(keys+key)
            else -> { message="한 번에 60장까지 담을 수 있습니다."; keys }
        }
    }
    fun step(i:Int, delta:Int) {
        if (i+delta in keys.indices) keys=ArrayList(keys).apply { add(i+delta, removeAt(i)) }
    }
    var showPoster by rememberSaveable { mutableStateOf(false) }
    var confirm by remember { mutableStateOf<String?>(null) }
    var approved by rememberSaveable { mutableStateOf<String?>(null) }
    fun edition(kind:String) = TripMediaFiles.hash(buildString {
        appendLine(kind)
        appendLine(stock.name)
        order.forEach {
            appendLine(TripMediaFiles.hash(it.key))
            appendLine(TripMediaFiles.hash(it.photo.contentUriString))
        }
    })
    fun save(uri:android.net.Uri?,video:Boolean,poster:Boolean=false) {
        val token=approved
        approved=null
        if (uri==null || job!=null || order.isEmpty() || (strict && video)) return
        val kind=if(poster) "PNG" else if(video) "MP4" else "PDF"
        if (strict && token != edition(kind)) {
            message="사진이나 순서가 달라졌습니다. 다시 확인해 주세요."
            return
        }
        val frozen=order.toList()
        val paper=stock
        val reel=ImageReel(context,frozen.map { it.photo },paper,year,
            chapters=if (year!=null) chapterNumbers(frozen) else emptyList())
        message=null
        saved=null
        progress=0f
        job=scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    val temp=File.createTempFile("edition-",if(poster) ".png" else if(video) ".mp4" else ".pdf",context.cacheDir)
                    try {
                        if (poster) temp.outputStream().use { Poster.print(context,frozen,paper,year,it) }
                        else if (video) reel.movie(temp) { progress=it }
                        else temp.outputStream().use { out -> reel.pdf(out) { progress=it } }
                        ensureActive()
                        checkNotNull(context.contentResolver.openOutputStream(uri,"wt")).use { output ->
                            temp.inputStream().use { input -> input.copyTo(output) }
                        }
                    } finally { temp.delete() }
                }
                saved=uri to if (poster) "image/png" else if (video) "video/mp4" else "application/pdf"
                message=if (poster) "포스터를 저장했습니다." else if (video) "영상을 저장했습니다." else "PDF를 저장했습니다."
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { message=e.message ?: "저장 위치와 사진을 확인해 주세요." }
            finally { job=null }
        }
    }
    val png=rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("image/png")) { save(it,false,true) }
    val pdf=rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { save(it,false) }
    val movie=rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("video/mp4")) { save(it,true) }
    fun launch(kind:String) {
        if (strict) approved=edition(kind)
        when(kind) {
            "PNG" -> png.launch("travel-print.png")
            "PDF" -> pdf.launch("photographs.pdf")
            "MP4" -> movie.launch("photographs.mp4")
        }
    }
    fun request(kind:String) {
        if (strict) confirm=kind else launch(kind)
    }
    val title=when {
        strict -> "위치 없는 화보"
        photoTrip -> "사진으로 영상 만들기"
        year!=null -> "${year} 연간 하이라이트"
        else -> "여행 화보집"
    }
    val running=job!=null
    Dialog({ if (!running) close() },properties=DialogProperties(usePlatformDefaultWidth=false)) {
        Surface(viewport,color=Atlas.paper) {
            Column(Modifier.fillMaxSize()) {
                Row(Modifier.padding(horizontal=10.dp),verticalAlignment=Alignment.CenterVertically) {
                    IconButton(close,enabled=!running) { Icon(Icons.Default.Close,"편집 닫기") }
                    Text(title,Modifier.weight(1f),fontSize=19.sp,fontWeight=FontWeight.Bold)
                    Text("${order.size} / 60",color=Atlas.copper)
                }
                LazyVerticalGrid(GridCells.Adaptive(100.dp),Modifier.weight(1f).testTag("plate-grid"),
                    contentPadding=PaddingValues(14.dp),horizontalArrangement=Arrangement.spacedBy(6.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                    item(span={ GridItemSpan(maxLineSpan) }) {
                        Column(verticalArrangement=Arrangement.spacedBy(8.dp)) {
                            Text("사진을 길게 누르면 확대됩니다. 지도, 지명, 원본 소리와 촬영 정보는 빠집니다. 사진 속 얼굴과 글자는 그대로 보입니다.",
                                fontSize=14.sp,color=Atlas.secondary,lineHeight=21.sp)
                            if (year!=null && order.isNotEmpty()) Text(
                                "연간 영상 · 여행 ${order.distinctBy { it.trip }.size}개 · ${chapterNumbers(order).last()}장으로 구성합니다. 여행이나 달이 바뀌면 새 장이 시작됩니다.",
                                fontSize=14.sp,color=Atlas.copper)
                            if (protected > 0) {
                                Row(verticalAlignment=Alignment.CenterVertically) {
                                    Text("집·직장 표시 지점 500m 안의 사진 ${protected}장 숨기기",Modifier.weight(1f),fontSize=14.sp)
                                    Switch(!reveal, { hide ->
                                        if (hide) keys=ArrayList(order.filterNot { it.sensitive }.map { it.key })
                                        reveal=!hide
                                    },enabled=!running)
                                }
                            }
                            if (!strict && !photoTrip) Text("날짜별로 최대 네 장을 골랐습니다.",fontSize=13.sp,color=Atlas.secondary)
                            Row(verticalAlignment=Alignment.CenterVertically) {
                                Stock.entries.forEach { kind ->
                                    FilterChip(stock == kind,{stock=kind},{Text(kind.display)},enabled=!running)
                                    Spacer(Modifier.width(6.dp))
                                }
                                Spacer(Modifier.weight(1f))
                                TextButton({ keys=ArrayList(if (keys.isEmpty()) picks.map { it.key } else emptyList()) },
                                    enabled=!running && (keys.isNotEmpty() || picks.isNotEmpty())) {
                                    Text(if (keys.isEmpty()) "추천 담기" else "비우기")
                                }
                            }
                            if (order.isNotEmpty()) {
                                Text("상영 순서",fontWeight=FontWeight.Bold)
                                LazyRow(horizontalArrangement=Arrangement.spacedBy(9.dp)) {
                                    itemsIndexed(order,key={_,p->p.key}) { i,p ->
                                        Column(Modifier.background(Color(stock.paper),RoundedCornerShape(10.dp)).padding(5.dp)) {
                                            AsyncImage(p.photo.contentUriString,"${i+1}번째 사진",Modifier.size(110.dp,99.dp)
                                                .clickable { inspect=p.key },contentScale=ContentScale.Fit)
                                            Row(verticalAlignment=Alignment.CenterVertically) {
                                                IconButton({step(i,-1)},Modifier.size(44.dp),enabled=!running && i>0) {
                                                    Icon(Icons.Default.ChevronLeft,"앞으로 이동",tint=Color(stock.ink).copy(if(i==0).25f else 1f))
                                                }
                                                Text((i+1).toString(),Modifier.width(22.dp),color=Color(stock.ink))
                                                IconButton({step(i,1)},Modifier.size(44.dp),enabled=!running && i<order.lastIndex) {
                                                    Icon(Icons.Default.ChevronRight,"뒤로 이동",tint=Color(stock.ink).copy(if(i==order.lastIndex).25f else 1f))
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                            Text(if (visible.isEmpty()) "현재 선택할 수 있는 사진이 없습니다." else "사진 선택",fontWeight=FontWeight.Bold)
                        }
                    }
                    items(visible,key={it.key}) { p ->
                        val n=keys.indexOf(p.key)
                        Box(Modifier.aspectRatio(1f).clip(RoundedCornerShape(10.dp)).background(Atlas.well)
                            .semantics { selected=n>=0 }
                            .combinedClickable(enabled=!running,onClick={toggle(p.key)},onLongClick={inspect=p.key})) {
                            AsyncImage(p.photo.contentUriString,"사진 선택",Modifier.matchParentSize(),contentScale=ContentScale.Crop)
                            if (n>=0) {
                                Box(Modifier.matchParentSize().border(3.dp,Atlas.brass,RoundedCornerShape(10.dp)))
                                Text((n+1).toString(),Modifier.padding(6.dp).background(Atlas.deep,RoundedCornerShape(12.dp))
                                    .padding(horizontal=9.dp,vertical=3.dp),color=Color.White)
                            }
                        }
                    }
                }
                message?.let { note ->
                    Row(Modifier.padding(horizontal=16.dp),verticalAlignment=Alignment.CenterVertically) {
                        Text(note,Modifier.weight(1f),color=Atlas.copper)
                        saved?.takeIf { !running }?.let { (uri,type) ->
                            TextButton({
                                val intent=android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                                    this.type=type
                                    putExtra(android.content.Intent.EXTRA_STREAM,uri)
                                    clipData=android.content.ClipData.newRawUri("photographs",uri)
                                    addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                }
                                runCatching { context.startActivity(android.content.Intent.createChooser(intent,"공유")) }
                                    .onFailure { message="저장한 파일을 파일 앱에서 공유해 주세요." }
                            }) { Text("공유하기") }
                        }
                    }
                }
                if (running) {
                    LinearProgressIndicator(progress={progress},modifier=Modifier.fillMaxWidth())
                    Row(Modifier.padding(horizontal=16.dp),verticalAlignment=Alignment.CenterVertically) {
                        Text("만드는 중   ${(progress*100).toInt()}%",Modifier.weight(1f))
                        TextButton({job?.cancel()}) { Text("취소") }
                    }
                } else Row(Modifier.padding(12.dp),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                    OutlinedButton({showPoster=true},Modifier.weight(1f),enabled=order.isNotEmpty()) { Text("포스터") }
                    OutlinedButton({request("PDF")},Modifier.weight(1f),enabled=order.isNotEmpty()) { Text("화보 PDF") }
                    if (!strict) Button({request("MP4")},Modifier.weight(1f),enabled=order.isNotEmpty()) { Text("음악 영상") }
                }
            }
        }
        if (showPoster && order.isNotEmpty()) {
            val picture by produceState<android.graphics.Bitmap?>(null,order,stock,year) {
                try { value=withContext(Dispatchers.IO) { Poster.draw(context,order,stock,year,720) } }
                catch (e:CancellationException) { throw e }
                catch (_:Exception) { message="포스터에 사용할 사진 원본을 확인하세요.";showPoster=false }
            }
            Dialog({ showPoster=false },properties=DialogProperties(usePlatformDefaultWidth=false)) {
                Column(viewport.background(Color(stock.paper)).padding(18.dp),verticalArrangement=Arrangement.spacedBy(12.dp)) {
                    Text("여행 포스터",color=Color(stock.ink),style=MaterialTheme.typography.headlineSmall)
                    Text("앞에서부터 최대 네 장을 사용합니다. 사진의 가장자리가 잘릴 수 있습니다.",color=Color(stock.ink))
                    Box(Modifier.weight(1f).fillMaxWidth(),contentAlignment=Alignment.Center) {
                        val image=picture
                        if(image==null) CircularProgressIndicator()
                        else Image(image.asImageBitmap(),"저장할 포스터",Modifier.fillMaxSize(),contentScale=ContentScale.Fit)
                    }
                    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
                        TextButton({showPoster=false}) { Text("닫기",color=Color(stock.ink)) }
                        Button({showPoster=false;request("PNG")},enabled=picture!=null) { Text("PNG 저장") }
                    }
                }
            }
        }
        confirm?.let { kind ->
            val shown=if (kind=="PNG") order.take(4) else order
            AlertDialog(onDismissRequest={confirm=null}, title={Text("공유 전 마지막 확인")},
                text={
                    Column(verticalArrangement=Arrangement.spacedBy(10.dp)) {
                        Text("$kind · 사진 ${shown.size}장")
                        Text("여행 제목과 위치 정보는 담지 않습니다. 사진 속 얼굴, 주소와 차량 번호는 그대로 보입니다. 뺄 사진을 눌러 주세요.")
                        LazyVerticalGrid(GridCells.Adaptive(86.dp),Modifier.heightIn(max=340.dp),
                            horizontalArrangement=Arrangement.spacedBy(5.dp),verticalArrangement=Arrangement.spacedBy(5.dp)) {
                            items(shown.size) { i ->
                                val p=shown[i]
                                Box(Modifier.aspectRatio(1f).background(Atlas.well).clickable {
                                    confirm=null
                                    inspect=p.key
                                }) {
                                    AsyncImage(p.photo.contentUriString,"${i+1}번째 사진 검토",Modifier.matchParentSize(),contentScale=ContentScale.Fit)
                                    Text((i+1).toString(),Modifier.background(Atlas.pine).padding(3.dp),color=Color.White)
                                }
                            }
                        }
                    }
                }, dismissButton={TextButton({confirm=null}) {Text("편집으로")}},
                confirmButton={Button({confirm=null;launch(kind)},enabled=shown.isNotEmpty()) {Text("확인 후 저장")}})
        }
        inspect?.let { key -> index[key]?.let { p ->
            Dialog({inspect=null},properties=DialogProperties(usePlatformDefaultWidth=false)) {
                Column(viewport.background(Color(stock.paper)).padding(16.dp)) {
                    AsyncImage(p.photo.contentUriString,"선택한 사진 크게 보기",Modifier.weight(1f).fillMaxWidth(),contentScale=ContentScale.Fit)
                    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceEvenly) {
                        TextButton({inspect=null}) {Text("닫기",color=Color(stock.ink))}
                        Button({toggle(key);inspect=null},enabled=!running) {Text(if(key in keys) "제외하기" else "담기")}
                    }
                }
            }
        } }
    }
}
