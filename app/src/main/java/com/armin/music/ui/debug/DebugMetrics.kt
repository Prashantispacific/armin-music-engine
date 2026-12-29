package com.armin.music.ui.debug

import com.armin.music.data.db.PlayEventEntity
import com.armin.music.data.db.TrackEntity
import com.armin.music.engine.RecommendationEngine
import java.time.Instant
import java.time.ZoneId
import java.time.format.TextStyle
import java.util.Locale

data class DailyListenStat(
    val label: String,
    val listenedMs: Long,
)

data class DebugMetricsSnapshot(
    val earlySkipRate: Float = 0f,
    val completionRate: Float = 0f,
    val totalPlaybackEvents: Int = 0,
    val uniqueTracksPlayed7d: Int = 0,
    val analyzedBlissTracks: Int = 0,
    val totalAvailableTracks: Int = 0,
    val failedAnalysisTracks: Int = 0,
    val dailyListenedMs: Long = 0L,
    val weeklyListenedMs: Long = 0L,
    val dailyBreakdown: List<DailyListenStat> = emptyList(),
)

object DebugMetricsCalculator {
    private const val SEVEN_DAYS_MS = 7L * 86_400_000L

    fun compute(
        tracks: List<TrackEntity>,
        events: List<PlayEventEntity>,
        nowMs: Long = System.currentTimeMillis(),
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): DebugMetricsSnapshot {
        val durationById = tracks.associate { it.id to it.durationMs }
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

        val today = Instant.ofEpochMilli(nowMs).atZone(zoneId).toLocalDate()
        val windowStartDate = today.minusDays(6)
        val totalsByDate = HashMap<java.time.LocalDate, Long>(8)

        for (event in playbackEvents) {
            val date = Instant.ofEpochMilli(event.timestamp).atZone(zoneId).toLocalDate()
            if (date.isBefore(windowStartDate) || date.isAfter(today)) continue
            val listened = if (event.listenedMs > 0L) {
                event.listenedMs
            } else {
                val trackDur = durationById[event.trackId] ?: 0L
                (event.completionRatio.coerceIn(0f, 1f) * trackDur.toFloat()).toLong()
            }
            totalsByDate[date] = (totalsByDate[date] ?: 0L) + listened.coerceAtLeast(0L)
        }

        val breakdown = (6L downTo 0L).map { daysBack ->
            val date = today.minusDays(daysBack)
            val label = if (daysBack == 0L) {
                "Today"
            } else {
                date.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.US)
            }
            DailyListenStat(
                label = label,
                listenedMs = totalsByDate[date] ?: 0L,
            )
        }

        val dailyMs = totalsByDate[today] ?: 0L
        val weeklyMs = breakdown.sumOf { it.listenedMs }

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
            dailyListenedMs = dailyMs,
            weeklyListenedMs = weeklyMs,
            dailyBreakdown = breakdown,
        )
    }

    fun formatDurationSummary(ms: Long): String {
        val totalMinutes = (ms / 60_000L).coerceAtLeast(0L)
        if (ms in 1L..59_999L) return "< 1m"
        val hours = totalMinutes / 60L
        val minutes = totalMinutes % 60L
        return if (hours > 0L) {
            if (minutes > 0L) "${hours}h ${minutes}m" else "${hours}h"
        } else {
            "${minutes}m"
        }
    }
}
