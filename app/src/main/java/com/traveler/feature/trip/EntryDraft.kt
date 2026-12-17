package com.traveler.feature.trip

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.traveler.feature.map.Atlas
import kotlinx.coroutines.*

@Composable internal fun WriterLanguages(language:Writing, pick:(Writing)->Unit) {
    Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(6.dp)) {
        Writing.entries.forEach { lang -> FilterChip(lang==language,{pick(lang)},{Text(lang.title)}) }
    }
}

@Composable internal fun EntryDraft(book:PhotoBook,chapter:BookChapter,note:String, languageHint:Writing?, set:(String)->Unit) {
    var show by rememberSaveable(chapter.key) { mutableStateOf(languageHint!=null) }
    var language by rememberSaveable { mutableStateOf(languageHint ?: if(book.trip.bookEdits.subtitleEnglish) Writing.EN else Writing.KO) }
    var short by rememberSaveable { mutableStateOf(false) }
    var previous by rememberSaveable { mutableStateOf<String?>(null) }
    var replace by remember { mutableStateOf<String?>(null) }
    Row(Modifier.horizontalScroll(rememberScrollState())) {
        TextButton({show=!show}) { Text(if(show) "초안 접기" else "기록으로 일기 초안 쓰기") }
        previous?.let { text ->
            TextButton({set(text);previous=null}) { Text("이전 글 복원") }
        }
    }
    if(!show) return
    val draft by key(book,chapter.key,language,short) {
        produceState<String?>(null) {
            value=withContext(Dispatchers.Default) { DayWriter.draft(book.trip,chapter.key,language,short) }
        }
    }
    Surface(color=Atlas.tint,shape=MaterialTheme.shapes.large) {
        Column(Modifier.fillMaxWidth().padding(14.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
            WriterLanguages(language) {language=it}
            val text=draft
            if(text==null) LinearProgressIndicator(Modifier.fillMaxWidth())
            else if(text.isBlank()) Text("공개할 수 있는 기록이 부족합니다.",color=Atlas.deep)
            else {
                Text(text,color=Atlas.deep,fontSize=16.sp,lineHeight=24.sp)
                Text("방문 기록과 사진을 바탕으로 썼습니다. 저장하기 전에 지명과 내용을 확인하세요.",color=Atlas.secondary,fontSize=12.sp)
                Row(Modifier.horizontalScroll(rememberScrollState())) {
                    TextButton({short=!short}) {Text(if(short) "자세히" else "짧게")}
                    Button({ if(note.isBlank()) {previous=note; set(text); show=false} else replace=text },enabled=note!=text) {
                        Text("초안 넣기")
                    }
                }
            }
        }
    }
    replace?.let { newText ->
        AlertDialog(onDismissRequest={replace=null},title={Text("작성 중인 글을 바꿀까요?")},
            text={Text("저장하기 전까지 이전 글을 복원할 수 있습니다.")},
            confirmButton={Button({ previous=note;set(newText);replace=null;show=false }) { Text("초안으로 바꾸기") }},
            dismissButton={TextButton({replace=null}) { Text("기존 글 유지") }})
    }
}
