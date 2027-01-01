package com.traveler.feature.home

import android.content.Context
import com.traveler.feature.map.environment.*
import android.content.Intent
import android.media.MediaMetadataRetriever
import android.text.format.Formatter
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.traveler.core.media.RegionModel
import com.traveler.core.media.TripMediaFiles
import com.traveler.core.tasks.TravelTasks
import com.traveler.feature.video.TravelVideoExporter
import com.traveler.feature.video.VideoPlayerActivity
import kotlinx.coroutines.*
import java.io.File
import java.text.DateFormat
import java.util.Date

internal object FinishedFilms {
    fun directory(c: Context) = File(c.filesDir,"finished_videos")
    fun list(dir: File) = dir.listFiles().orEmpty().filter {
        it.isFile && it.extension == "mp4" && it.canonicalFile.parentFile == dir.canonicalFile
    }.sortedByDescending { it.lastModified() }
    fun markSaved(c: Context, file: File) {
        if (file.parentFile == directory(c)) prefs(c).edit().putBoolean("saved:"+file.name,true).apply()
    }
    fun prefs(c: Context) = c.getSharedPreferences("film_receipts",Context.MODE_PRIVATE)
    fun remove(c: Context,file: File) {
        require(file in list(directory(c)))
        check(file.delete()) { "파일을 삭제하지 못했습니다." }
        File(c.filesDir, "film_commits/${file.nameWithoutExtension}").delete()
        prefs(c).edit().remove("saved:"+file.name).remove(file.name).apply()
    }
}

private data class Usage(val films: List<File>,val lines: List<Pair<String,Long>>,val free: Long)
private fun usage(c: Context): Usage {
    val films = FinishedFilms.list(FinishedFilms.directory(c))
    fun File.bytesUsed() = walkTopDown().filter { it.isFile }.sumOf { it.length() }
    return Usage(films, listOf(
        "앱에 보관한 원본" to TripMediaFiles.root(c).bytesUsed(),
        "완성 영상 · ${films.size}편" to films.sumOf { it.length() },
        "지도 캐시" to File(c.cacheDir,"street_maps_v1").bytesUsed(),
        "경로 상세 지도" to RoutePack.folder(c).bytesUsed(),
        "상세 하천" to ChartStore.directory(c).bytesUsed(),
        "자연환경" to EnvironmentStore.bytes(c),
        "3D 지형" to File(c.filesDir,"terrain_tiles_v2").bytesUsed(),
        "명소 인식 모델" to RegionModel.entries.sumOf { it.file(c).length() },
        "영상 제작 임시 파일" to TravelVideoExporter.getExportTempDir(c).bytesUsed()
    ),c.filesDir.usableSpace)
}

@Composable internal fun StorageShelf(close: () -> Unit) {
    val c = LocalContext.current
    val scope = rememberCoroutineScope()
    val tasks by TravelTasks.state.collectAsState()
    var revision by remember { mutableIntStateOf(0) }
    var clearing by remember { mutableStateOf(false) }
    val usage by androidx.compose.runtime.key(revision) {
        produceState<Usage?>(null,revision) { value = withContext(Dispatchers.IO) { usage(c) } }
    }
    var deleting by remember { mutableStateOf<File?>(null) }
    var message by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    fun operation(action: suspend () -> String) {
        if (busy) return
        busy = true
        scope.launch {
            try { message = action(); revision++ }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) { message = e.message ?: "작업에 실패했습니다." }
            finally { busy = false }
        }
    }
    if (clearing) AlertDialog(onDismissRequest={clearing=false},title={Text("다운로드한 지도를 정리할까요?")},
        text={Text("모든 여행이 공유하는 상세 하천, 경로 상세 지도와 자연환경을 지웁니다. 고정하지 않은 3D 지형도 정리합니다. 기본 지도와 사진, 명소 모델, 완성 영상은 유지합니다.")},
        dismissButton={TextButton({clearing=false}) { Text("취소") }},
        confirmButton={TextButton({
            clearing=false
            operation {
                check(TravelTasks.state.value.none { it.active }) { "진행 중인 작업이 끝나면 다시 시도하세요." }
                withContext(Dispatchers.IO) {
                    ChartStore.remove(c,ChartStore.catalog(c).keys)
                    c.getSharedPreferences("offline_charts",0).edit().putBoolean("camera_wifi_v1",false).apply()
                    RoutePack.clear(c)
                    EnvironmentStore.clear(c)
                    com.traveler.core.terrain.JourneyTerrain.clearTemporary(c)
                }
                "지도 자료를 정리했습니다."
            }
        }) { Text("정리") }})
    AlertDialog(onDismissRequest={if(!busy) close()},title={Text("완성 영상과 저장 공간")},text={
        val data = usage
        if (data == null) LinearProgressIndicator()
        else LazyColumn(Modifier.heightIn(max=540.dp),verticalArrangement=Arrangement.spacedBy(10.dp)) {
            item {
                Text("남은 공간  " + Formatter.formatFileSize(c,data.free),style=MaterialTheme.typography.titleMedium)
            }
            items(data.films,key={it.absolutePath}) { file ->
                val prefs = FinishedFilms.prefs(c)
                val name = prefs.getString(file.name,null) ?: tasks.firstOrNull { file.absolutePath in it.outputs }?.label ?: "여행 영상"
                val saved = remember(revision,file) { prefs.getBoolean("saved:"+file.name,false) }
                HorizontalDivider()
                val image by produceState<android.graphics.Bitmap?>(null,file) {
                    value = withContext(Dispatchers.IO) {
                        runCatching {
                            val mmr=MediaMetadataRetriever()
                            try {
                                mmr.setDataSource(file.path)
                                if (android.os.Build.VERSION.SDK_INT >= 27)
                    mmr.getScaledFrameAtTime(2_000_000,MediaMetadataRetriever.OPTION_CLOSEST_SYNC,512,288)
                else mmr.getFrameAtTime(2_000_000,MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                            } finally { mmr.release() }
                        }.getOrNull()
                    }
                }
                image?.let { Image(it.asImageBitmap(),name,Modifier.fillMaxWidth().height(124.dp),contentScale=ContentScale.Crop) }
                Text(name,style=MaterialTheme.typography.titleMedium)
                Text(DateFormat.getDateTimeInstance().format(Date(file.lastModified()))+" · "+Formatter.formatFileSize(c,file.length()),style=MaterialTheme.typography.bodySmall)
                Text(if (saved) "사진첩 저장 이력 있음" else "앱 보관 중 · 사진첩 사본을 확인하세요",style=MaterialTheme.typography.bodySmall)
                Row {
                    TextButton({ c.startActivity(Intent(c,VideoPlayerActivity::class.java).putExtra("videoPath",file.path)) }) { Text("재생") }
                    TextButton({ operation { c.startActivity(TravelVideoExporter.createShareIntent(c,file)); "공유 메뉴를 열었습니다." } }) { Text("공유") }
                    TextButton({ deleting=file },enabled=!busy) { Text("삭제") }
                }
                if (!saved && android.os.Build.VERSION.SDK_INT >= 29) OutlinedButton({
                    operation {
                        checkNotNull(TravelVideoExporter.saveVideoToMediaStore(c,file,"Diary",file.lastModified().toString(),"film")) { "저장하지 못했습니다." }
                        "사진첩에 저장했습니다."
                    }
                },enabled=!busy){ Text("사진첩에 저장") }
            }
            item {
                Spacer(Modifier.height(12.dp))
                data.lines.forEach { (title,bytes) ->
                    Row(Modifier.fillMaxWidth().padding(vertical=3.dp)) {
                        Text(title,Modifier.weight(1f))
                        Text(Formatter.formatFileSize(c,bytes))
                    }
                }
                Text("지도 캐시는 저장 영상에도 쓰입니다. 원본과 완성 영상은 자동으로 지우지 않습니다.",style=MaterialTheme.typography.bodySmall)
                TextButton({ clearing=true },enabled=!busy && tasks.none { it.active }) { Text("다운로드한 지도 정리") }
                if (data.films.isEmpty()) Text("아직 완성 영상이 없습니다.",Modifier.padding(top=14.dp))
            }
        }
    },confirmButton={TextButton(close,enabled=!busy){ Text("닫기") }},dismissButton={
        if (busy) LinearProgressIndicator(Modifier.width(96.dp))
        else if (message.isNotEmpty()) Text(message)
    })
    deleting?.let { file ->
        AlertDialog(onDismissRequest={deleting=null},title={Text("앱에 보관한 영상을 삭제할까요?")},
            text={Text("사진첩에 따로 저장하지 않았다면 이 영상은 복구할 수 없습니다. 여행 기록과 원본 사진, 사진첩 사본은 유지됩니다.")},
            confirmButton={ TextButton({deleting=null;operation {withContext(Dispatchers.IO){FinishedFilms.remove(c,file)};"앱 보관본을 삭제했습니다."}}){Text("앱 보관본 삭제")} },
            dismissButton={TextButton({deleting=null}){Text("취소")}})
    }
}
