package com.armin.music.data.backup

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TasteBackupCodecTest {
    @Test
    fun `encode and decode round-trips taste vectors, tracks, and transitions with special characters`() {
        val original = TasteBackupPayload(
            version = 1,
            exportedAt = 1_750_000_000_000L,
            tasteVectors = listOf(
                TasteVectorBackup(
                    key = "SESSION",
                    featureVersion = 2,
                    updatedAt = 1_750_000_000_123L,
                    vector = listOf(0.6f, -0.8f, 0.0f),
                ),
            ),
            tracks = listOf(
                TrackBackup(
                    uri = "content://media/external/audio/media/42",
                    title = "Track \"Quoted\"\nLine",
                    artist = "Artist \\ One",
                    durationMs = 215_000L,
                    isLiked = true,
                    playCount = 7,
                    skipCount = 1,
                    lastPlayedAt = 1_749_999_000_000L,
                ),
            ),
            transitions = listOf(
                TransitionBackup(
                    fromUri = "content://media/external/audio/media/42",
                    fromTitle = "Track \"Quoted\"\nLine",
                    fromArtist = "Artist \\ One",
                    fromDurationMs = 215_000L,
                    toUri = "content://media/external/audio/media/43",
                    toTitle = "Next Track",
                    toArtist = "Artist Two",
                    toDurationMs = 190_000L,
                    successCount = 4,
                    skipCount = 0,
                ),
            ),
            playEvents = listOf(
                PlayEventBackup(
                    trackUri = "content://media/external/audio/media/42",
                    trackTitle = "Track \"Quoted\"\nLine",
                    trackArtist = "Artist \\ One",
                    trackDurationMs = 215_000L,
                    timestamp = 1_749_999_500_000L,
                    timeBucket = "EVENING",
                    completionRatio = 0.92f,
                    weight = 3.0f,
                    listenedMs = 198_000L,
                ),
            ),
        )

        val encoded = TasteBackupCodec.encode(original)
        val decoded = TasteBackupCodec.decode(encoded)

        assertEquals(original.version, decoded.version)
        assertEquals(original.exportedAt, decoded.exportedAt)
        assertEquals(1, decoded.tasteVectors.size)
        assertEquals("SESSION", decoded.tasteVectors.first().key)
        assertEquals(2, decoded.tasteVectors.first().featureVersion)
        assertEquals(0.6f, decoded.tasteVectors.first().vector[0], 1e-5f)
        assertEquals(-0.8f, decoded.tasteVectors.first().vector[1], 1e-5f)
        assertEquals(1, decoded.tracks.size)
        assertEquals("Track \"Quoted\"\nLine", decoded.tracks.first().title)
        assertTrue(decoded.tracks.first().isLiked)
        assertEquals(7, decoded.tracks.first().playCount)
        assertEquals(1, decoded.transitions.size)
        assertEquals(4, decoded.transitions.first().successCount)
        assertEquals(1, decoded.playEvents.size)
        assertEquals("EVENING", decoded.playEvents.first().timeBucket)
        assertEquals(3.0f, decoded.playEvents.first().weight, 1e-5f)
        assertEquals(198_000L, decoded.playEvents.first().listenedMs)
    }

    @Test
    fun `decode remains backwards compatible when playEvents key is absent`() {
        val legacyJson = """{"version":1,"exportedAt":100,"tasteVectors":[],"tracks":[],"transitions":[]}"""
        val decoded = TasteBackupCodec.decode(legacyJson)
        assertEquals(1, decoded.version)
        assertTrue(decoded.playEvents.isEmpty())
    }
}
