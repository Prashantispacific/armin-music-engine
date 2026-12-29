package com.armin.music.ui.debug

import com.armin.music.data.db.PlayEventEntity
import com.armin.music.data.db.TrackEntity
import com.armin.music.engine.RecommendationEngine

data class DebugMetricsSnapshot(
    val earlySkipRate: Float = 0f,
    val completionRate: Float = 0f,
    val totalPlaybackEvents: Int = 0,
    val uniqueTracksPlayed7d: Int = 0,
    val analyzedBlissTracks: Int = 0,
    val totalAvailableTracks: Int = 0,
    val failedAnalysisTracks: Int = 0,
)

object DebugMetricsCalculator {
    private const val SEVEN_DAYS_MS = 7L * 86_400_000L

    fun compute(
        tracks: List<TrackEntity>,
        events: List<PlayEventEntity>,
        nowMs: Long = System.currentTimeMillis(),
    ): DebugMetricsSnapshot {
        val playbackEvents = events.filter {
            it.weight != RecommendationEngine.FeedbackKind.LIKED.weight
        }
        val totalPlayback = playbackEvents.size
        val earlySkips = playbackEvents.count {
            it.weight <= RecommendationEngine.FeedbackKind.EARLY_SKIP.weight + 0.01f
        }
        val completions = playbackEvents.count {
            it.completionRatio >= 0.80f
        }

        val sevenDaysAgo = nowMs - SEVEN_DAYS_MS
        val unique7d = events
            .asSequence()
            .filter { it.timestamp >= sevenDaysAgo }
            .map { it.trackId }
            .distinct()
            .count()

        val analyzed = tracks.count { it.featureVersion == TrackEntity.FEATURE_VERSION_BLISS }
        val failed = tracks.count { it.analysisStatus == TrackEntity.ANALYSIS_FAILED }

        return DebugMetricsSnapshot(
            earlySkipRate = if (totalPlayback > 0) earlySkips.toFloat() / totalPlayback else 0f,
            completionRate = if (totalPlayback > 0) completions.toFloat() / totalPlayback else 0f,
            totalPlaybackEvents = totalPlayback,
            uniqueTracksPlayed7d = unique7d,
            analyzedBlissTracks = analyzed,
            totalAvailableTracks = tracks.size,
            failedAnalysisTracks = failed,
        )
    }
}
