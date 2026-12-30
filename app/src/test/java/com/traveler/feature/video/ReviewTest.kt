package com.traveler.feature.video

import com.traveler.core.common.geo.GeoPoint
import com.traveler.core.media.*
import com.traveler.core.model.*
import com.traveler.feature.map.renderer.TravelMapRenderModel
import org.junit.Test

class ReviewTest {
    private val a=GeoPoint(42.35,-71.08)
    private val b=GeoPoint(42.4,-70.61)
    private val visit=Visit("home","집",location=a,startTimestampEpochMs=0,endTimestampEpochMs=100000)
    private val leg=MovementSegment("car",100000,3700000,a,b,distanceMeters=40000.0,durationMillis=3600000,
        transport=TransportPrediction(TransportMode.CAR,1f,"test"))
    private val trip=Trip("test","여행","2026-01-01","2026-01-01",40000.0)
    private val features=PhotoVisualFeatures(3,4f,.6f,listOf(.8f))
    private val p=MediaItem("photo","content://t/1","test.jpg","image/jpeg",1800000,TimestampConfidence.EXIF_EXACT,
        matchedSegmentId="car",visualFeatures=features)
    private val q=p.copy(id="stop",matchedSegmentId=null,matchedVisitId="home",timestampEpochMs=50000,location=b)
    private val model=TravelMapRenderModel(listOf(visit),listOf(leg),listOf(p,q))
    // Review must warn about private material while the original cut is still visible.
    private fun plan(vararg ids:String)=planFilm(trip,model,StoryDurationProfile.STANDARD,false,FilmEdit(ids.toList()))
    @Test fun detectsOnlyEligibleCandidates() {
        val result=plan("stop").review(movieCandidates(model))
        check(result.single { it.kind==ReviewKind.GAP }.suggestion?.mediaId=="photo")
        check(result.any { it.kind==ReviewKind.PRIVATE })
        check(result.any { it.kind==ReviewKind.POSITION })
        check(result.any { it.kind==ReviewKind.ROUTE })
        check(result.none { it.kind==ReviewKind.REPEAT })
        check(plan("stop","photo").review(movieCandidates(model)).any { it.kind==ReviewKind.REPEAT })
    }
    @Test fun acceptOnceAndProtectPinnedPhoto() {
        val previous = plan("stop")
        val issue = previous.review(movieCandidates(model)).single { it.kind==ReviewKind.GAP }
        val changed = checkNotNull(issue.change(previous.selection))
        check(changed.ids.toSet()==setOf("photo","stop"))
        check(issue.change(changed)==null)
        check(previous.selection.ids==listOf("stop"))
        val pinned = previous.photos.single().copy(photo=q.copy(isRepresentative=true))
        check(issue.copy(kind=ReviewKind.REPEAT,photo=pinned).change(previous.selection)==null)
        val cut = planFilm(trip,model,StoryDurationProfile.STANDARD,false,changed)
        check(cut.photos.size==2)
    }
    @Test fun pacingIsAnExplicitReversibleEdit() {
        val edit = FilmEdit(listOf("stop","photo"), mapOf("stop" to 5))
        val start = planFilm(trip,model,StoryDurationProfile.STANDARD,false,edit)
        val suggested = checkNotNull(start.pacing())
        check(suggested.edit.holds["stop"]==5 && suggested.edit.holds["photo"]==4)
        check(start.selection.holds==edit.holds && suggested.changed==1)
        val next = planFilm(trip,model,StoryDurationProfile.STANDARD,false,suggested.edit)
        check(next.pacing()==null)
        check(next.photos.last().durationStorySeconds==4f)
        check(next.photos.map { it.mediaId }==start.photos.map { it.mediaId })
    }
    @Test fun onlyAutomaticBookPagesCanChange() {
        val day=TripDay(1,"2026-01-01",items=listOf(TripDayItem.VisitItem(visit,listOf(q.copy(isRepresentative=true),p))))
        val source = trip.copy(days=listOf(day))
        val old = BookEdits(title="고정",coverId="stop",chapters=mapOf(day.dateIso to ChapterEdit(note="일기")))
        val changed = old.withFilmPages(source,listOf("photo"))
        check(changed.chapters.getValue(day.dateIso).photoIds==listOf("stop","photo"))
        check(changed.chapters.getValue(day.dateIso).note=="일기" && changed.coverId==old.coverId)
        val manual=old.withChapter(day.dateIso,ChapterEdit(photoIds=emptyList()))
        check(manual==manual.withFilmPages(source,listOf("photo")))
        check(old.chapters.getValue(day.dateIso).photoIds==null)
    }
}
