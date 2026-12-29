package com.armin.music.playback

import android.os.SystemClock
import androidx.media3.common.Player
import com.armin.music.engine.RecommenderRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * Coordinates Media3 player lifecycle with [MonotonicListenTracker] and [RecommenderRepository].
 */
class PlaybackTracker(
    private val recommenderRepository: RecommenderRepository,
    private val scope: CoroutineScope,
    private val persistenceScope: CoroutineScope = scope,
    elapsedRealtimeMs: () -> Long = { SystemClock.elapsedRealtime() },
) {
    private val tracker = MonotonicListenTracker(elapsedRealtimeMs)

    fun onIsPlayingChanged(isPlaying: Boolean) {
        tracker.onPlayingChanged(isPlaying)
    }

    fun onDurationKnown(durationMs: Long) {
        tracker.updateDurationIfUnknown(durationMs)
    }

    fun onMediaItemTransition(
        trackId: Long?,
        durationMs: Long,
        isPlaying: Boolean,
        reason: Int,
        afterFlush: (suspend () -> Unit)? = null,
    ) {
        if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT) {
            val replaySnapshot = tracker.onLoopCycleCompleted(isPlaying)
            scope.launch {
                if (replaySnapshot != null) {
                    recommenderRepository.recordListenSnapshot(replaySnapshot)
                }
                afterFlush?.invoke()
            }
            return
        }

        if (trackId == null) {
            val flushed = tracker.flushCurrent()
            if (flushed != null || afterFlush != null) {
                scope.launch {
                    if (flushed != null) {
                        recommenderRepository.recordListenSnapshot(flushed)
                    }
                    afterFlush?.invoke()
                }
            }
            return
        }

        // If already flushed synchronously before seekToNext, avoid double-flushing the same track.
        if (tracker.currentTrackId == trackId) {
            tracker.updateDurationIfUnknown(durationMs)
            if (afterFlush != null) {
                scope.launch { afterFlush() }
            }
            return
        }

        val isManual = reason == Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED ||
            reason == Player.MEDIA_ITEM_TRANSITION_REASON_SEEK
        val previousSnapshot = tracker.onTrackChanged(
            newTrackId = trackId,
            durationMs = durationMs,
            isPlaying = isPlaying,
            isManual = isManual,
        )

        if (previousSnapshot != null || afterFlush != null) {
            scope.launch {
                if (previousSnapshot != null) {
                    recommenderRepository.recordListenSnapshot(previousSnapshot)
                }
                afterFlush?.invoke()
            }
        }
    }

    /**
     * Captures and flushes the current track's listen snapshot BEFORE picking next tracks
     * so manual skips immediately update SESSION vector and play_events.
     */
    fun flushManualSkipAndRun(
        nextTrackId: Long?,
        nextDurationMs: Long,
        isPlaying: Boolean,
        afterFlush: suspend () -> Unit,
    ) {
        val snapshot = if (nextTrackId != null) {
            tracker.onTrackChanged(
                newTrackId = nextTrackId,
                durationMs = nextDurationMs,
                isPlaying = isPlaying,
                isManual = true,
            )
        } else {
            tracker.flushCurrent()
        }
        scope.launch {
            if (snapshot != null) {
                recommenderRepository.recordListenSnapshot(snapshot)
            }
            afterFlush()
        }
    }

    fun flushOnStop() {
        val snapshot = tracker.flushCurrent() ?: return
        persistenceScope.launch {
            recommenderRepository.recordListenSnapshot(snapshot)
        }
    }
}
