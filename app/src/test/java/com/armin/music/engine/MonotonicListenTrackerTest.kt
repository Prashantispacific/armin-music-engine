package com.armin.music.engine

import com.armin.music.playback.MonotonicListenTracker
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MonotonicListenTrackerTest {
    @Test
    fun `seeking forward to 95 percent after short listen does not falsely record completion`() {
        var elapsed = 1_000L
        val tracker = MonotonicListenTracker { elapsed }
        val engine = RecommendationEngine()

        // Track is 200 seconds long
        tracker.onTrackChanged(
            newTrackId = 42L,
            durationMs = 200_000L,
            isPlaying = true,
            isManual = true,
        )

        // Listen for 3 seconds
        elapsed += 3_000L
        // User pauses for 60 seconds (must NOT count toward listenedMs)
        tracker.onPlayingChanged(false)
        elapsed += 60_000L
        // User seeks to 95% and plays for 2 seconds before skipping
        tracker.onPlayingChanged(true)
        elapsed += 2_000L

        val snapshot = tracker.flushCurrent()!!
        assertEquals(5_000L, snapshot.listenedMs)
        assertEquals(0.025f, snapshot.completionRatio, 1e-4f)

        val feedback = engine.classifyPlaybackFeedback(
            listenedMs = snapshot.listenedMs,
            durationMs = snapshot.durationMs,
        )
        assertEquals(RecommendationEngine.FeedbackKind.EARLY_SKIP, feedback)
        assertEquals(-2.5f, feedback.weight, 1e-6f)
    }

    @Test
    fun `single track loop records REPLAYED once per loop cycle and resets accumulator`() {
        var elapsed = 0L
        val tracker = MonotonicListenTracker { elapsed }
        val engine = RecommendationEngine()

        tracker.onTrackChanged(
            newTrackId = 7L,
            durationMs = 120_000L,
            isPlaying = true,
            isManual = true,
        )

        elapsed += 120_000L
        val firstCycle = tracker.onLoopCycleCompleted(isPlaying = true)
        assertNotNull(firstCycle)
        assertTrue(firstCycle!!.isReplayCycle)
        assertEquals(120_000L, firstCycle.listenedMs)
        assertEquals(
            RecommendationEngine.FeedbackKind.REPLAYED,
            engine.classifyPlaybackFeedback(
                listenedMs = firstCycle.listenedMs,
                durationMs = firstCycle.durationMs,
                isReplay = firstCycle.isReplayCycle,
            ),
        )

        // Next cycle starts fresh from 0
        elapsed += 10_000L
        val afterPartialSecondCycle = tracker.flushCurrent()!!
        assertFalse(afterPartialSecondCycle.isReplayCycle)
        assertEquals(10_000L, afterPartialSecondCycle.listenedMs)
        assertNull(tracker.currentTrackId)
    }
}
