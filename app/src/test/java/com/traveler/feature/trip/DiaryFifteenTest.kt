package com.traveler.feature.trip

import com.traveler.core.media.PhotoTaste
import com.traveler.core.model.*
import com.traveler.feature.video.*
import com.traveler.feature.home.*
import java.io.StringWriter
import java.time.LocalDate
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class DiaryFifteenTest {
    @Test fun preferencesRemainBoundedAndReversible() {
        val signals=mapOf("people" to -135,"food" to 200,"topic/lake" to 44)
        val picks=setOf("people")
        val avoid=setOf("food")
        assertEquals(mapOf("people" to 135,"food" to -110),PhotoTaste.personalize(picks,avoid,signals,0))
        val profile=PhotoTaste.personalize(picks,avoid,signals,50)
        assertTrue(profile.getValue("people")>0 && profile.getValue("food")<0)
        assertEquals(22,profile["topic/lake"])
    }
    @Test fun durationsSurviveUndoAndSerialization() {
        val ids=listOf("manual","clip","star","moving","portrait","last")
        val base=FilmEdit(ids,mapOf("manual" to 6))
        val beats=ids.map { StoryBeat(it,if(it=="moving") "road" else "visit",
            it=="moving",it=="star",it=="portrait",it=="clip") }
        val result=arrangeStory(base,beats)
        assertEquals(3,result.chapters)
        assertEquals(4,result.timed)
        assertEquals(mapOf("manual" to 6,"star" to 4,"moving" to 2,"portrait" to 3,"last" to 4),result.edit.holds)
        assertEquals(base.ids,result.edit.ids)
        assertEquals(result.edit,FilmEdit.decode(result.edit.encode()))
        assertEquals(0,arrangeStory(result.edit,beats).timed)
        assertEquals(1,base.holds.size)
    }
    private val date="2025-03-08"
    private val trip=Trip("trip","제주 산책",date,date,0.0)
    private val chapter=BookChapter(date,1,0,listOf("한라산"),1,null,emptyList(),emptyList(),
        ChapterEdit(note="봄 바다 <script> &",photoIds=emptyList()))
    @Test fun exclusionsAreIndependentOfSearchAndDatesAreInclusive() {
        val day=ShelfDay(trip.id,trip.title,chapter,"",2,true,false,"제주 산책 봄 바다")
        val index=ShelfIndex(listOf(day),0)
        val today=LocalDate.parse("2026-03-08")
        assertTrue(index.rediscover(today,setOf(trip.id)).isEmpty())
        assertEquals(listOf(day),index.rediscover(today))
        fun find(q:String)=index.search(q,null,ShelfFilter.ALL,today)
        assertEquals(listOf(day),find("제목:제주 장소:한라산 일기:바다 $date..$date -카페"))
        assertTrue(find("제목:한라산").isEmpty())
        val authored=day.copy(chapter=chapter.copy(edit=chapter.edit.copy(title="첫 산책")))
        assertEquals(listOf(authored),index.copy(days=listOf(authored)).search("제목:첫",null,ShelfFilter.ALL,today))
        assertTrue(find("제주 -산책").isEmpty())
        assertTrue(find("2025-04-01..2025-05-01").isEmpty())
    }
    @Test fun manualChaptersAndOriginalsAreUntouched() = runBlocking {
        val photos=(0..5).map { MediaItem("p$it","content://local/$it","name$it.jpg","image/jpeg",1000L+it*100000,
            isRepresentative=it==5) }
        val existing=BookEdits(coverId="p3",chapters=mapOf(date to chapter.edit))
        val page=chapter.copy(media=photos)
        val custom=PhotoBook(trip.copy(bookEdits=existing),listOf(page))
        assertEquals(existing,custom.arrangeChapters())
        val auto=PhotoBook(trip,listOf(page.copy(edit=ChapterEdit(),spread=photos.reversed().take(3))))
        val selection=auto.arrangeChapters().chapters.getValue(date).photoIds!!
        assertEquals(selection.sorted(),selection)
        assertTrue("p5" in selection && selection.size<=3)
        val out=StringWriter()
        BookArchive.render(custom,out,{"ZmFrZQ=="},{_,_->})
        val html=out.toString()
        assertTrue("&lt;script&gt; &amp;" in html && "<script>" !in html)
        assertTrue("content://" !in html && "name3.jpg" !in html && html.endsWith("</html>"))
    }
}
