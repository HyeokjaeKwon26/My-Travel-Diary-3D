package com.traveler.core.media
import com.traveler.core.common.geo.*
import com.traveler.core.model.*
import com.traveler.core.database.TravelerDatabase
import com.traveler.data.repository.TripRepositoryImpl
import com.traveler.feature.atlas.PublicAreas
import androidx.room.Room
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.flow.first
import org.junit.*
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import com.traveler.feature.video.*
import android.net.Uri
import java.util.zip.ZipFile
import com.traveler.feature.trip.reviewReason
import com.traveler.feature.trip.locationEvidence

private const val start=1780272000000L
private val date="2026-06-01"
private fun shot(id:String,lat:Double=0.0,lon:Double=0.5) = MediaItem(id,"content://fixture/$id","$id.jpg","image/jpeg",start+1800000,
  TimestampConfidence.EXIF_EXACT, "UTC", GeoPoint(lat,lon),LocationConfidenceLevel.GPS_EXACT,assignedDayIso=date)
private fun move(mode:TransportMode=TransportMode.CAR,override:TransportMode?=null,pts:Int=2) =
 MovementSegment("m",start,start+3600000,GeoPoint(0.0,0.0),GeoPoint(0.0,1.0),
 simplifiedPoints=List(pts){GeoPoint(0.0,it.toDouble()/(pts-1))},distanceMeters=111000.0,durationMillis=3600000L,
 transport=TransportPrediction(mode,.9f,"test"),userOverrideMode=override,isUserOverride=override!=null,startTimezoneId="UTC",endTimezoneId="UTC")
private fun trip(id:String="trip",p:MediaItem=shot("q"),leg:MovementSegment=move()) =
 Trip(id,"Fixture",date,date,111000.0,days=listOf(TripDay(1,date,"UTC",listOf(TripDayItem.MovementItem(leg,listOf(p.copy(matchedSegmentId="m")))))),totalMediaCount=1,createdAtEpochMs=123L)
private fun trace(text:String) { println("CHECK|$text") }


@RunWith(RobolectricTestRunner::class)
@Config(manifest=Config.NONE, sdk=[33])
class JourneyIntegrityTest {
 @get:Rule val temp=TemporaryFolder()
 @Test fun changingSegmentsDropsStaleAutomaticParents() {
    val old = shot("p").copy(location = null, locationConfidence = LocationConfidenceLevel.TIME_ONLY,
        matchedVisitId = "old-visit", matchedSegmentId = "old-segment")
    val resolved = PhotoLocationMatcher.matchPhotos(listOf(old), emptyList(), listOf(move())).single()
    check(resolved.matchedVisitId == null && resolved.matchedSegmentId == "m")
    val detached = PhotoLocationMatcher.matchPhotos(listOf(resolved), emptyList(), emptyList()).single()
    check(detached.matchedVisitId == null && detached.matchedSegmentId == null && detached.location == null)
    val manual = old.copy(isUserLocationOverride = true)
    check(PhotoLocationMatcher.matchPhotos(listOf(manual), emptyList(), listOf(move())).single() == manual)
 }
 @Test fun displayAndPublicSharingUseDifferentEvidence() {
    val policy = PublicAreas(trip())
    val direct = shot("photo").copy(matchedSegmentId = "m")
    Assert.assertNull(direct.reviewReason())
    Assert.assertFalse(policy.blocked(direct))
    val manual = direct.copy(isUserLocationOverride = true)
    Assert.assertNull(manual.reviewReason())
    Assert.assertTrue(manual.locationEvidence().contains("직접"))
    Assert.assertEquals(PublicAreas.Exclusion.UNCERTAIN, policy.exclusion(manual))
    for (level in LocationConfidenceLevel.entries - LocationConfidenceLevel.GPS_EXACT) {
        val p = direct.copy(locationConfidence = level)
        Assert.assertNotNull(p.reviewReason())
        Assert.assertTrue(policy.blocked(p))
    }
    Assert.assertNotNull(direct.copy(dayAssignmentConfidence = DayAssignmentConfidence.AMBIGUOUS).reviewReason())
    Assert.assertEquals(PublicAreas.Exclusion.AREA, policy.exclusion(shot("home", lon = .0001)))
    Assert.assertEquals(PublicAreas.Exclusion.UNKNOWN_STOP, policy.exclusion(direct.copy(matchedVisitId = "deleted")))
    Assert.assertTrue(policy.blocked(direct.copy(mimeType = "video/mp4")))
 }
 @Test fun laterMissingFrameCannotBeMaskedByAnEarlierSuccess() {
    val check = FilmVerification(mapOf("a" to "a.jpg", "b" to "b.jpg"))
    check.presented("a", 1f, true)
    check.presented("b", Float.NaN, true)
    Assert.assertTrue(runCatching { check.verify() }.isFailure)
    check.presented("b", .5f, true)
    check.verify()
    Assert.assertTrue(runCatching { check.presented("b", 1f, false) }.isFailure)
 }
 @Test fun realArchive() =runBlocking {
    val c=ApplicationProvider.getApplicationContext<Context>()
    val f=temp.newFile("trip.jpg")
    fun rgb(color:Int){

       val pic=android.graphics.Bitmap.createBitmap(12,12,android.graphics.Bitmap.Config.ARGB_8888)
       pic.eraseColor(0xff000000.toInt() or color)
       f.outputStream().use{check(pic.compress(android.graphics.Bitmap.CompressFormat.JPEG,92,it))}
       pic.recycle()
    }
    rgb(0x00ff00)
    val old=f.readBytes()

    val cr:org.robolectric.shadows.ShadowContentResolver=org.robolectric.shadow.api.Shadow.extract(c.contentResolver)
    fun bind(file:File):Uri {
       val uri=Uri.parse("content://test.app/"+file.name)
       cr.registerInputStreamSupplier(uri){file.inputStream()}
       cr.registerOutputStreamSupplier(uri){file.outputStream()}
       return uri
    }
    val trip=trip("realzip",p=shot("q").copy(fileName=f.name,contentUriString=bind(f).toString()))
    val one=temp.newFile("first.zip")
    val two=temp.newFile("second.zip")
    fun archived(file:File)=ZipFile(file).use{it.getInputStream(it.getEntry("media/0.bin")).readBytes()}
    PortableTripArchive.export(c,trip,bind(one))
    check(old.contentEquals(archived(one)))
    val unchanged=BackupCatalog.needsCopy(c,trip)
    rgb(0xff0000)
    check(!f.readBytes().contentEquals(old))
    val changed=BackupCatalog.needsCopy(c,trip)
    val renamed=BackupCatalog.needsCopy(c,trip.copy(title="EDIT"))
    PortableTripArchive.export(c,trip,bind(two))
    check(f.readBytes().contentEquals(archived(two)))
    check(!unchanged && changed && renamed)
    check(!BackupCatalog.needsCopy(c, trip))
    check(f.delete())
    check(BackupCatalog.needsCopy(c, trip))
    trace("twoRealZips oldBytes=${old.size} newBytes=${f.length()} sameInput=$unchanged replacedPhoto=$changed renamedTrip=$renamed differs=${!archived(one).contentEquals(archived(two))}")
 }
 @Test fun explicitCutMediaLost() {
    val c=ApplicationProvider.getApplicationContext<Context>()
    val cr:org.robolectric.shadows.ShadowContentResolver=org.robolectric.shadow.api.Shadow.extract(c.contentResolver)
    cr.registerInputStreamSupplier(Uri.parse("content://test.app/missing")) { throw java.io.FileNotFoundException("fixture missing") }
    val t=trip("nophoto",p=shot("q").copy(contentUriString="content://test.app/missing",isRepresentative=true))
    val source=movieModel(t)
    val profile=StoryDurationProfile.entries.first()
    val planned=planFilm(t,source,profile,true,FilmEdit(listOf("q"),emptyMap()))
    val decoded=MediaBitmapDecoder.decode(c,planned.photos.single().photo,320,240)
    val changed=t.copy(title="Changed after queuing")
    val later=planFilm(changed,movieModel(changed),profile,true,planned.selection)
    check(decoded == null)
    check(planned.signature() != later.signature())
    val checkFrames = FilmVerification.from(planned.timeline)
    check(runCatching { checkFrames.presented("q",1f,false) }.isFailure)
    checkFrames.presented("q",0f,true)
    check(runCatching { checkFrames.verify() }.isFailure)
    checkFrames.presented("q",1f,true)
    checkFrames.verify()
    trace("explicitCut=${planned.photos.size} missingSourceRejected=true firstTitle=${planned.timeline.titleCard?.title} laterTitle=${later.timeline.titleCard?.title}")
 }

 @Test fun gpsSpike() {
    val origin=GeoPoint(0.0,0.0)
    val spike=GeoPoint(0.09,0.001)
    val dest=GeoPoint(0.0,0.002)
    val points=listOf(origin,spike,dest)
    val leg=move().copy(endTimestampEpochMs=start+60000L,durationMillis=60000L,
        endPoint=dest,distanceMeters=222.0,simplifiedPoints=points,
        rawPoints=points.mapIndexed{i,p->LocationPoint("r$i",start+30000L*i,p)})
    val photo=shot("p",spike.latitude,spike.longitude).copy(timestampEpochMs=start+30000L)
    val actual=TripRebuild.place(trip(p=photo,leg=leg),listOf(photo)).allMedia().single()
    val path=com.traveler.core.terrain.SharedRouteGeometry.path(leg)
    val error=path.zipWithNext().minOf{(a,b)->GeodesicUtils.distancePointToSegmentMeters(spike,a,b)}
    check(path.size == 2 && actual.matchedSegmentId == null)
    check(actual.location == spike && error > 10_000.0)
    val withoutGps = photo.copy(location=null,locationConfidence=LocationConfidenceLevel.UNKNOWN)
    val inferred = PhotoLocationMatcher.matchPhotos(listOf(withoutGps),emptyList(),listOf(leg)).single()
    check(kotlin.math.abs(inferred.location!!.latitude)<1e-6)
    trace("spikePoints=${path.size} assigned=${actual.matchedSegmentId} offsetMeters=$error confidence=${actual.confidenceScore}")
 }
 @Test fun mapFootprint()=runBlocking {
    val c=ApplicationProvider.getApplicationContext<Context>()
    val dir=File(c.cacheDir,"street_maps_v1").also{it.mkdirs()}
    repeat(5){File(dir,"sample$it.png").writeBytes(ByteArray(512*1024))}
    File(dir,"10-512-512.png").writeBytes(ByteArray(32))
    File(dir,"10-4-4.png").writeBytes(ByteArray(32))
    val snap=ExportMapSnapshot.create(c, movieModel(trip())){}
    try {
       val files=snap.listFiles().orEmpty().filter{it.name.startsWith("sample")}
       check(files.isEmpty() && File(snap,"10-512-512.png").exists() && !File(snap,"10-4-4.png").exists())
       trace("snapshotSampleFiles=${files.size} bytes=${files.sumOf{it.length()}}")
    } finally {ExportMapSnapshot.clear(snap)}
 }

 @Test fun correctionsAndLocks() {
    val p=shot("p",0.09)
    val car=move(TransportMode.AIRPLANE,TransportMode.CAR)
    val air=move(TransportMode.CAR,TransportMode.AIRPLANE)
    fun place(leg:MovementSegment)=TripRebuild.place(trip(leg=leg,p=p),listOf(p)).allMedia().single()
    check(place(car).matchedSegmentId == null)
    check(place(air).matchedSegmentId == "m")
    val locked=p.copy(isUserLocationOverride=true)
    check(PhotoLocationMatcher.matchPhotos(listOf(locked),emptyList(),listOf(air)).single()==locked)
    val gap=air.copy(id="bridge_1",geometryProvenance=GeometryProvenance.CONTINUITY_ESTIMATE)
    check(PhotoLocationMatcher.matchPhotos(listOf(p),emptyList(),listOf(gap)).single().matchedSegmentId==null)
 }
 @Test fun crashRecoveryAcrossBothCommitDecisions() {
    val id=TripMediaFiles.hash("test-trip")
    val file=File(temp.root,"$id.json")
    val history=File(temp.root,"$id.undo")
    repeat(20){
        file.writeText("before")
        history.writeText("previous")
        val first=MemoryRecovery(temp.root,id)
        first.stage()
        file.writeText("new")
        history.writeText("pending")
        MemoryRecovery.recover(temp.root) { null }
        check(file.readText()=="before" && history.readText()=="previous")
        val second=MemoryRecovery(temp.root,id)
        second.stage()
        file.writeText("committed")
        history.writeText("undo")
        MemoryRecovery.recover(temp.root) { second.token }
        MemoryRecovery.recover(temp.root) { null }
        check(file.readText()=="committed" && history.readText()=="undo")
    }
 }
 @Test fun locationInvalidatesCacheButTasteDoesNot()=runBlocking {
    var reads=0
    var taste=emptyMap<String,Int>()
    val store=TripMemoryStore(temp.root,{taste}) { input,_,_ ->
        reads+=input.size
        input.map{ it.copy(visualFeatures=PhotoVisualFeatures(5,1f,.8f,emptyList(),subjectCandidate=it.location?.latitude.toString())) }
    }
    val first=trip()
    val saved=store.prepare(first,true).memorySnapshot!!.photos.getValue("q")
    taste=mapOf("people" to 1)
    store.prepare(first)
    check(reads==1)
    val next=trip(p=shot("q",37.5,127.0))
    check(!TripMemoryStore.canRank(saved,next.allMedia().single()))
    check(runCatching { store.preparePass(next,true,null,true) }.isFailure)
    check(store.prepare(next).allMedia().single().visualFeatures?.subjectCandidate=="37.5")
    check(reads==2)
 }

 @Test fun localEditsStayLocalAndHistoryIsBounded()=runBlocking {
    val c=ApplicationProvider.getApplicationContext<Context>()
    val db=Room.inMemoryDatabaseBuilder(c, TravelerDatabase::class.java).allowMainThreadQueries().build()
    try {
        val repo=TripRepositoryImpl(db)
        repo.saveTrip(trip("A"))
        repo.saveTrip(trip("B"))
        repo.editTransport("A","m",TransportMode.TRAIN,false)
        fun mode(trip:Trip)=trip.memoryRenderModel().segments.single().effectiveMode
        check(mode(repo.getTripById("A")!!)==TransportMode.TRAIN)
        check(mode(repo.getTripById("B")!!)==TransportMode.CAR)
        repo.editTransport("B","m",TransportMode.BUS,true)
        check(mode(repo.getTripById("A")!!)==TransportMode.TRAIN)
        repeat(85) { db.tripDao().recordChange("A","event-$it") }
        val rows=db.tripDao().changes("A").first()
        check(rows.size==80 && rows.first().event=="event-84")
        repo.deleteTrip("A")
        check(db.tripDao().changes("A").first().isEmpty())
    } finally { db.close() }
 }

 @Test fun tilePlanWrapsAndIncludesParentLevels() {
    val leg=move().copy(startPoint=GeoPoint(0.0,179.95),endPoint=GeoPoint(0.0,-179.95),
        simplifiedPoints=listOf(GeoPoint(0.0,179.95), GeoPoint(0.0,-179.95)))
    val mask=FilmTileArea(movieModel(trip(leg=leg)))
    check(mask.contains("10-0-512.png") && mask.contains("10-1023-512.mvt"))
    check(mask.contains("6-0-32.mvt"))
    check(!mask.contains("10-512-512.png"))
 }
}
