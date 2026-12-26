package com.traveler.feature.home

import com.traveler.core.diagnostics.SessionMetrics
import com.traveler.core.diagnostics.Operation
import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.traveler.core.database.TravelerDatabase
import com.traveler.core.model.Trip
import com.traveler.data.repository.TripRepositoryImpl
import com.traveler.core.media.TripMediaFiles
import com.traveler.core.media.tripMemoryStore
import com.traveler.core.model.MediaItem
import com.traveler.feature.trip.PhotoBook
import kotlinx.coroutines.*
import com.traveler.domain.repository.LIBRARY_PAGE_SIZE
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch

class HomeViewModel(application: Application) : AndroidViewModel(application) {

    private val repository = TripRepositoryImpl(
        TravelerDatabase.getDatabase(application)
    )

    internal val albumRevision = MutableStateFlow(0)
    private val albums = VisibleAlbums(viewModelScope, LIBRARY_PAGE_SIZE) { ids ->
        withContext(Dispatchers.IO) {
            repository.projectPage(ids) { trip ->
                val book = PhotoBook.from(tripMemoryStore(getApplication(), trip.id).withCachedFeatures(trip))
                fun resolve(media: MediaItem?) = media?.let { TripMediaFiles.resolveMedia(getApplication(), trip.id, it) }
                Album(resolve(book.cover), book.chapters.mapNotNull { chapter ->
                    val day = chapter.dayNumber ?: return@mapNotNull null
                    DayTile(chapter.key, day, chapter.heading, resolve(chapter.spread.firstOrNull()))
                }, photosOnly = trip.totalMediaCount > 0 && trip.days.none { day -> day.items.any {
                    it is com.traveler.core.model.TripDayItem.VisitItem || it is com.traveler.core.model.TripDayItem.MovementItem
                } })
            }
        }
    }
    internal suspend fun album(id: String): Album? = albums.get(id)

    internal suspend fun coverChoices(id: String) = withContext(Dispatchers.IO) {
        val trip = requireNotNull(repository.getTripById(id))
        val book = PhotoBook.from(TripMediaFiles.resolve(getApplication(), trip))
        trip.bookEdits.coverId to book.chapters.flatMap { it.media }
    }

    internal suspend fun saveCover(id: String, chosen: String?) {
        withContext(Dispatchers.IO) { repository.editBook(id) { it.copy(coverId = chosen) } }
        albumRevision.value++
    }

    private val preferences = application.getSharedPreferences("home_sort", 0)
    val sort = MutableStateFlow(TripSort.entries.firstOrNull { it.name == preferences.getString("sort", null) } ?: TripSort.CREATED)
    val ascending = MutableStateFlow(preferences.getBoolean("ascending", false))
    private val trashPrefs = application.getSharedPreferences("trip_trash", 0)
    private val trashIds = MutableStateFlow(com.traveler.core.media.TripTrash.ids(application))
    private val trashListener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> trashIds.value = com.traveler.core.media.TripTrash.ids(application) }
    internal data class LibraryUi(val trips: List<Trip> = emptyList(), val loading: Boolean = true, val failed: Boolean = false)
    private val retry = MutableStateFlow(0)
    internal fun retryLibrary() { retry.value++ }
    internal val library = retry.flatMapLatest { generation ->
        combine(repository.getAllTrips(), sort, ascending, trashIds) { trips, sort, ascending, trash ->
            LibraryUi(sort.sorted(trips.filterNot { it.id in trash }, ascending), loading = false)
        }.onStart { if (generation > 0) emit(LibraryUi()) }
            .catch { emit(LibraryUi(loading = false, failed = true)) }
            .flowOn(Dispatchers.Default)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), LibraryUi())

    internal suspend fun archive(trips: List<Trip>, progress: (Int) -> Unit) =
        com.traveler.feature.atlas.TravelArchive.load(getApplication(), repository, trips, progress)

    internal suspend fun shelf(trips: List<Trip>, progress: (Int) -> Unit) =
        SessionMetrics.measure(Operation.INDEX) { ShelfIndex.load(getApplication(), repository, trips, progress) }

    fun setSort(value: TripSort, increasing: Boolean = ascending.value) {
        sort.value = value
        ascending.value = increasing
        preferences.edit().putString("sort", value.name).putBoolean("ascending", increasing).apply()
    }

    init {
        trashPrefs.registerOnSharedPreferenceChangeListener(trashListener)
        viewModelScope.launch {
            var last: Pair<String, Int>? = null
            com.traveler.core.tasks.TravelTasks.state.collect { tasks ->
                val batch = tasks.firstOrNull { it.kind in listOf(com.traveler.core.tasks.REANALYZE,com.traveler.core.tasks.SINGLE_ANALYSIS) }
                val revision = batch?.let { it.id to it.completed.size }
                if (revision != last && revision != null && revision.second > 0) albumRevision.value++
                last = revision
            }
        }
        viewModelScope.launch {
            repository.cleanOrphanTripData()
        }
    }

    fun deleteTrip(tripId: String) {
        if (com.traveler.core.tasks.TravelTasks.state.value.any { it.active && tripId in it.trips }) return
        viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) { com.traveler.core.media.TripTrash.move(getApplication(), tripId) }
    }
    override fun onCleared() { trashPrefs.unregisterOnSharedPreferenceChangeListener(trashListener); super.onCleared() }
}
