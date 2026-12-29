package com.armin.music.playback

import android.content.ComponentName
import android.content.Context
import android.os.Bundle
import androidx.core.content.ContextCompat
import androidx.core.os.bundleOf
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionToken
import com.armin.music.data.db.TrackEntity
import com.armin.music.engine.QueueMode
import com.armin.music.engine.TrackPlayReason
import com.armin.music.playback.ArminPlaybackService.Companion.toMediaItem
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

data class QueueItemPreview(
    val queueIndex: Int,
    val trackId: Long,
    val title: String,
    val artist: String,
    val isCurrent: Boolean,
)

data class PlaybackState(
    val currentTrackId: Long? = null,
    val title: String = "",
    val artist: String = "",
    val album: String = "",
    val isPlaying: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val repeatOneEnabled: Boolean = false,
    val hasPrevious: Boolean = false,
    val hasNext: Boolean = false,
    val queueSize: Int = 0,
    val currentQueueIndex: Int = C.INDEX_UNSET,
    val queueMode: QueueMode = QueueMode.LIBRARY,
    val upcomingPreview: List<QueueItemPreview> = emptyList(),
    val playReason: TrackPlayReason? = null,
    val isConnected: Boolean = false,
)

class PlaybackController(
    context: Context,
) {
    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private var controllerFuture: ListenableFuture<MediaController>? = null
    private var controller: MediaController? = null
    private var positionTickerJob: Job? = null

    private val _state = MutableStateFlow(PlaybackState())
    val state: StateFlow<PlaybackState> = _state.asStateFlow()

    private val playerListener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) {
            syncFromPlayer(player)
        }
    }

    private val controllerListener = object : MediaController.Listener {
        override fun onExtrasChanged(controller: MediaController, extras: Bundle) {
            val modeName = extras.getString(ArminPlaybackService.EXTRA_QUEUE_MODE)
            val parsedMode = modeName?.let {
                runCatching { QueueMode.valueOf(it) }.getOrNull()
            } ?: _state.value.queueMode
            _state.value = _state.value.copy(queueMode = parsedMode)
        }
    }

    fun connect() {
        if (controller != null || controllerFuture != null) return
        val sessionToken = SessionToken(
            appContext,
            ComponentName(appContext, ArminPlaybackService::class.java),
        )
        val future = MediaController.Builder(appContext, sessionToken)
            .setListener(controllerListener)
            .buildAsync()
        controllerFuture = future
        future.addListener(
            {
                runCatching { future.get() }
                    .onSuccess { mediaController ->
                        controller = mediaController
                        mediaController.addListener(playerListener)
                        syncFromPlayer(mediaController)
                    }
                    .onFailure {
                        controllerFuture = null
                    }
            },
            ContextCompat.getMainExecutor(appContext),
        )
    }

    fun playTracks(
        tracks: List<TrackEntity>,
        startIndex: Int,
        mode: QueueMode = QueueMode.LIBRARY,
    ) {
        if (tracks.isEmpty() || startIndex !in tracks.indices) return
        val seedId = tracks[startIndex].id
        runWithConnectedPlayer { player ->
            val items = tracks.map { track ->
                track.toMediaItem(
                    TrackPlayReason(
                        mode = mode,
                        isAlgorithmPick = false,
                        featureVersion = track.featureVersion,
                    ),
                )
            }
            player.setMediaItems(items, startIndex, 0L)
            player.prepare()
            player.play()
            sendQueueModeCommand(player, mode, seedId)
            syncFromPlayer(player)
        }
    }

    fun startRadioFromTrack(seedTrack: TrackEntity) {
        val seedReason = TrackPlayReason(
            mode = QueueMode.RADIO,
            isAlgorithmPick = false,
            featureVersion = seedTrack.featureVersion,
            seedTrackTitle = seedTrack.title,
        )
        runWithConnectedPlayer { player ->
            val currentId = player.currentMediaItem?.mediaId?.toLongOrNull()
            if (currentId == seedTrack.id) {
                // Keep the currently playing track running from its current position;
                // only switch/refresh Radio queue picks after it.
                sendQueueModeCommand(player, QueueMode.RADIO, seedTrack.id)
                if (!player.isPlaying) {
                    if (player.playbackState == Player.STATE_IDLE) {
                        player.prepare()
                    }
                    player.play()
                }
                syncFromPlayer(player)
                return@runWithConnectedPlayer
            }

            player.setMediaItems(listOf(seedTrack.toMediaItem(seedReason)), 0, 0L)
            player.prepare()
            player.play()
            sendQueueModeCommand(player, QueueMode.RADIO, seedTrack.id)
            syncFromPlayer(player)
        }
    }

    fun startMoodMix(
        initialTrack: TrackEntity,
        reason: TrackPlayReason? = null,
    ) {
        val resolvedReason = reason ?: TrackPlayReason(
            mode = QueueMode.MOOD_MIX,
            isAlgorithmPick = true,
            featureVersion = initialTrack.featureVersion,
        )
        runWithConnectedPlayer { player ->
            player.setMediaItems(listOf(initialTrack.toMediaItem(resolvedReason)), 0, 0L)
            player.prepare()
            player.play()
            sendQueueModeCommand(player, QueueMode.MOOD_MIX, initialTrack.id)
            syncFromPlayer(player)
        }
    }

    fun toggleRepeatOne() {
        val player = controller ?: return
        player.sendCustomCommand(
            SessionCommand(ArminPlaybackService.CMD_TOGGLE_REPEAT_ONE, Bundle.EMPTY),
            Bundle.EMPTY,
        )
    }

    fun togglePlayPause() {
        val player = controller ?: return
        if (player.isPlaying) {
            player.pause()
        } else {
            if (player.playbackState == Player.STATE_IDLE && player.mediaItemCount > 0) {
                player.prepare()
            }
            player.play()
        }
    }

    fun skipToNext() {
        val player = controller ?: return
        if (player.hasNextMediaItem() || _state.value.queueMode != QueueMode.LIBRARY) {
            player.seekToNextMediaItem()
        }
    }

    fun skipToPrevious() {
        val player = controller ?: return
        if (player.currentPosition > 3_000L || !player.hasPreviousMediaItem()) {
            player.seekTo(0L)
        } else {
            player.seekToPreviousMediaItem()
        }
    }

    fun seekTo(positionMs: Long) {
        val player = controller ?: return
        val clamped = positionMs.coerceAtLeast(0L)
        player.seekTo(clamped)
        _state.value = _state.value.copy(positionMs = clamped)
    }

    fun skipToQueueItem(queueIndex: Int) {
        val player = controller ?: return
        if (queueIndex !in 0 until player.mediaItemCount) return
        if (queueIndex == player.currentMediaItemIndex) {
            if (!player.isPlaying) {
                if (player.playbackState == Player.STATE_IDLE) {
                    player.prepare()
                }
                player.play()
            }
            return
        }
        player.seekToDefaultPosition(queueIndex)
        if (!player.isPlaying) {
            if (player.playbackState == Player.STATE_IDLE) {
                player.prepare()
            }
            player.play()
        }
    }

    private fun sendQueueModeCommand(
        player: MediaController,
        mode: QueueMode,
        seedTrackId: Long?,
    ) {
        _state.value = _state.value.copy(queueMode = mode)
        val args = bundleOf(
            ArminPlaybackService.ARG_QUEUE_MODE to mode.name,
            ArminPlaybackService.ARG_SEED_TRACK_ID to (seedTrackId ?: -1L),
        )
        player.sendCustomCommand(
            SessionCommand(ArminPlaybackService.CMD_SET_QUEUE_MODE, Bundle.EMPTY),
            args,
        )
    }

    private fun runWithConnectedPlayer(block: (MediaController) -> Unit) {
        val ready = controller
        if (ready != null) {
            block(ready)
            return
        }
        connect()
        scope.launch {
            var attempts = 0
            while (controller == null && attempts < 30) {
                delay(50)
                attempts++
            }
            controller?.let(block)
        }
    }

    private fun syncFromPlayer(player: Player) {
        val currentItem = player.currentMediaItem
        val metadata = currentItem?.mediaMetadata
        val trackId = currentItem?.mediaId?.toLongOrNull()
        val duration = player.duration.takeIf { it != C.TIME_UNSET && it > 0L } ?: 0L
        val position = player.currentPosition.coerceAtLeast(0L)
        val playing = player.isPlaying
        val currentIdx = player.currentMediaItemIndex
        val count = player.mediaItemCount

        val preview = buildList {
            val start = (currentIdx.coerceAtLeast(0))
            val end = (start + 15).coerceAtMost(count)
            for (i in start until end) {
                val item: MediaItem = player.getMediaItemAt(i)
                val id = item.mediaId.toLongOrNull() ?: continue
                add(
                    QueueItemPreview(
                        queueIndex = i,
                        trackId = id,
                        title = item.mediaMetadata.title?.toString().orEmpty(),
                        artist = item.mediaMetadata.artist?.toString().orEmpty(),
                        isCurrent = i == currentIdx,
                    ),
                )
            }
        }

        _state.value = _state.value.copy(
            currentTrackId = trackId,
            title = metadata?.title?.toString().orEmpty(),
            artist = metadata?.artist?.toString().orEmpty(),
            album = metadata?.albumTitle?.toString().orEmpty(),
            isPlaying = playing,
            positionMs = position,
            durationMs = duration,
            repeatOneEnabled = player.repeatMode == Player.REPEAT_MODE_ONE,
            hasPrevious = player.hasPreviousMediaItem() || position > 0L,
            hasNext = player.hasNextMediaItem() || _state.value.queueMode != QueueMode.LIBRARY,
            queueSize = count,
            currentQueueIndex = currentIdx,
            upcomingPreview = preview,
            playReason = TrackPlayReason.fromExtras(metadata?.extras),
            isConnected = true,
        )

        if (playing) {
            startPositionTicker()
        } else {
            stopPositionTicker()
        }
    }

    private fun startPositionTicker() {
        if (positionTickerJob?.isActive == true) return
        positionTickerJob = scope.launch {
            while (isActive) {
                val player = controller ?: break
                if (!player.isPlaying) break
                val duration = player.duration.takeIf { it != C.TIME_UNSET && it > 0L }
                    ?: _state.value.durationMs
                _state.value = _state.value.copy(
                    positionMs = player.currentPosition.coerceAtLeast(0L),
                    durationMs = duration,
                )
                delay(250L)
            }
        }
    }

    private fun stopPositionTicker() {
        positionTickerJob?.cancel()
        positionTickerJob = null
    }

    fun release() {
        stopPositionTicker()
        controller?.removeListener(playerListener)
        controllerFuture?.let { MediaController.releaseFuture(it) }
        controller = null
        controllerFuture = null
    }
}
