package com.traveler.feature.importtrip

import android.app.Application
import com.traveler.core.tasks.*
import com.traveler.core.media.allMedia
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.traveler.core.classifier.RuleBasedTransportClassifier
import com.traveler.core.common.geo.GeoPoint
import com.traveler.core.common.time.GeoTimezoneEngine
import com.traveler.core.database.TravelerDatabase
import com.traveler.core.media.AndroidMediaStoreScanner
import com.traveler.core.media.MediaRepository
import com.traveler.core.media.RawMediaCandidate
import com.traveler.core.timeline.GoogleTimelineJsonParser
import com.traveler.data.repository.TripRepositoryImpl
import com.traveler.domain.usecase.CreateTripUseCase
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.ByteArrayInputStream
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

    fun createSampleDemoTrip() {
        if (importJob?.isCompleted == false) return
        startedMs = android.os.SystemClock.elapsedRealtime()
        importJob = viewModelScope.launch {
            _uiState.value = ImportUiState.Loading("Generating Sample Boston & Niagara Trip...")
            try {
                val demoJson = getSampleTimelineJson()
                val stream = ByteArrayInputStream(demoJson.toByteArray())

                // Synthetic Media Repository with local fixture candidates
                val sampleMediaRepo = object : MediaRepository {
                    override suspend fun queryMediaCandidatesForDateRange(startTimestampEpochMs: Long, endTimestampEpochMs: Long): List<RawMediaCandidate> {
                        return getSampleMediaCandidates()
                    }
                }

                val demoUseCase = CreateTripUseCase(
                    locationHistorySource = GoogleTimelineJsonParser(),
                    mediaRepository = sampleMediaRepo,
                    transportClassifier = RuleBasedTransportClassifier(),
                    tripRepository = tripRepository
                )

                val trip = demoUseCase.execute(
                    timelineStream = stream,
                    startDate = LocalDate.of(2026, 7, 1),
                    endDate = LocalDate.of(2026, 7, 2),
                    customTitle = "🇨🇦 Boston to Niagara Road & Flight",
                    onWorkProgress = ::updateProgress
                )
                _uiState.value = ImportUiState.Success(trip.id)
            } catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (e: Exception) {
                _uiState.value = ImportUiState.Error(e.message ?: "Failed to generate demo trip")
            }
        }
    }

    fun createCanyonDemoTrip() {
        if (importJob?.isCompleted == false) return
        startedMs = android.os.SystemClock.elapsedRealtime()
        importJob = viewModelScope.launch {
            _uiState.value = ImportUiState.Loading("Preparing offline Grand Canyon demo…")
            try {
                val trip = com.traveler.feature.map.threed.CanyonDemo.trip()
                tripRepository.saveTrip(trip)
                _uiState.value = ImportUiState.Success(trip.id)
            } catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (e: Exception) { _uiState.value = ImportUiState.Error(e.message ?: "Could not create demo") }
        }
    }

    fun resetState() {
        _uiState.value = ImportUiState.Idle
    }

    private fun computeEpochMs(isoLocal: String, offset: String): Long {
        val ldt = java.time.LocalDateTime.parse(isoLocal)
        val zoneOffset = java.time.ZoneOffset.of(offset)
        return ldt.atOffset(zoneOffset).toInstant().toEpochMilli()
    }

    private fun getSampleMediaCandidates(): List<RawMediaCandidate> {
        val ts1 = computeEpochMs("2026-07-01T08:20:15", "-04:00")
        val ts2 = computeEpochMs("2026-07-01T11:45:00", "-04:00")
        val ts3 = computeEpochMs("2026-07-02T11:30:00", "-04:00")
        val ts4 = computeEpochMs("2026-07-02T07:30:00", "-04:00")

        return listOf(
            RawMediaCandidate(
                id = "DEMO_IMG_01",
                contentUriString = "android.resource://${com.traveler.BuildConfig.APPLICATION_ID}/drawable/demo_boston",
                fileName = "IMG_20260701_082015_BostonBackBay.jpg",
                mimeType = "image/jpeg",
                exifDateTimeOriginal = "2026:07:01 08:20:15",
                exifOffset = "-04:00",
                mediaStoreDateTaken = ts1,
                fileDateModifiedMs = ts1,
                directGps = GeoPoint(42.3503, -71.0810)
            ),
            RawMediaCandidate(
                id = "DEMO_IMG_02",
                contentUriString = "android.resource://${com.traveler.BuildConfig.APPLICATION_ID}/drawable/demo_flight",
                fileName = "IMG_20260701_114500_FlightWing.jpg",
                mimeType = "image/jpeg",
                exifDateTimeOriginal = "2026:07:01 11:45:00",
                exifOffset = "-04:00",
                mediaStoreDateTaken = ts2,
                fileDateModifiedMs = ts2,
                directGps = null
            ),
            RawMediaCandidate(
                id = "DEMO_IMG_03",
                contentUriString = "android.resource://${com.traveler.BuildConfig.APPLICATION_ID}/drawable/demo_niagara",
                fileName = "IMG_20260702_113000_NiagaraHorseshoe.jpg",
                mimeType = "image/jpeg",
                exifDateTimeOriginal = "2026:07:02 11:30:00",
                exifOffset = "-04:00",
                mediaStoreDateTaken = ts3,
                fileDateModifiedMs = ts3,
                directGps = GeoPoint(43.0896, -79.0849)
            ),
            RawMediaCandidate(
                id = "DEMO_IMG_04",
                contentUriString = "android.resource://${com.traveler.BuildConfig.APPLICATION_ID}/drawable/demo_unassigned",
                fileName = "IMG_20260702_073000_MorningCoffee.jpg",
                mimeType = "image/jpeg",
                exifDateTimeOriginal = "2026:07:02 07:30:00",
                exifOffset = "-04:00",
                mediaStoreDateTaken = ts4,
                fileDateModifiedMs = ts4,
                directGps = null // Unassigned photo during Niagara morning
            )
        )
    }

    private fun getSampleTimelineJson(): String = """
    {
      "semanticSegments": [
        {
          "startTime": "2026-07-01T08:00:00-04:00",
          "endTime": "2026-07-01T08:45:00-04:00",
          "visit": {
            "topCandidate": {
              "placeId": "ChIJ_BostonHome",
              "placeName": "Boston Back Bay",
              "probability": 0.95,
              "placeLocation": { "latLng": "42.3503°, -71.0810°" }
            }
          }
        },
        {
          "startTime": "2026-07-01T08:45:00-04:00",
          "endTime": "2026-07-01T09:30:00-04:00",
          "activity": {
            "topCandidate": { "type": "IN_PASSENGER_VEHICLE", "probability": 0.92 },
            "distanceMeters": 12000.0,
            "start": { "latLng": "42.3503°, -71.0810°" },
            "end": { "latLng": "42.3656°, -71.0096°" },
            "simplifiedRawPath": {
              "points": [
                { "latLng": "42.3503°, -71.0810°", "timestamp": "2026-07-01T08:45:00-04:00" },
                { "latLng": "42.3656°, -71.0096°", "timestamp": "2026-07-01T09:30:00-04:00" }
              ]
            }
          }
        },
        {
          "startTime": "2026-07-01T09:30:00-04:00",
          "endTime": "2026-07-01T11:00:00-04:00",
          "visit": {
            "topCandidate": {
              "placeId": "ChIJ_BOS",
              "placeName": "Boston Logan Airport (BOS)",
              "probability": 0.98,
              "placeLocation": { "latLng": "42.3656°, -71.0096°" }
            }
          }
        },
        {
          "startTime": "2026-07-01T11:00:00-04:00",
          "endTime": "2026-07-01T12:30:00-04:00",
          "activity": {
            "topCandidate": { "type": "FLYING", "probability": 0.96 },
            "distanceMeters": 690000.0,
            "start": { "latLng": "42.3656°, -71.0096°" },
            "end": { "latLng": "43.6777°, -79.6248°" },
            "simplifiedRawPath": {
              "points": [
                { "latLng": "42.3656°, -71.0096°", "timestamp": "2026-07-01T11:00:00-04:00" },
                { "latLng": "43.6777°, -79.6248°", "timestamp": "2026-07-01T12:30:00-04:00" }
              ]
            }
          }
        },
        {
          "startTime": "2026-07-01T12:30:00-04:00",
          "endTime": "2026-07-01T14:00:00-04:00",
          "visit": {
            "topCandidate": {
              "placeId": "ChIJ_YYZ",
              "placeName": "Toronto Pearson Airport (YYZ)",
              "probability": 0.95,
              "placeLocation": { "latLng": "43.6777°, -79.6248°" }
            }
          }
        },
        {
          "startTime": "2026-07-02T09:00:00-04:00",
          "endTime": "2026-07-02T10:30:00-04:00",
          "activity": {
            "topCandidate": { "type": "IN_PASSENGER_VEHICLE", "probability": 0.88 },
            "distanceMeters": 130000.0,
            "start": { "latLng": "43.6532°, -79.3832°" },
            "end": { "latLng": "43.0896°, -79.0849°" },
            "simplifiedRawPath": {
              "points": [
                { "latLng": "43.6532°, -79.3832°", "timestamp": "2026-07-02T09:00:00-04:00" },
                { "latLng": "43.0896°, -79.0849°", "timestamp": "2026-07-02T10:30:00-04:00" }
              ]
            }
          }
        },
        {
          "startTime": "2026-07-02T10:30:00-04:00",
          "endTime": "2026-07-02T16:00:00-04:00",
          "visit": {
            "topCandidate": {
              "placeId": "ChIJ_Niagara",
              "placeName": "Niagara Falls",
              "probability": 0.99,
              "placeLocation": { "latLng": "43.0896°, -79.0849°" }
            }
          }
        },
        {
          "startTime": "2026-07-02T16:00:00-04:00",
          "endTime": "2026-07-02T17:30:00-04:00",
          "activity": {
            "topCandidate": { "type": "WALKING", "probability": 0.94 },
            "distanceMeters": 3500.0,
            "start": { "latLng": "43.0896°, -79.0849°" },
            "end": { "latLng": "43.0850°, -79.0780°" }
          }
        },
        {
          "startTime": "2026-07-02T17:30:00-04:00",
          "endTime": "2026-07-02T20:00:00-04:00",
          "visit": {
            "topCandidate": {
              "placeId": "ChIJ_Skylon",
              "placeName": "Skylon Tower Observation",
              "probability": 0.96,
              "placeLocation": { "latLng": "43.0850°, -79.0780°" }
            }
          }
        }
      ]
    }
    """.trimIndent()
}
