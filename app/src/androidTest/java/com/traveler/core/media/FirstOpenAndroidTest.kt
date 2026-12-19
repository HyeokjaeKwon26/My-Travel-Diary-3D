package com.traveler.core.media

import android.app.Application
import androidx.lifecycle.viewModelScope
import android.net.Uri
import android.os.SystemClock
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import com.traveler.MainActivity
import com.traveler.core.database.TravelerDatabase
import com.traveler.core.tasks.*
import com.traveler.data.repository.TripRepositoryImpl
import com.traveler.feature.importtrip.*
import com.traveler.feature.trip.*
import java.io.File
import java.time.LocalDate
import java.util.UUID
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.junit.Assert.*
import org.junit.Test

/** Exercises the real import, Room, foreground task, and diary state without using a user's gallery. */
class FirstOpenAndroidTest {
    @Test fun opensBeforeFinalPicks() = runBlocking {
        val app=InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as Application
        val fixture=File(app.filesDir,"qa90/index.tsv")
        org.junit.Assume.assumeTrue(fixture.exists() && InstrumentationRegistry.getArguments().getString("qaV5")=="isolated")
        val repo=TripRepositoryImpl(TravelerDatabase.getDatabase(app))
        val source=TripMediaFiles.directory(app,"test-${UUID.randomUUID()}").apply { mkdirs() }
        val photos=fixture.readLines().mapIndexed { i,row ->
            val file=File(source,"frame$i.jpg")
            File(fixture.parentFile,row.substringBefore('\t')+".jpg").copyTo(file)
            Uri.parse(TripMediaFiles.uri(app,file))
        }
        var created: String?=null
        ActivityScenario.launch(MainActivity::class.java).use {
            try {
                withTimeout(120000) {
                    val vm=ImportTripViewModel(app)
                    val clock=SystemClock.elapsedRealtime()
                    withContext(Dispatchers.Main) { vm.fromPhotos(photos,LocalDate.of(2025,4,9),"QA first open") }
                    val state=vm.uiState.first { it is ImportUiState.Success || it is ImportUiState.Error }
                    check(state is ImportUiState.Success) { state.toString() }
                    val id=state.tripId
                    created=id
                    val saved=SystemClock.elapsedRealtime()
                    val diary=TravelDiaryViewModel(app)
                    withContext(Dispatchers.Main) { diary.loadTrip(id) }
                    val quick=diary.uiState.first { it is TripDetailUiState.Success } as TripDetailUiState.Success
                    val shown=SystemClock.elapsedRealtime()
                    check(quick.trip.title=="QA first open" && quick.trip.allMedia().size==photos.size)
                    val pending=TravelTasks.state.value.first { it.kind==INITIAL_CURATE && id in it.trips }
                    check(pending.active) { "No active first pass: $pending" }
                    val tasks=TravelTasks.state.first { rows -> rows.any { r -> r.id==pending.id && !r.active } }
                    val end=tasks.first { r -> r.id==pending.id }
                    check(end.status=="DONE") { end.toString() }
                    val done=diary.uiState.first { s -> s is TripDetailUiState.Success && s.trip.memorySnapshot!=null }
                        as TripDetailUiState.Success
                    check(done.trip.memorySnapshot!!.photos.size==photos.size)
                    android.util.Log.i("Album90","saved=${saved-clock} open=${shown-clock} done=${SystemClock.elapsedRealtime()-clock} count=${photos.size}")
                    assertEquals(photos.size,end.analysis?.photos)
                    diary.viewModelScope.cancel()
                    vm.viewModelScope.cancel()
                }
            } finally {
                created?.let { id ->
                    repo.deleteTrip(id)
                    tripMemoryStore(app,id).delete(id)
                    TripMediaFiles.delete(app,id)
                }
                source.listFiles()?.forEach { file -> file.delete() }
                source.delete()
            }
        }
        Unit
    }
}
