package com.armin.music.engine

import java.time.Instant
import java.time.ZoneId

/**
 * Generates Claude-inspired, understated, time-aware greetings for the Home header.
 */
object HomeGreetingProvider {
    fun greetingFor(
        epochMillis: Long,
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): String {
        val zoned = Instant.ofEpochMilli(epochMillis).atZone(zoneId)
        val hour = zoned.hour
        val daySeed = zoned.dayOfYear
        val pool = when (hour) {
            in 0..4 -> LATE_NIGHT_AFTER_MIDNIGHT
            in 5..7 -> EARLY_MORNING
            in 8..11 -> MORNING
            in 12..16 -> AFTERNOON
            in 17..21 -> EVENING
            else -> LATE_NIGHT_BEFORE_MIDNIGHT
        }
        val idx = ((daySeed + hour / 2) % pool.size + pool.size) % pool.size
        return pool[idx]
    }

    private val LATE_NIGHT_AFTER_MIDNIGHT = listOf(
        "Hello, night owl.",
        "Good evening, night owl.",
        "Late hours, good headphones.",
        "Still awake? Good taste.",
    )

    private val LATE_NIGHT_BEFORE_MIDNIGHT = listOf(
        "Hey night owl.",
        "Winding down, or just getting started?",
        "Quiet hours, clean sound.",
    )

    private val EARLY_MORNING = listOf(
        "Up with the sun?",
        "Early bird — cue the first track.",
        "Quiet morning. Ready to spin?",
    )

    private val MORNING = listOf(
        "Morning. What's the first track?",
        "Coffee's ready. So is the queue.",
        "Good morning — what's the mood?",
    )

    private val AFTERNOON = listOf(
        "Midday groove, zero noise.",
        "Afternoon focus, dialed in.",
        "Halfway through — keep it flowing.",
    )

    private val EVENING = listOf(
        "Clocking out? Let it spin.",
        "Golden hour — cue something warm.",
        "Good evening. Ready to unwind?",
    )
}
