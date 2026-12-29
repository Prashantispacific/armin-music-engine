package com.armin.music.ui.debug

import com.armin.music.data.db.PlayEventEntity
import com.armin.music.data.db.TrackEntity
import com.armin.music.engine.HomeGreetingProvider
import com.armin.music.engine.RecommendationEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneOffset
import java.time.ZonedDateTime

class DebugMetricsTest {
    @Test
    fun `debug metrics compute early skip rate, completion rate, 7d unique tracks, and bliss analysis counts`() {
        val dayMs = 86_400_000L
        val now = 100L * dayMs + 12L * 3_600_000L

        val tracks = listOf(
            TrackEntity(
                id = 1L,
                uri = "u1",
                title = "T1",
                artist = "A1",
                album = "Al1",
                folder = "Music",
                durationMs = 180_000L,
                featureVersion = TrackEntity.FEATURE_VERSION_BLISS,
                analysisStatus = TrackEntity.ANALYSIS_OK,
            ),
            TrackEntity(
                id = 2L,
                uri = "u2",
                title = "T2",
                artist = "A2",
                album = "Al2",
                folder = "Music",
                durationMs = 180_000L,
                featureVersion = TrackEntity.FEATURE_VERSION_METADATA,
                analysisStatus = TrackEntity.ANALYSIS_FAILED,
                analysisAttempts = 2,
            ),
        )

        val events = listOf(
            PlayEventEntity(
                id = 1L,
                trackId = 1L,
                timestamp = now - dayMs,
                timeBucket = "EVENING",
                completionRatio = 0.90f,
                weight = RecommendationEngine.FeedbackKind.COMPLETED.weight,
                listenedMs = 162_000L,
            ),
            PlayEventEntity(
                id = 2L,
                trackId = 2L,
                timestamp = now - 2 * dayMs,
                timeBucket = "EVENING",
                completionRatio = 0.05f,
                weight = RecommendationEngine.FeedbackKind.EARLY_SKIP.weight,
                listenedMs = 9_000L,
            ),
            // Today's play event (legacy event with listenedMs = 0 falls back to ratio * durationMs)
            PlayEventEntity(
                id = 3L,
                trackId = 1L,
                timestamp = now - 1_000L,
                timeBucket = "EVENING",
                completionRatio = 0.50f,
                weight = RecommendationEngine.FeedbackKind.MID_SKIP.weight,
                listenedMs = 0L,
            ),
            // Explicit like should not distort completion/skip playback ratios or listening time
            PlayEventEntity(
                id = 4L,
                trackId = 1L,
                timestamp = now - 10 * dayMs,
                timeBucket = "MORNING",
                completionRatio = 1.0f,
                weight = RecommendationEngine.FeedbackKind.LIKED.weight,
                listenedMs = 0L,
            ),
        )

        val metrics = DebugMetricsCalculator.compute(tracks, events, nowMs = now, zoneId = ZoneOffset.UTC)
        assertEquals(1f / 3f, metrics.earlySkipRate, 1e-5f)
        assertEquals(1f / 3f, metrics.completionRate, 1e-5f)
        assertEquals(2, metrics.uniqueTracksPlayed7d)
        assertEquals(1, metrics.analyzedBlissTracks)
        assertEquals(2, metrics.totalAvailableTracks)
        assertEquals(1, metrics.failedAnalysisTracks)
        assertEquals(90_000L, metrics.dailyListenedMs)
        assertEquals(90_000L + 162_000L + 9_000L, metrics.weeklyListenedMs)
        assertEquals(7, metrics.dailyBreakdown.size)
        assertEquals("Today", metrics.dailyBreakdown.last().label)
        assertEquals("1m", DebugMetricsCalculator.formatDurationSummary(90_000L))
        assertEquals("1h 5m", DebugMetricsCalculator.formatDurationSummary(3_900_000L))
    }

    @Test
    fun `home greeting provider returns night owl style lines after midnight`() {
        val twoAmUtc = ZonedDateTime.of(2026, 12, 30, 2, 30, 0, 0, ZoneOffset.UTC)
            .toInstant()
            .toEpochMilli()
        val greeting = HomeGreetingProvider.greetingFor(twoAmUtc, ZoneOffset.UTC)
        assertTrue(greeting.isNotBlank())
    }
}
