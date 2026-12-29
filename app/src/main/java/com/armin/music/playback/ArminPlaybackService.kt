package com.armin.music.playback

import android.app.PendingIntent
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.annotation.OptIn
import androidx.core.os.bundleOf
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.CommandButton
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionResult
import com.armin.music.ArminApplication
import com.armin.music.MainActivity
import com.armin.music.data.db.TrackEntity
import com.armin.music.engine.QueueMode
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

@OptIn(UnstableApi::class)
class ArminPlaybackService : MediaSessionService() {
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val prefetchMutex = Mutex()

    private var mediaSession: MediaSession? = null
    private var exoPlayer: ExoPlayer? = null
    private var playbackTracker: PlaybackTracker? = null
    private var queueMode: QueueMode = QueueMode.LIBRARY

    override fun onCreate() {
        super.onCreate()

        val container = (application as ArminApplication).container
        val recommenderRepo = container.recommenderRepository
        val tracker = PlaybackTracker(recommenderRepo, serviceScope)
        playbackTracker = tracker

        val audioAttributes = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
            .build()

        val rawPlayer = ExoPlayer.Builder(this)
            .setAudioAttributes(audioAttributes, /* handleAudioFocus = */ true)
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_LOCAL)
            .build()
            .apply {
                repeatMode = Player.REPEAT_MODE_OFF
            }
        exoPlayer = rawPlayer

        val forwardingPlayer = object : ForwardingPlayer(rawPlayer) {
            override fun seekToNext() {
                handleManualSkipNext(rawPlayer, tracker, recommenderRepo)
            }

            override fun seekToNextMediaItem() {
                handleManualSkipNext(rawPlayer, tracker, recommenderRepo)
            }
        }

        rawPlayer.addListener(
            object : Player.Listener {
                override fun onIsPlayingChanged(isPlaying: Boolean) {
                    tracker.onIsPlayingChanged(isPlaying)
                }

                override fun onPlaybackStateChanged(playbackState: Int) {
                    if (playbackState == Player.STATE_READY) {
                        val dur = rawPlayer.duration
                        if (dur != C.TIME_UNSET && dur > 0L) {
                            tracker.onDurationKnown(dur)
                        }
                    }
                }

                override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                    val trackId = mediaItem?.mediaId?.toLongOrNull()
                    val duration = rawPlayer.duration.takeIf { it != C.TIME_UNSET && it > 0L } ?: 0L
                    tracker.onMediaItemTransition(
                        trackId = trackId,
                        durationMs = duration,
                        isPlaying = rawPlayer.isPlaying,
                        reason = reason,
                        afterFlush = {
                            prefetchUpcomingIfNeeded(rawPlayer, recommenderRepo)
                        },
                    )
                }
            },
        )

        val launchIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val sessionActivityPendingIntent = PendingIntent.getActivity(
            this,
            0,
            launchIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val sessionCallback = object : MediaSession.Callback {
            override fun onConnect(
                session: MediaSession,
                controller: MediaSession.ControllerInfo,
            ): MediaSession.ConnectionResult {
                val sessionCommands = MediaSession.ConnectionResult.DEFAULT_SESSION_COMMANDS.buildUpon()
                    .add(SessionCommand(CMD_SET_QUEUE_MODE, Bundle.EMPTY))
                    .add(SessionCommand(CMD_TOGGLE_REPEAT_ONE, Bundle.EMPTY))
                    .build()
                return MediaSession.ConnectionResult.AcceptedResultBuilder(session)
                    .setAvailableSessionCommands(sessionCommands)
                    .build()
            }

            override fun onCustomCommand(
                session: MediaSession,
                controller: MediaSession.ControllerInfo,
                customCommand: SessionCommand,
                args: Bundle,
            ): ListenableFuture<SessionResult> {
                when (customCommand.customAction) {
                    CMD_SET_QUEUE_MODE -> {
                        val modeName = args.getString(ARG_QUEUE_MODE) ?: QueueMode.LIBRARY.name
                        val newMode = runCatching { QueueMode.valueOf(modeName) }
                            .getOrDefault(QueueMode.LIBRARY)
                        val seedId = args.getLong(ARG_SEED_TRACK_ID, -1L).takeIf { it >= 0L }
                        setQueueMode(newMode, seedId, rawPlayer, recommenderRepo)
                    }
                    CMD_TOGGLE_REPEAT_ONE -> {
                        rawPlayer.repeatMode = if (rawPlayer.repeatMode == Player.REPEAT_MODE_ONE) {
                            Player.REPEAT_MODE_OFF
                        } else {
                            Player.REPEAT_MODE_ONE
                        }
                    }
                }
                return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
            }
        }

        mediaSession = MediaSession.Builder(this, forwardingPlayer)
            .setSessionActivity(sessionActivityPendingIntent)
            .setCallback(sessionCallback)
            .build()
            .also { session ->
                session.setSessionExtras(bundleOf(EXTRA_QUEUE_MODE to queueMode.name))
            }
    }

    private fun handleManualSkipNext(
        rawPlayer: ExoPlayer,
        tracker: PlaybackTracker,
        recommenderRepo: com.armin.music.engine.RecommenderRepository,
    ) {
        val nextIndex = rawPlayer.nextMediaItemIndex
        val nextItem = if (nextIndex != C.INDEX_UNSET && nextIndex < rawPlayer.mediaItemCount) {
            rawPlayer.getMediaItemAt(nextIndex)
        } else {
            null
        }
        val nextId = nextItem?.mediaId?.toLongOrNull()

        tracker.flushManualSkipAndRun(
            nextTrackId = nextId,
            nextDurationMs = 0L,
            isPlaying = rawPlayer.isPlaying,
        ) {
            prefetchUpcomingIfNeeded(rawPlayer, recommenderRepo)
            if (nextId == null && queueMode != QueueMode.LIBRARY && rawPlayer.hasNextMediaItem()) {
                rawPlayer.seekToNextMediaItem()
                rawPlayer.play()
            }
        }

        if (nextItem != null) {
            rawPlayer.seekToNextMediaItem()
        }
    }

    private fun setQueueMode(
        newMode: QueueMode,
        seedTrackId: Long?,
        rawPlayer: ExoPlayer,
        recommenderRepo: com.armin.music.engine.RecommenderRepository,
    ) {
        queueMode = newMode
        mediaSession?.setSessionExtras(bundleOf(EXTRA_QUEUE_MODE to newMode.name))
        if (newMode != QueueMode.LIBRARY) {
            serviceScope.launch {
                if (newMode == QueueMode.RADIO && seedTrackId != null) {
                    recommenderRepo.seedSessionFromTrack(seedTrackId)
                }
                prefetchUpcomingIfNeeded(rawPlayer, recommenderRepo)
            }
        }
    }

    /**
     * Prefetches tracks on Dispatchers.Default whenever <= 2 upcoming items remain in Radio or Mood Mix mode.
     * Always excludes activeQueueIds from candidates.
     */
    private suspend fun prefetchUpcomingIfNeeded(
        rawPlayer: ExoPlayer,
        recommenderRepo: com.armin.music.engine.RecommenderRepository,
    ) {
        if (queueMode == QueueMode.LIBRARY) return
        prefetchMutex.withLock {
            while (true) {
                val snapshot = withContext(Dispatchers.Main.immediate) {
                    val count = rawPlayer.mediaItemCount
                    val currentIndex = rawPlayer.currentMediaItemIndex.coerceAtLeast(0)
                    val remainingUpcoming = if (count == 0) 0 else (count - 1 - currentIndex).coerceAtLeast(0)
                    val activeIds = (0 until count).mapNotNull { idx ->
                        rawPlayer.getMediaItemAt(idx).mediaId.toLongOrNull()
                    }.toSet()
                    val currentTrackId = rawPlayer.currentMediaItem?.mediaId?.toLongOrNull()
                    Triple(remainingUpcoming, activeIds, currentTrackId)
                }

                val (remainingUpcoming, activeIds, currentTrackId) = snapshot
                if (remainingUpcoming > PREFETCH_THRESHOLD) break

                val nextTrack = recommenderRepo.pickNextTrack(
                    activeQueueIds = activeIds,
                    mode = queueMode,
                    currentTrackId = currentTrackId,
                ) ?: break

                withContext(Dispatchers.Main.immediate) {
                    // Double-check against active queue on Main before appending
                    val currentCount = rawPlayer.mediaItemCount
                    val alreadyInQueue = (0 until currentCount).any { idx ->
                        rawPlayer.getMediaItemAt(idx).mediaId.toLongOrNull() == nextTrack.id
                    }
                    if (!alreadyInQueue || currentCount == 0) {
                        rawPlayer.addMediaItem(nextTrack.toMediaItem())
                        if (rawPlayer.playbackState == Player.STATE_IDLE && rawPlayer.mediaItemCount > 0) {
                            rawPlayer.prepare()
                        }
                    }
                }

                // Prevent infinite loop if library had 1 song and fallback returned it already in queue
                if (activeIds.contains(nextTrack.id)) break
            }
        }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? {
        return mediaSession
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        val player = exoPlayer
        if (player == null || !player.playWhenReady || player.mediaItemCount == 0) {
            stopSelf()
        }
    }

    override fun onDestroy() {
        playbackTracker?.flushOnStop()
        mediaSession?.run {
            player.release()
            release()
        }
        exoPlayer?.release()
        exoPlayer = null
        mediaSession = null
        serviceScope.cancel()
        super.onDestroy()
    }

    companion object {
        const val PREFETCH_THRESHOLD = 2
        const val CMD_SET_QUEUE_MODE = "com.armin.music.CMD_SET_QUEUE_MODE"
        const val CMD_TOGGLE_REPEAT_ONE = "com.armin.music.CMD_TOGGLE_REPEAT_ONE"
        const val ARG_QUEUE_MODE = "queue_mode"
        const val ARG_SEED_TRACK_ID = "seed_track_id"
        const val EXTRA_QUEUE_MODE = "extra_queue_mode"

        fun TrackEntity.toMediaItem(): MediaItem {
            val metadata = MediaMetadata.Builder()
                .setTitle(title)
                .setArtist(artist)
                .setAlbumTitle(album)
                .build()

            return MediaItem.Builder()
                .setMediaId(id.toString())
                .setUri(Uri.parse(uri))
                .setMediaMetadata(metadata)
                .build()
        }
    }
}
