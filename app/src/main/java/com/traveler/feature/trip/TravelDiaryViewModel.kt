package com.traveler.feature.trip

import android.app.Application
import com.traveler.core.tasks.*
import com.traveler.core.media.TripMediaFiles
import com.traveler.core.media.tripMemoryStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.traveler.core.common.geo.GeoPoint
import com.traveler.core.database.TravelerDatabase
import com.traveler.core.model.*
import com.traveler.data.repository.TripRepositoryImpl
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch

sealed interface TripDetailUiState {
    object Loading : TripDetailUiState
    data class Success(val trip: Trip, val displayed: Trip = trip.displayRoute()) : TripDetailUiState
    data class Error(val message: String) : TripDetailUiState
}

class TravelDiaryViewModel(application: Application) : AndroidViewModel(application) {

    private val repository = TripRepositoryImpl(
        TravelerDatabase.getDatabase(application)
    )

    private val _uiState = MutableStateFlow<TripDetailUiState>(TripDetailUiState.Loading)
    val uiState: StateFlow<TripDetailUiState> = _uiState.asStateFlow()

    private val _focusedLocation = MutableStateFlow<GeoPoint?>(null)
    val focusedLocation: StateFlow<GeoPoint?> = _focusedLocation.asStateFlow()

    private val _selectedPhoto = MutableStateFlow<MediaItem?>(null)
    val selectedPhoto: StateFlow<MediaItem?> = _selectedPhoto.asStateFlow()

    private val _editingSegment = MutableStateFlow<MovementSegment?>(null)
    val editingSegment: StateFlow<MovementSegment?> = _editingSegment.asStateFlow()

    private val _editingVisit = MutableStateFlow<Visit?>(null)
    val editingVisit: StateFlow<Visit?> = _editingVisit.asStateFlow()

    private var currentTripId: String? = null

    // Loading or analysing a large diary can finish after the user has edited its title or book.
    private var metadataRevision = 0L

    private var loadJob: kotlinx.coroutines.Job? = null
    private val _photoPreparation = MutableStateFlow("")
    val photoPreparation: StateFlow<String> = _photoPreparation.asStateFlow()
    fun loadTrip(tripId: String, refreshPhotos: Boolean = false) {
        currentTripId = tripId
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            _photoPreparation.value = ""
            val revision = metadataRevision
            suspend fun display(loaded: Trip) {
                val shown = withContext(Dispatchers.Default) { loaded.displayRoute() }
                if (currentTripId != loaded.id) return
                val visible = (_uiState.value as? TripDetailUiState.Success)?.trip
                val current = if (revision != metadataRevision && visible?.id == loaded.id)
                    loaded.copy(title = visible.title, bookEdits = visible.bookEdits) else loaded
                _uiState.value = TripDetailUiState.Success(current, if (current === loaded) shown
                    else shown.copy(title=current.title,bookEdits=current.bookEdits))
            }
            val alreadyOpen = (_uiState.value as? TripDetailUiState.Success)?.trip?.id == tripId
            if (!alreadyOpen) _uiState.value = TripDetailUiState.Loading
            try {
                val trip = repository.getTripById(tripId)
                if (trip != null) {
                    getApplication<Application>().getSharedPreferences("library_views",0).edit().putString("lastTrip",tripId).apply()
                    val store = tripMemoryStore(getApplication(), tripId)
                    if (!refreshPhotos) {
                        val work = TravelTasks.state.value.firstOrNull { it.photoAnalysis && tripId in it.trips }
                        val stopped = work?.kind == INITIAL_CURATE &&
                            work.status in setOf("CANCELLED","INTERRUPTED","FAILED")
                        if (!alreadyOpen || stopped || work?.active == true) {
                            val preview = withContext(Dispatchers.IO) {
                                val ready = if (stopped) store.currentSelection(trip) else null
                                TripMediaFiles.resolve(getApplication(), ready ?: store.withCachedFeatures(trip))
                            }
                            display(preview)
                        }
                        if (stopped || work?.active == true) return@launch
                    }
                    val prepared = store.prepare(trip, refreshPhotos) { done, total ->
                        _photoPreparation.value = "사진 구성 준비 중 · $done / $total"
                    }
                    _photoPreparation.value = ""
                    display(kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { com.traveler.core.media.TripMediaFiles.resolve(getApplication(), prepared) })
                } else {
                    _uiState.value = TripDetailUiState.Error("Trip not found")
                }
            } catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (e: Exception) {
                _uiState.value = TripDetailUiState.Error(e.message ?: "Failed to load trip")
            }
        }
    }

    init {
        viewModelScope.launch {
            var knownBatch = emptySet<String>()
            var known = com.traveler.core.tasks.TravelTasks.state.value.filter { it.status == "DONE" }.map { it.id }.toSet()
            com.traveler.core.tasks.TravelTasks.state.collect { tasks ->
                val completed = tasks.filter { it.status == "DONE" }
                val changed = completed.any { it.id !in known && currentTripId in it.trips && it.kind in setOf("ADD_MEDIA", "KEEP") }
                known = completed.map { it.id }.toSet()
                val refreshed = tasks.filter { it.photoAnalysis && currentTripId in it.completed && !it.active }
                    .map { it.id }.toSet()
                if (changed || (refreshed - knownBatch).isNotEmpty()) currentTripId?.let { loadTrip(it) }
                knownBatch = refreshed
            }
        }
    }

    suspend fun editRoute(trip:com.traveler.core.model.Trip, edits:com.traveler.core.model.RouteEdits) {
        repository.editRoute(trip,edits)
        loadTrip(trip.id)
    }

    fun refreshMemories() { currentTripId?.let { loadTrip(it, refreshPhotos = true) } }

    suspend fun renameTrip(id: String, title: String, subtitle: String?, english: Boolean) {
        val edits = repository.renameTrip(id, title, subtitle, english)
        metadataRevision++
        val state = _uiState.value as? TripDetailUiState.Success ?: return
        if (state.trip.id == id) _uiState.value = TripDetailUiState.Success(
            state.trip.copy(title = title.trim(), bookEdits = edits))
    }

    suspend fun editBook(id: String, change: (BookEdits) -> BookEdits) {
        val edits = repository.editBook(id, change)
        metadataRevision++
        val state = _uiState.value as? TripDetailUiState.Success ?: return
        if (state.trip.id == id) _uiState.value = TripDetailUiState.Success(state.trip.copy(bookEdits = edits))
    }

    fun focusLocation(point: GeoPoint) {
        _focusedLocation.value = point
    }

    fun openPhotoDetail(photo: MediaItem) {
        _selectedPhoto.value = photo
    }

    fun closePhotoDetail() {
        _selectedPhoto.value = null
    }

    fun openEditTransport(segment: MovementSegment) {
        _editingSegment.value = segment
    }

    fun closeEditTransport() {
        _editingSegment.value = null
    }

    fun openEditVisit(visit: Visit) {
        _editingVisit.value = visit
    }

    fun closeEditVisit() {
        _editingVisit.value = null
    }

    fun overrideTransportMode(segmentId: String, newMode: TransportMode, remember: Boolean = false) {
        val tripId = currentTripId ?: return
        viewModelScope.launch {
            repository.editTransport(tripId, segmentId, newMode, remember)
            loadTrip(tripId)
            _editingSegment.value = null
        }
    }

    fun overrideVisitName(visitId: String, newName: String, remember: Boolean = false) {
        val tripId = currentTripId ?: return
        viewModelScope.launch {
            repository.editVisit(tripId, visitId, newName, remember)
            loadTrip(tripId)
            _editingVisit.value = null
        }
    }

    fun overrideMediaVisit(mediaKey: String, visitId: String?) {
        val tripId = currentTripId ?: return
        viewModelScope.launch {
            repository.updateMediaVisit(tripId, mediaKey, visitId)
            loadTrip(tripId)
        }
    }

    fun toggleRepresentativeMedia(photo: MediaItem) {
        val tripId = currentTripId ?: return
        val newRep = !photo.isRepresentative
        viewModelScope.launch {
            repository.setRepresentativeMedia(tripId, photo.id, newRep)
            com.traveler.core.media.PhotoTaste.vote(getApplication(), tripId, photo, newRep)
            loadTrip(tripId)
            _selectedPhoto.value?.takeIf { it.id == photo.id }?.let { current ->
                _selectedPhoto.compareAndSet(current, current.copy(isRepresentative = newRep))
            }
        }
    }
}
