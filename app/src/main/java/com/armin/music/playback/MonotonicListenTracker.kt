package com.armin.music.playback

/**
 * Pure-Kotlin monotonic listen-time tracker.
 * Accumulates elapsed playback time ONLY while playing; immune to seek-forward abuse.
 */
class MonotonicListenTracker(
    private val elapsedRealtimeMs: () -> Long,
) {
    data class ListenSnapshot(
        val trackId: Long,
        val prevTrackId: Long?,
        val durationMs: Long,
        val listenedMs: Long,
        val isManualStart: Boolean,
        val isReplayCycle: Boolean,
    ) {
        val completionRatio: Float
            get() = (listenedMs.toFloat() / durationMs.coerceAtLeast(1L).toFloat()).coerceIn(0f, 1f)
    }

    private var activeTrackId: Long? = null
    private var prevTrackId: Long? = null
    private var activeDurationMs: Long = 0L
    private var accumulatedMs: Long = 0L
    private var playingSinceElapsedMs: Long? = null
    private var isManualStart: Boolean = false

    val currentTrackId: Long?
        get() = activeTrackId

    val currentListenedMs: Long
        get() {
            val runningDelta = playingSinceElapsedMs?.let { started ->
                (elapsedRealtimeMs() - started).coerceAtLeast(0L)
            } ?: 0L
            return accumulatedMs + runningDelta
        }

    fun onPlayingChanged(isPlaying: Boolean) {
        if (activeTrackId == null) {
            playingSinceElapsedMs = null
            return
        }
        val now = elapsedRealtimeMs()
        if (isPlaying) {
            if (playingSinceElapsedMs == null) {
                playingSinceElapsedMs = now
            }
        } else {
            playingSinceElapsedMs?.let { started ->
                accumulatedMs += (now - started).coerceAtLeast(0L)
            }
            playingSinceElapsedMs = null
        }
    }

    /**
     * Switches to a new track, returning a snapshot of the previous track if one was active.
     */
    fun onTrackChanged(
        newTrackId: Long,
        durationMs: Long,
        isPlaying: Boolean,
        isManual: Boolean,
    ): ListenSnapshot? {
        val flushed = flushInternal(isReplayCycle = false)
        if (flushed != null && flushed.trackId != newTrackId) {
            prevTrackId = flushed.trackId
        }
        activeTrackId = newTrackId
        activeDurationMs = durationMs.coerceAtLeast(1L)
        accumulatedMs = 0L
        isManualStart = isManual
        playingSinceElapsedMs = if (isPlaying) elapsedRealtimeMs() else null
        return flushed
    }

    /**
     * Records a completed single-track loop cycle and resets accumulated listen time for the next cycle.
     */
    fun onLoopCycleCompleted(isPlaying: Boolean): ListenSnapshot? {
        val currentId = activeTrackId ?: return null
        val snapshot = flushInternal(isReplayCycle = true) ?: return null
        activeTrackId = currentId
        accumulatedMs = 0L
        isManualStart = false
        playingSinceElapsedMs = if (isPlaying) elapsedRealtimeMs() else null
        return snapshot
    }

    fun flushCurrent(): ListenSnapshot? {
        val snapshot = flushInternal(isReplayCycle = false)
        if (snapshot != null) {
            prevTrackId = snapshot.trackId
        }
        activeTrackId = null
        activeDurationMs = 0L
        accumulatedMs = 0L
        playingSinceElapsedMs = null
        isManualStart = false
        return snapshot
    }

    fun updateDurationIfUnknown(durationMs: Long) {
        if (durationMs > 0L) {
            activeDurationMs = durationMs
        }
    }

    private fun flushInternal(isReplayCycle: Boolean): ListenSnapshot? {
        val trackId = activeTrackId ?: return null
        val now = elapsedRealtimeMs()
        playingSinceElapsedMs?.let { started ->
            accumulatedMs += (now - started).coerceAtLeast(0L)
        }
        playingSinceElapsedMs = null
        return ListenSnapshot(
            trackId = trackId,
            prevTrackId = prevTrackId,
            durationMs = activeDurationMs.coerceAtLeast(1L),
            listenedMs = accumulatedMs,
            isManualStart = isManualStart,
            isReplayCycle = isReplayCycle,
        )
    }
}
