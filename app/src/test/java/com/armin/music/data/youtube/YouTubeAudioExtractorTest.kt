package com.armin.music.data.youtube

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class YouTubeAudioExtractorTest {
    @Test
    fun `extractUrl parses clean link from YouTube share text and playlists`() {
        assertEquals(
            "https://youtu.be/dQw4w9WgXcQ?si=test123",
            YouTubeAudioExtractor.extractUrl("Check out this track https://youtu.be/dQw4w9WgXcQ?si=test123"),
        )
        assertEquals(
            "https://music.youtube.com/watch?v=abc123&feature=share",
            YouTubeAudioExtractor.extractUrl("Artist - Song\nhttps://music.youtube.com/watch?v=abc123&feature=share."),
        )
        assertEquals(
            "https://youtube.com/playlist?list=PL123456",
            YouTubeAudioExtractor.extractUrl("https://youtube.com/playlist?list=PL123456"),
        )
        assertNull(YouTubeAudioExtractor.extractUrl("just plain text with no link"))
        assertNull(YouTubeAudioExtractor.extractUrl(""))
    }

    @Test
    fun `sanitizeFilename strips reserved path characters`() {
        assertEquals(
            "Song_ Title_Artist",
            YouTubeAudioExtractor.sanitizeFilename("Song: Title/Artist"),
        )
    }

    @Test
    fun `resolveCleanTitleAndArtist strips Topic suffix and parses Artist - Title`() {
        assertEquals(
            "Sahiba" to "Aditya Rikhari",
            YouTubeAudioExtractor.resolveCleanTitleAndArtist("Sahiba", "Aditya Rikhari - Topic"),
        )
        assertEquals(
            "Starboy" to "The Weeknd",
            YouTubeAudioExtractor.resolveCleanTitleAndArtist("The Weeknd - Starboy", "TheWeekndVEVO"),
        )
        assertEquals(
            "Sahiba" to "Aditya Rikhari",
            YouTubeMetadataStore.parseLegacyArminFilename("Sahiba_Aditya Rikhari - Topic"),
        )
    }
}
