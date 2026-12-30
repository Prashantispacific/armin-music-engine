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
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionResult
import com.armin.music.ArminApplication
import com.armin.music.MainActivity
import com.armin.music.R
import com.armin.music.data.db.TrackEntity
import com.armin.music.engine.QueueMode
import com.armin.music.engine.TrackPlayReason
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
    @Volatile
    private var queueGeneration: Long = 0L

    override fun onCreate() {
        super.onCreate()
        setMediaNotificationProvider(
            DefaultMediaNotificationProvider(this).apply {
                setSmallIcon(R.drawable.ic_stat_armin)
            },
        )

        val container = (application as ArminApplication).container
        val recommenderRepo = container.recommenderRepository
        val tracker = PlaybackTracker(
            recommenderRepository = recommenderRepo,
            scope = serviceScope,
            persistenceScope = container.persistenceScope,
        )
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
                    val fallbackDuration = mediaItem?.mediaMetadata?.extras
                        ?.getLong(EXTRA_DURATION_MS, 0L)
                        ?.takeIf { it > 0L } ?: 0L
                    val duration = rawPlayer.duration.takeIf { it != C.TIME_UNSET && it > 0L }
                        ?: fallbackDuration
                    val gen = queueGeneration
                    tracker.onMediaItemTransition(
                        trackId = trackId,
                        durationMs = duration,
                        isPlaying = rawPlayer.isPlaying,
                        reason = reason,
                        afterFlush = {
                            prefetchUpcomingIfNeeded(rawPlayer, recommenderRepo, gen)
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
        val timeline = rawPlayer.currentTimeline
        val curIdx = rawPlayer.currentMediaItemIndex
        val gen = ++queueGeneration

        if (queueMode != QueueMode.LIBRARY) {
            // Drop stale speculative upcoming tracks so skip feedback updates SESSION before picking the replacement.
            if (curIdx != C.INDEX_UNSET && rawPlayer.mediaItemCount > curIdx + 1) {
                rawPlayer.removeMediaItems(curIdx + 1, rawPlayer.mediaItemCount)
            }
            tracker.flushManualSkipAndRun(
                nextTrackId = null,
                nextDurationMs = 0L,
                isPlaying = rawPlayer.isPlaying,
            ) {
                prefetchUpcomingIfNeeded(rawPlayer, recommenderRepo, gen)
                if (gen == queueGeneration && rawPlayer.hasNextMediaItem()) {
                    rawPlayer.seekToNextMediaItem()
                    rawPlayer.play()
                }
            }
            return
        }

        val nextIndex = if (!timeline.isEmpty && curIdx != C.INDEX_UNSET) {
            timeline.getNextWindowIndex(curIdx, Player.REPEAT_MODE_OFF, rawPlayer.shuffleModeEnabled)
        } else {
            C.INDEX_UNSET
        }
        val nextItem = if (nextIndex != C.INDEX_UNSET && nextIndex < rawPlayer.mediaItemCount) {
            rawPlayer.getMediaItemAt(nextIndex)
        } else {
            null
        }
        val nextId = nextItem?.mediaId?.toLongOrNull()
        val nextDurationMs = nextItem?.mediaMetadata?.extras
            ?.getLong(EXTRA_DURATION_MS, 0L)
            ?.takeIf { it > 0L } ?: 0L

        tracker.flushManualSkipAndRun(
            nextTrackId = nextId,
            nextDurationMs = nextDurationMs,
            isPlaying = rawPlayer.isPlaying,
        ) {}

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
        val gen = ++queueGeneration
        mediaSession?.setSessionExtras(bundleOf(EXTRA_QUEUE_MODE to newMode.name))
        if (newMode != QueueMode.LIBRARY) {
            if (newMode == QueueMode.RADIO && seedTrackId != null) {
                val curIdx = rawPlayer.currentMediaItemIndex
                val curId = rawPlayer.currentMediaItem?.mediaId?.toLongOrNull()
                if (curId == seedTrackId && curIdx >= 0 && rawPlayer.mediaItemCount > curIdx + 1) {
                    rawPlayer.removeMediaItems(curIdx + 1, rawPlayer.mediaItemCount)
                }
            }
            serviceScope.launch {
                if (newMode == QueueMode.RADIO && seedTrackId != null) {
                    recommenderRepo.seedSessionFromTrack(seedTrackId)
                }
                prefetchUpcomingIfNeeded(rawPlayer, recommenderRepo, gen)
            }
        }
    }

    /**
     * Prefetches tracks on Dispatchers.Default whenever <= 2 upcoming items remain in Radio or Mood Mix mode.
     * Excludes current + upcoming queue items, chains Markov transitions along the queue tail,
     * and trims ancient played history so ExoPlayer memory and looping stay healthy indefinitely.
     */
    private suspend fun prefetchUpcomingIfNeeded(
        rawPlayer: ExoPlayer,
        recommenderRepo: com.armin.music.engine.RecommenderRepository,
        expectedGeneration: Long = queueGeneration,
    ) {
        if (queueMode == QueueMode.LIBRARY || expectedGeneration != queueGeneration) return
        prefetchMutex.withLock {
            while (expectedGeneration == queueGeneration && queueMode != QueueMode.LIBRARY) {
                val snapshot = withContext(Dispatchers.Main.immediate) {
                    var currentIndex = rawPlayer.currentMediaItemIndex.coerceAtLeast(0)
                    if (currentIndex > MAX_PAST_QUEUE_ITEMS) {
                        val trimCount = currentIndex - MAX_PAST_QUEUE_ITEMS
                        rawPlayer.removeMediaItems(0, trimCount)
                        currentIndex = rawPlayer.currentMediaItemIndex.coerceAtLeast(0)
                    }
                    val count = rawPlayer.mediaItemCount
                    val remainingUpcoming = if (count == 0) 0 else (count - 1 - currentIndex).coerceAtLeast(0)
                    val activeWindowIds = (currentIndex until count).mapNotNull { idx ->
                        rawPlayer.getMediaItemAt(idx).mediaId.toLongOrNull()
                    }
                    val tailAnchorId = activeWindowIds.lastOrNull()
                    val tailCooldownOrder = activeWindowIds.asReversed()
                    Quad(remainingUpcoming, activeWindowIds.toSet(), tailAnchorId, tailCooldownOrder)
                }

                val (remainingUpcoming, activeIds, tailAnchorId, tailCooldownOrder) = snapshot
                if (remainingUpcoming > PREFETCH_THRESHOLD) break

                val (nextTrack, reason) = recommenderRepo.pickNextTrackWithReason(
                    activeQueueIds = activeIds,
                    mode = queueMode,
                    currentTrackId = tailAnchorId,
                    queuedTailTrackIds = tailCooldownOrder,
                ) ?: break

                if (expectedGeneration != queueGeneration || queueMode == QueueMode.LIBRARY) break

                val added = withContext(Dispatchers.Main.immediate) {
                    if (expectedGeneration != queueGeneration || queueMode == QueueMode.LIBRARY) {
                        return@withContext false
                    }
                    val currentCount = rawPlayer.mediaItemCount
                    val startIdx = rawPlayer.currentMediaItemIndex.coerceAtLeast(0)
                    val alreadyUpcoming = (startIdx until currentCount).any { idx ->
                        rawPlayer.getMediaItemAt(idx).mediaId.toLongOrNull() == nextTrack.id
                    }
                    if (!alreadyUpcoming || currentCount == 0) {
                        rawPlayer.addMediaItem(nextTrack.toMediaItem(reason))
                        if (rawPlayer.playbackState == Player.STATE_IDLE && rawPlayer.mediaItemCount > 0) {
                            rawPlayer.prepare()
                        }
                        true
                    } else {
                        false
                    }
                }

                if (!added || activeIds.contains(nextTrack.id)) break
            }
        }
    }

    private data class Quad<A, B, C, D>(
        val first: A,
        val second: B,
        val third: C,
        val fourth: D,
    )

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
        exoPlayer = null
        mediaSession = null
        serviceScope.cancel()
        super.onDestroy()
    }

    companion object {
        const val PREFETCH_THRESHOLD = 0
        const val MAX_PAST_QUEUE_ITEMS = 25
        const val CMD_SET_QUEUE_MODE = "com.armin.music.CMD_SET_QUEUE_MODE"
        const val CMD_TOGGLE_REPEAT_ONE = "com.armin.music.CMD_TOGGLE_REPEAT_ONE"
        const val ARG_QUEUE_MODE = "queue_mode"
        const val ARG_SEED_TRACK_ID = "seed_track_id"
        const val EXTRA_QUEUE_MODE = "extra_queue_mode"
        private const val EXTRA_DURATION_MS = "extra_duration_ms"

        fun TrackEntity.toMediaItem(reason: TrackPlayReason? = null): MediaItem {
            val extras = bundleOf(EXTRA_DURATION_MS to durationMs).apply {
                reason?.let { putAll(it.toExtras()) }
            }
            val metadata = MediaMetadata.Builder()
                .setTitle(title)
                .setArtist(artist)
                .setAlbumTitle(album)
                .setExtras(extras)
                .build()

            return MediaItem.Builder()
                .setMediaId(id.toString())
                .setUri(Uri.parse(uri))
                .setMediaMetadata(metadata)
                .build()
        }
    }
}
