package com.traveler.feature.home

import com.traveler.feature.trip.BookChapter
import java.time.LocalDate
import org.junit.Test

class MemoryQueryTest {
    private val now=LocalDate.of(2026,1,4)
    private fun day(id:String,date:String,south:Boolean=false, text:String="제주 sunset beach") =
        ShelfDay(id,"vacation",BookChapter(date,1,0,emptyList(),1,null, emptyList(),emptyList()),
            "",3,true,true,text,south)
    private val a=day("old","2025-07-02")
    private val b=day("trip","2025-01-03",true)
    private val c=day("trip","2025-01-06",true)
    private val index=ShelfIndex(listOf(a,b,c),0)
    @Test fun seasonAndTimeFilterTheSameDay() {
        fun find(q:String)=index.search(q,null,ShelfFilter.ALL,now)
        check(find("작년 여름에 제주에서 찍은 노을 사진")==listOf(a,b,c))
        check(find("작년 7월 바다에서 찍은 사진")==listOf(a))
        check(find("last year summer beach video")==listOf(a,b,c))
        check(find("작년 겨울 바다").isEmpty())
        check(find("가을").isEmpty())
        check(find("노을을").size == 3)
        val local = index.copy(days = listOf(day("fall", "2025-10-11", text="제주 노형 대구")))
        check(local.search("가을", null, ShelfFilter.ALL, now).size == 1)
        check(local.search("노을", null, ShelfFilter.ALL, now).isEmpty())
        check(local.search("대만", null, ShelfFilter.ALL, now).isEmpty())
        check(find("작년 1월에 대표 사진")==listOf(b,c))
        check(find("다른곳 7월").isEmpty())
        check(index.search("작년","2024",ShelfFilter.ALL,now).isEmpty())
    }
    @Test fun calendarWrapsAndLeapDaysAreSafe() {
        val winter=day("winter","2024-12-31")
        val leap=day("leap","2024-02-29")
        val previous=day("recent","2025-12-31")
        check(leap.anniversaryDistance(LocalDate.of(2025,2,28))==0)
        check(previous.anniversaryDistance(now)==Int.MAX_VALUE)
        check(index.copy(days=index.days+listOf(leap,winter,previous)).rediscover(now)==listOf(b,winter))
    }
}
