package com.traveler.feature.trip

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.traveler.core.model.BookEdits
import kotlinx.coroutines.*

@Composable internal fun BookTools(book:PhotoBook,pdf:()->Unit,onSave:suspend ((BookEdits)->BookEdits)->Unit) {
    val context=LocalContext.current
    val scope=rememberCoroutineScope()
    var menu by remember { mutableStateOf(false) }
    var arrange by rememberSaveable { mutableStateOf(false) }
    var archive by rememberSaveable { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("") }
    val create=rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/html")) { uri ->
        if (uri==null) status="저장 위치 선택을 취소했습니다." else scope.launch {
            busy=true
            status=try {
                BookArchive.save(context,book,uri) { done,total -> status="보관본 만드는 중 · $done / $total" }
                "저장 후 파일을 다시 읽어 내용이 일치하는지 확인했습니다."
            } catch(e:CancellationException) { throw e }
            catch(_:Exception) { "저장 또는 확인에 실패했습니다. 사진 연결과 여유 공간을 확인하고 다시 시도하세요." }
            finally { busy=false }
        }
    }
    Box {
        TextButton({ menu=true },enabled=!busy) { Text("더보기",color=fern) }
        DropdownMenu(expanded=menu,onDismissRequest={menu=false}) {
            DropdownMenuItem({Text("사진책 전체 자동 편집")},{ menu=false; status=""; arrange=true })
            DropdownMenuItem({Text("PDF 저장")},{menu=false;pdf()})
            DropdownMenuItem({Text("HTML 보관본 저장")},{ menu=false; status=""; archive=true })
        }
    }
    if (archive) AlertDialog(onDismissRequest={ if(!busy) archive=false },title={ Text("오프라인 사진책") },
        text={Column(verticalArrangement=Arrangement.spacedBy(12.dp)) {
            Text("표지와 각 장의 사진, 날짜, 제목, 일기를 웹 브라우저로 열 수 있는 파일 하나에 담습니다. 동영상은 한 장면으로 저장합니다.")
            Text("암호화되지 않습니다. 글과 사진에 개인정보가 있는지 확인하세요. 앱을 복원하려면 원본 포함 백업이 필요합니다.")
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (status.isNotEmpty()) Text(status)
        }},
        confirmButton={Button({status="";create.launch("Travel-Diary.html")},enabled=!busy){Text("저장 위치 선택")}},
        dismissButton={TextButton({archive=false},enabled=!busy){ Text("닫기") }})
    if (arrange) {
        val draft by key(book) { produceState<BookEdits?>(null) {
            value=withContext(Dispatchers.Default) { book.arrangeChapters() }
        } }
        val pages=remember(draft,book) { book.chapters.filter { draft?.chapters?.get(it.key)?.photoIds!=null && it.edit.photoIds==null } }
        AlertDialog(onDismissRequest={ if(!busy) arrange=false },title={ Text("하루를 세 장면으로") },
            text={LazyColumn(Modifier.heightIn(max=460.dp),verticalArrangement=Arrangement.spacedBy(12.dp)) {
                item {
                    Text("하루의 초반·중반·후반에서 대표 사진을 우선해 시간순으로 엮습니다. 직접 고른 사진과 글만 있는 장은 그대로 둡니다.")
                    if (draft==null) LinearProgressIndicator(Modifier.fillMaxWidth())
                    else Text(if (pages.isEmpty()) "바뀔 장이 없습니다." else "사진 구성이 달라질 장 · ${pages.size}개")
                    if (status.isNotBlank()) Text(status)
                }
                items(pages,key={it.key}) { day ->
                    Text(day.dateLabel+" · "+day.heading,style=MaterialTheme.typography.titleSmall)
                    val picks=draft?.chapters?.get(day.key)?.photoIds.orEmpty()
                    Row(horizontalArrangement=Arrangement.spacedBy(5.dp)) {
                        for (id in picks) day.media.firstOrNull { it.id==id }?.let {
                            BookImage(it,Modifier.weight(1f).aspectRatio(1f))
                        }
                    }
                }
            }},
            confirmButton={Button(enabled=!busy && pages.isNotEmpty(),onClick={
                val base=book.trip.bookEdits
                val changed=checkNotNull(draft)
                scope.launch {
                    busy=true
                    try {
                        onSave { existing -> check(existing==base); changed }
                        arrange=false
                    } catch(e:CancellationException) { throw e }
                    catch(_:Exception) { status="저장할 수 없습니다. 최신 사진책을 열어 확인하세요." }
                    finally { busy=false }
                }
            }){Text("변경 적용")}},dismissButton={TextButton({arrange=false},enabled=!busy){Text("취소")}})
    }
}
