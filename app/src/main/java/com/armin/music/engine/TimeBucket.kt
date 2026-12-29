package com.armin.music.engine

import java.time.Instant
import java.time.ZoneId

enum class TimeBucket(val displayName: String) {
    MORNING("Morning"),
    AFTERNOON("Afternoon"),
    EVENING("Evening"),
    LATE_NIGHT("Late Night"),
    ;

    val tasteKey: String
        get() = name

    companion object {
        fun fromHour(hourOfDay: Int): TimeBucket {
            val hour = ((hourOfDay % 24) + 24) % 24
            return when (hour) {
                in 5..11 -> MORNING
                in 12..16 -> AFTERNOON
                in 17..21 -> EVENING
                else -> LATE_NIGHT
            }
        }

        fun fromTimestamp(
            epochMillis: Long,
            zoneId: ZoneId = ZoneId.systemDefault(),
        ): TimeBucket {
            val hour = Instant.ofEpochMilli(epochMillis).atZone(zoneId).hour
            return fromHour(hour)
        }
    }
}
