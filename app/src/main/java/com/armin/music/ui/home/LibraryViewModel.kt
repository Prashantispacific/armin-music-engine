package com.armin.music.ui.home

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.armin.music.AppContainer
import com.armin.music.data.db.TrackDao
import com.armin.music.data.db.TrackEntity
import com.armin.music.engine.RecommendationEngine
import com.armin.music.engine.TimeBucket
import com.armin.music.playback.PlaybackState
import com.armin.music.ui.debug.DebugMetricsCalculator
import com.armin.music.ui.debug.DebugMetricsSnapshot
import com.armin.music.worker.AnalyzeLibraryWorker
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class LibraryUiState(
    val allTracks: List<TrackEntity> = emptyList(),
    val tracks: List<TrackEntity> = emptyList(),
    val rediscoveredTracks: List<TrackEntity> = emptyList(),
    val likedTracks: List<TrackEntity> = emptyList(),
    val searchQuery: String = "",
    val isScanning: Boolean = false,
    val lastSyncStats: TrackDao.SyncStats? = null,
    val scanError: String? = null,
    val backupStatus: String? = null,
    val currentTimeBucket: TimeBucket = TimeBucket.fromTimestamp(System.currentTimeMillis()),
    val debugMetrics: DebugMetricsSnapshot = DebugMetricsSnapshot(),
    val playback: PlaybackState = PlaybackState(),
)

class LibraryViewModel(
    application: Application,
    private val container: AppContainer,
) : AndroidViewModel(application) {
    private val searchQuery = MutableStateFlow("")
    private val isScanning = MutableStateFlow(false)
    private val lastSyncStats = MutableStateFlow<TrackDao.SyncStats?>(null)
    private val scanError = MutableStateFlow<String?>(null)
    private val backupStatus = MutableStateFlow<String?>(null)

    private val rediscoveryCutoffMs = System.currentTimeMillis() - RecommendationEngine.FOURTEEN_DAYS_MS

    private val libraryDataFlow = combine(
        container.trackDao.observeAvailableTracks(),
        container.trackDao.observeRediscoveredTracks(rediscoveryCutoffMs),
        container.trackDao.observeLikedTracks(),
        container.playEventDao.observeAllEvents(),
        searchQuery,
    ) { allTracks, rediscovered, liked, events, query ->
        val trimmed = query.trim()
        val filtered = if (trimmed.isEmpty()) {
            allTracks
        } else {
            allTracks.filter { track ->
                track.title.contains(trimmed, ignoreCase = true) ||
                    track.artist.contains(trimmed, ignoreCase = true) ||
                    track.album.contains(trimmed, ignoreCase = true)
            }
        }
        val metrics = DebugMetricsCalculator.compute(allTracks, events)
        LibrarySnapshot(allTracks, filtered, rediscovered, liked, trimmed, metrics)
    }

    val uiState: StateFlow<LibraryUiState> = combine(
        libraryDataFlow,
        isScanning,
        lastSyncStats,
        scanError,
        backupStatus,
        container.playbackController.state,
    ) { values ->
        val snapshot = values[0] as LibrarySnapshot
        LibraryUiState(
            allTracks = snapshot.allTracks,
            tracks = snapshot.filteredTracks,
            rediscoveredTracks = snapshot.rediscovered,
            likedTracks = snapshot.liked,
            searchQuery = snapshot.query,
            isScanning = values[1] as Boolean,
            lastSyncStats = values[2] as TrackDao.SyncStats?,
            scanError = values[3] as String?,
            backupStatus = values[4] as String?,
            currentTimeBucket = TimeBucket.fromTimestamp(System.currentTimeMillis()),
            debugMetrics = snapshot.metrics,
            playback = values[5] as PlaybackState,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = LibraryUiState(),
    )

    fun onSearchQueryChanged(query: String) {
        searchQuery.value = query
    }

    fun scanLibrary() {
        if (isScanning.value) return
        viewModelScope.launch {
            isScanning.value = true
            scanError.value = null
            runCatching {
                val stats = container.mediaStoreScanner.scanAndSync()
                container.recommenderRepository.ensureFallbackFeatures()
                AnalyzeLibraryWorker.enqueue(getApplication())
                stats
            }.onSuccess { stats ->
                lastSyncStats.value = stats
            }.onFailure { error ->
                scanError.value = error.localizedMessage ?: "Failed to scan local music"
            }
            isScanning.value = false
        }
    }

    fun triggerAudioAnalysis() {
        AnalyzeLibraryWorker.enqueue(getApplication())
        backupStatus.value = "Background bliss-rs audio analysis scheduled."
    }

    fun playTrack(track: TrackEntity) {
        val currentList = uiState.value.tracks.ifEmpty { uiState.value.allTracks }
        val index = currentList.indexOfFirst { it.id == track.id }
        if (index >= 0) {
            container.playbackController.playTracks(currentList, index)
        }
    }

    fun startRadio(seedTrack: TrackEntity? = null) {
        val state = uiState.value
        val track = seedTrack
            ?: state.playback.currentTrackId?.let { id -> state.allTracks.firstOrNull { it.id == id } }
            ?: state.likedTracks.firstOrNull()
            ?: state.allTracks.firstOrNull()
            ?: return
        container.playbackController.startRadioFromTrack(track)
    }

    fun startMoodMix() {
        viewModelScope.launch {
            val state = uiState.value
            val currentId = state.playback.currentTrackId
            val activeIds = if (currentId != null) setOf(currentId) else emptySet()
            val picked = container.recommenderRepository.pickNextTrack(
                activeQueueIds = activeIds,
                mode = com.armin.music.engine.QueueMode.MOOD_MIX,
                currentTrackId = currentId,
            ) ?: state.allTracks.firstOrNull() ?: return@launch
            container.playbackController.startMoodMix(picked)
        }
    }

    fun toggleLike(track: TrackEntity) {
        viewModelScope.launch {
            container.recommenderRepository.setTrackLiked(track.id, !track.isLiked)
        }
    }

    fun toggleCurrentLike() {
        val currentId = uiState.value.playback.currentTrackId ?: return
        val track = uiState.value.allTracks.firstOrNull { it.id == currentId } ?: return
        toggleLike(track)
    }

    fun toggleRepeatOne() {
        container.playbackController.toggleRepeatOne()
    }

    fun togglePlayPause() {
        container.playbackController.togglePlayPause()
    }

    fun skipNext() {
        container.playbackController.skipToNext()
    }

    fun skipPrevious() {
        container.playbackController.skipToPrevious()
    }

    fun seekTo(positionMs: Long) {
        container.playbackController.seekTo(positionMs)
    }

    fun exportBackup(uri: Uri) {
        viewModelScope.launch {
            runCatching {
                container.tasteBackupManager.exportToUri(uri)
            }.onSuccess { summary ->
                backupStatus.value = "Exported ${summary.tracksExported} tracks, " +
                    "${summary.transitionsExported} transitions, " +
                    "${summary.tasteVectorsExported} taste vectors."
            }.onFailure { err ->
                backupStatus.value = "Export failed: ${err.localizedMessage ?: "unknown error"}"
            }
        }
    }

    fun importBackup(uri: Uri) {
        viewModelScope.launch {
            runCatching {
                container.tasteBackupManager.importFromUri(uri)
            }.onSuccess { summary ->
                backupStatus.value = "Imported ${summary.matchedTracks} tracks, " +
                    "${summary.restoredTransitions} transitions, " +
                    "${summary.restoredTasteVectors} taste vectors."
            }.onFailure { err ->
                backupStatus.value = "Import failed: ${err.localizedMessage ?: "invalid backup"}"
            }
        }
    }

    private data class LibrarySnapshot(
        val allTracks: List<TrackEntity>,
        val filteredTracks: List<TrackEntity>,
        val rediscovered: List<TrackEntity>,
        val liked: List<TrackEntity>,
        val query: String,
        val metrics: DebugMetricsSnapshot,
    )

    class Factory(
        private val application: Application,
        private val container: AppContainer,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return LibraryViewModel(application, container) as T
        }
    }
}
