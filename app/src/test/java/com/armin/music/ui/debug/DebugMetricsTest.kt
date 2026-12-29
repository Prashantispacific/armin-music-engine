package com.armin.music.ui.debug

import com.armin.music.data.db.PlayEventEntity
import com.armin.music.data.db.TrackEntity
import com.armin.music.engine.RecommendationEngine
import org.junit.Assert.assertEquals
import org.junit.Test

class DebugMetricsTest {
    @Test
    fun `debug metrics compute early skip rate, completion rate, 7d unique tracks, and bliss analysis counts`() {
        val dayMs = 86_400_000L
        val now = 100L * dayMs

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
            ),
            PlayEventEntity(
                id = 2L,
                trackId = 2L,
                timestamp = now - 2 * dayMs,
                timeBucket = "EVENING",
                completionRatio = 0.05f,
                weight = RecommendationEngine.FeedbackKind.EARLY_SKIP.weight,
            ),
            // Explicit like should not distort completion/skip playback ratios
            PlayEventEntity(
                id = 3L,
                trackId = 1L,
                timestamp = now - 10 * dayMs,
                timeBucket = "MORNING",
                completionRatio = 1.0f,
                weight = RecommendationEngine.FeedbackKind.LIKED.weight,
            ),
        )

        val metrics = DebugMetricsCalculator.compute(tracks, events, nowMs = now)
        assertEquals(0.5f, metrics.earlySkipRate, 1e-5f)
        assertEquals(0.5f, metrics.completionRate, 1e-5f)
        assertEquals(2, metrics.uniqueTracksPlayed7d)
        assertEquals(1, metrics.analyzedBlissTracks)
        assertEquals(2, metrics.totalAvailableTracks)
        assertEquals(1, metrics.failedAnalysisTracks)
    }
}
