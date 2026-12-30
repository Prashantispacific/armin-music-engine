package com.armin.music.data.backup

import com.armin.music.data.db.TasteVectorEntity
import com.armin.music.data.db.TrackEntity
import com.armin.music.engine.VectorMath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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

    @Test
    fun `backup resolver prefers available played duplicate, tolerates slight duration drift, and guards newer taste vectors`() {
        val unavailOld = TrackEntity(
            id = 1L,
            uri = "content://media/old/1",
            title = "Aye Dil Mujhe Aisi Jagah",
            artist = "Shemaroo Filmi Gaane",
            album = "Music",
            folder = "Music",
            durationMs = 208_896L,
            isAvailable = false,
            playCount = 9,
        )
        val availPlayed = TrackEntity(
            id = 10L,
            uri = "content://media/new/10",
            title = "Aye Dil Mujhe Aisi Jagah",
            artist = "Shemaroo Filmi Gaane",
            album = "Music",
            folder = "Music",
            durationMs = 208_896L,
            isAvailable = true,
            playCount = 5,
            featureVec = VectorMath.toByteArray(FloatArray(23) { 0.2f }),
            featureVersion = TrackEntity.FEATURE_VERSION_BLISS,
        )
        val availDuplicateZeroPlays = TrackEntity(
            id = 20L,
            uri = "content://media/new/20",
            title = "Aye Dil Mujhe Aisi Jagah",
            artist = "Shemaroo Filmi Gaane",
            album = "Music",
            folder = "Music",
            durationMs = 208_896L,
            isAvailable = true,
            playCount = 0,
        )

        val index = TasteBackupResolver.indexTracks(listOf(unavailOld, availPlayed, availDuplicateZeroPlays))

        // Unmatched URI resolves to primary available track with higher playCount (#10), NOT unplayed twin (#20)
        val resolvedExact = index.resolve(
            uri = "content://other/999",
            title = "Aye Dil Mujhe Aisi Jagah",
            artist = "Shemaroo Filmi Gaane",
            durationMs = 208_896L,
        )
        assertEquals(10L, resolvedExact?.id)

        // Fuzzy match tolerates "(Official Video)" tag and ±1.2s muxer duration variance
        val resolvedFuzzy = index.resolve(
            uri = "content://other/999",
            title = "Aye Dil Mujhe Aisi Jagah (Official Video)",
            artist = "Shemaroo Filmi Gaane",
            durationMs = 210_000L,
        )
        assertEquals(10L, resolvedFuzzy?.id)

        // Guard prevents older or wrong-dimension vectors from overwriting newer v2 vector
        val existingV2 = TasteVectorEntity(
            key = "SESSION",
            vector = VectorMath.toByteArray(FloatArray(23) { 0.2f }),
            featureVersion = 2,
            updatedAt = 2_000L,
        )
        val olderV2 = TasteVectorBackup("SESSION", featureVersion = 2, updatedAt = 1_000L, vector = List(23) { 0.5f })
        val newerV2WrongDim = TasteVectorBackup("SESSION", featureVersion = 2, updatedAt = 3_000L, vector = List(32) { 0.5f })
        val newerV2Valid = TasteVectorBackup("SESSION", featureVersion = 2, updatedAt = 3_000L, vector = List(23) { 0.5f })
        val downgradeV1 = TasteVectorBackup("SESSION", featureVersion = 1, updatedAt = 5_000L, vector = List(32) { 0.5f })

        val expectedDim = index.expectedDimsByVersion[2]
        assertFalse(TasteBackupResolver.shouldAcceptVector(olderV2, existingV2, expectedDim))
        assertFalse(TasteBackupResolver.shouldAcceptVector(newerV2WrongDim, existingV2, expectedDim))
        assertFalse(TasteBackupResolver.shouldAcceptVector(downgradeV1, existingV2, expectedDim))
        assertTrue(TasteBackupResolver.shouldAcceptVector(newerV2Valid, existingV2, expectedDim))
    }
}
