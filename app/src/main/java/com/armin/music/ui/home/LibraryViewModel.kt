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
import com.armin.music.data.youtube.YouTubeAudioExtractor
import com.armin.music.engine.HomeGreetingProvider
import com.armin.music.engine.RecommendationEngine
import com.armin.music.engine.TimeBucket
import com.armin.music.playback.PlaybackState
import com.armin.music.ui.debug.DebugMetricsCalculator
import com.armin.music.ui.debug.DebugMetricsSnapshot
import com.armin.music.worker.AnalyzeLibraryWorker
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class YouTubeImportUiState(
    val isDialogOpen: Boolean = false,
    val url: String = "",
    val isDownloading: Boolean = false,
    val completed: Int = 0,
    val total: Int = 0,
    val currentFraction: Float = 0f,
    val statusText: String? = null,
    val errorText: String? = null,
)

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
    val greeting: String = HomeGreetingProvider.greetingFor(System.currentTimeMillis()),
    val debugMetrics: DebugMetricsSnapshot = DebugMetricsSnapshot(),
    val playback: PlaybackState = PlaybackState(),
    val radioPreviewTracks: List<TrackEntity> = emptyList(),
    val moodMixPreviewTracks: List<TrackEntity> = emptyList(),
    val youtubeImport: YouTubeImportUiState = YouTubeImportUiState(),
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
    private val radioPreviewTracks = MutableStateFlow<List<TrackEntity>>(emptyList())
    private val moodMixPreviewTracks = MutableStateFlow<List<TrackEntity>>(emptyList())
    private val youtubeImport = MutableStateFlow(YouTubeImportUiState())
    private var youtubeImportJob: Job? = null

    private val libraryDataFlow = combine(
        container.trackDao.observeAvailableTracks(),
        container.trackDao.observeLikedTracks(),
        container.playEventDao.observeAllEvents(),
        searchQuery,
    ) { allTracks, liked, events, query ->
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
        val nowMs = System.currentTimeMillis()
        val rediscoveryCutoffMs = nowMs - RecommendationEngine.FOURTEEN_DAYS_MS
        val rediscovered = allTracks
            .filter { it.lastPlayedAt in 1L..rediscoveryCutoffMs }
            .sortedBy { it.lastPlayedAt }
            .take(20)
        val metrics = DebugMetricsCalculator.compute(allTracks, events, nowMs = nowMs)
        LibrarySnapshot(allTracks, filtered, rediscovered, liked, trimmed, metrics)
    }

    val uiState: StateFlow<LibraryUiState> = combine(
        libraryDataFlow,
        isScanning,
        lastSyncStats,
        scanError,
        backupStatus,
        container.playbackController.state,
        radioPreviewTracks,
        moodMixPreviewTracks,
        youtubeImport,
    ) { values ->
        val snapshot = values[0] as LibrarySnapshot
        val now = System.currentTimeMillis()
        @Suppress("UNCHECKED_CAST")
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
            currentTimeBucket = TimeBucket.fromTimestamp(now),
            greeting = HomeGreetingProvider.greetingFor(now),
            debugMetrics = snapshot.metrics,
            playback = values[5] as PlaybackState,
            radioPreviewTracks = values[6] as List<TrackEntity>,
            moodMixPreviewTracks = values[7] as List<TrackEntity>,
            youtubeImport = values[8] as YouTubeImportUiState,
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
        viewModelScope.launch {
            val resetCount = container.trackDao.resetFailedAnalysis()
            AnalyzeLibraryWorker.enqueue(getApplication(), forceReplace = true)
            backupStatus.value = if (resetCount > 0) {
                "Retrying $resetCount track(s) + pending songs with bliss-rs..."
            } else {
                "Background bliss-rs audio analysis scheduled."
            }
        }
    }

    fun playTrack(track: TrackEntity) {
        container.playbackController.startRadioFromTrack(track)
    }

    fun playFromList(tracks: List<TrackEntity>, track: TrackEntity) {
        container.playbackController.startRadioFromTrack(track)
    }

    fun playLikedSongs() {
        val liked = uiState.value.likedTracks
        if (liked.isNotEmpty()) {
            container.playbackController.playTracks(liked, 0)
        } else {
            startRadio()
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
            val pickedPair = container.recommenderRepository.pickNextTrackWithReason(
                activeQueueIds = activeIds,
                mode = com.armin.music.engine.QueueMode.MOOD_MIX,
                currentTrackId = currentId,
            )
            if (pickedPair != null) {
                container.playbackController.startMoodMix(pickedPair.first, pickedPair.second)
            } else {
                val fallback = state.allTracks.firstOrNull() ?: return@launch
                container.playbackController.startMoodMix(fallback)
            }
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

    fun playQueueItem(queueIndex: Int) {
        container.playbackController.skipToQueueItem(queueIndex)
    }

    fun refreshMixPreviews() {
        viewModelScope.launch {
            val state = uiState.value
            val seed = state.playback.currentTrackId?.let { id ->
                state.allTracks.firstOrNull { it.id == id }
            } ?: state.likedTracks.firstOrNull() ?: state.allTracks.firstOrNull()

            radioPreviewTracks.value = container.recommenderRepository.previewQueueRecommendations(
                mode = com.armin.music.engine.QueueMode.RADIO,
                seedTrackId = seed?.id,
                limit = 15,
            )
            moodMixPreviewTracks.value = container.recommenderRepository.previewQueueRecommendations(
                mode = com.armin.music.engine.QueueMode.MOOD_MIX,
                seedTrackId = state.playback.currentTrackId,
                limit = 15,
            )
        }
    }

    fun openImportDialog(prefillUrl: String? = null) {
        val current = youtubeImport.value
        youtubeImport.value = current.copy(
            isDialogOpen = true,
            url = prefillUrl ?: current.url,
            errorText = null,
        )
    }

    fun dismissImportDialog() {
        youtubeImport.value = youtubeImport.value.copy(isDialogOpen = false)
    }

    fun cancelYouTubeImport(closeDialog: Boolean = false) {
        youtubeImportJob?.cancel()
        youtubeImportJob = null
        youtubeImport.value = youtubeImport.value.copy(
            isDialogOpen = if (closeDialog) false else youtubeImport.value.isDialogOpen,
            isDownloading = false,
            currentFraction = 0f,
            statusText = "Cancelled",
            errorText = null,
        )
    }

    fun onImportUrlChanged(url: String) {
        youtubeImport.value = youtubeImport.value.copy(url = url, errorText = null)
    }

    fun handleSharedText(rawText: String?) {
        val extracted = YouTubeAudioExtractor.extractUrl(rawText) ?: return
        youtubeImportJob?.cancel()
        youtubeImportJob = null
        youtubeImport.value = YouTubeImportUiState(
            isDialogOpen = true,
            url = extracted,
        )
        startYouTubeImport(extracted)
    }

    fun startYouTubeImport(overrideUrl: String? = null) {
        val state = youtubeImport.value
        if (state.isDownloading && youtubeImportJob?.isActive == true) return
        val targetUrl = (overrideUrl ?: state.url).trim()
        if (targetUrl.isBlank()) {
            youtubeImport.value = state.copy(errorText = "Paste a YouTube video or playlist URL")
            return
        }

        youtubeImportJob?.cancel()
        youtubeImportJob = viewModelScope.launch {
            youtubeImport.value = youtubeImport.value.copy(
                isDownloading = true,
                completed = 0,
                total = 1,
                currentFraction = 0f,
                statusText = "Connecting...",
                errorText = null,
            )
            try {
                val summary = container.youTubeAudioExtractor.downloadAudioFromUrl(targetUrl) { progress ->
                    val pct = (progress.itemFraction * 100f).toInt().coerceIn(0, 100)
                    val overallFrac = if (progress.total > 0) {
                        ((progress.completed + progress.itemFraction) / progress.total.toFloat())
                            .coerceIn(0f, 1f)
                    } else {
                        0f
                    }
                    val status = if (pct > 0 && progress.completed < progress.total) {
                        "${progress.completed}/${progress.total}: ${progress.currentTitle} ($pct%)"
                    } else {
                        "${progress.completed}/${progress.total}: ${progress.currentTitle}"
                    }
                    youtubeImport.value = youtubeImport.value.copy(
                        completed = progress.completed,
                        total = progress.total.coerceAtLeast(1),
                        currentFraction = overallFrac,
                        statusText = status,
                    )
                }
                container.mediaStoreScanner.scanAndSync()
                container.recommenderRepository.ensureFallbackFeatures()
                AnalyzeLibraryWorker.enqueue(getApplication())

                val message = buildString {
                    append("Added ${summary.downloadedCount} track")
                    if (summary.downloadedCount != 1) append("s")
                    if (summary.skippedCount > 0) append(" (${summary.skippedCount} already in library)")
                    if (summary.failedCount > 0) append(" · ${summary.failedCount} failed")
                }
                youtubeImport.value = youtubeImport.value.copy(
                    isDownloading = false,
                    currentFraction = 1f,
                    statusText = message,
                    errorText = null,
                )
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (err: Throwable) {
                youtubeImport.value = youtubeImport.value.copy(
                    isDownloading = false,
                    currentFraction = 0f,
                    statusText = null,
                    errorText = err.localizedMessage ?: "Failed to extract audio from URL",
                )
            }
        }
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
