package com.traveler.feature.importtrip

import android.app.Application
import com.traveler.core.tasks.*
import com.traveler.core.media.allMedia
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.traveler.core.classifier.RuleBasedTransportClassifier
import com.traveler.core.database.TravelerDatabase
import com.traveler.core.media.AndroidMediaStoreScanner
import com.traveler.core.timeline.GoogleTimelineJsonParser
import com.traveler.data.repository.TripRepositoryImpl
import com.traveler.domain.usecase.CreateTripUseCase
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.time.LocalDate

sealed interface ImportUiState {
    object Idle : ImportUiState
    data class Loading(val status: String, val progress: com.traveler.domain.usecase.ImportProgress? = null, val startedMs: Long = android.os.SystemClock.elapsedRealtime()) : ImportUiState
    data class Success(val tripId: String, val naming: com.traveler.core.model.Trip? = null) : ImportUiState
    data class Error(val message: String) : ImportUiState
}

class ImportTripViewModel(application: Application) : AndroidViewModel(application) {

    private val tripRepository = TripRepositoryImpl(TravelerDatabase.getDatabase(application))

    private val createTripUseCase = CreateTripUseCase(
        locationHistorySource = GoogleTimelineJsonParser(
            com.traveler.feature.map.environment.ChartStore.coastLookup(application)
        ),
        mediaRepository = AndroidMediaStoreScanner(application),
        transportClassifier = RuleBasedTransportClassifier(),
        tripRepository = tripRepository
    )

    // Room has already committed the diary. Never turn a rejected service start into a failed import.
    private fun refine(trip: com.traveler.core.model.Trip) {
        if (trip.allMedia().none { !it.isVideo }) return
        try {
            TravelTasks.enqueue(getApplication(), TravelTask(kind=INITIAL_CURATE,
                label="사진 분석",trips=listOf(trip.id)))
        } catch (_: Exception) {
            // A full queue or background restriction falls back to preparation on first open.
        }
    }

    private val _uiState = MutableStateFlow<ImportUiState>(ImportUiState.Idle)
    val uiState: StateFlow<ImportUiState> = _uiState.asStateFlow()

    private var importJob: kotlinx.coroutines.Job? = null
    private var startedMs = 0L
    private fun updateProgress(progress: com.traveler.domain.usecase.ImportProgress) {
        if (importJob?.isActive == true) _uiState.value = ImportUiState.Loading(progress.stage, progress, startedMs)
    }
    fun cancelImport() {
        val job = importJob?.takeIf { it.isActive } ?: return
        job.cancel()
        _uiState.value = ImportUiState.Loading("가져오기 취소 중…", startedMs = startedMs)
        viewModelScope.launch {
            job.join()
            if (importJob === job) _uiState.value = ImportUiState.Idle
        }
    }

    suspend fun renameTrip(id: String, title: String, subtitle: String?, english: Boolean) {
        tripRepository.renameTrip(id, title, subtitle, english)
    }

    fun fromPhotos(uris: List<Uri>, fallback: LocalDate?, title: String, localTime:Boolean=true) {
        if (uris.isEmpty() || importJob?.isCompleted == false) return
        startedMs = android.os.SystemClock.elapsedRealtime()
        importJob = viewModelScope.launch {
            try {
                _uiState.value = ImportUiState.Loading("사진 읽는 중")
                val trip = PhotoJourney.save(getApplication(), tripRepository, uris, fallback, title, localTime) {
                    if (importJob?.isActive == true) _uiState.value = ImportUiState.Loading(it, startedMs = startedMs)
                }
                refine(trip)
                _uiState.value = ImportUiState.Success(trip.id, trip)
            } catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (e: Exception) { _uiState.value = ImportUiState.Error(e.message ?: "선택한 사진을 읽지 못했습니다.") }
        }
    }

    fun createTripFromUri(
        uri: Uri,
        startDate: LocalDate,
        endDate: LocalDate,
        customTitle: String?,
        suggestTitle: Boolean = false
    ) {
        if (importJob?.isCompleted == false) return
        startedMs = android.os.SystemClock.elapsedRealtime()
        importJob = viewModelScope.launch {
            _uiState.value = ImportUiState.Loading("Reading and parsing Timeline JSON...")
            try {
                val context = getApplication<Application>()
                val trip = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    val stream = context.contentResolver.openInputStream(uri)
                        ?: throw IllegalArgumentException("파일을 열 수 없습니다. 다시 선택해 주세요.")
                    stream.use { s ->
                        createTripUseCase.execute(
                            timelineStream = s,
                            startDate = startDate,
                            endDate = endDate,
                            customTitle = customTitle,
                            onWorkProgress = ::updateProgress
                        )
                    }
                }

                refine(trip)
                val draft = when {
                    !suggestTitle -> null
                    !customTitle.isNullOrBlank() -> trip
                    else -> kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                        val first = com.traveler.core.model.TripNaming.from(trip).suggestions(false, 0).first()
                        trip.copy(title = first.title)
                    }
                }
                _uiState.value = ImportUiState.Success(trip.id, draft)
            } catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (e: Exception) {
                _uiState.value = ImportUiState.Error("Google 지도에서 내보낸 타임라인 JSON과 여행 기간을 확인한 뒤 다시 선택해 주세요.")
            }
        }
    }

    fun resetState() {
        _uiState.value = ImportUiState.Idle
    }
}
