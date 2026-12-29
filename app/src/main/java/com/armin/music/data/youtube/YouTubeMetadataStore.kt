package com.armin.music.data.youtube

import android.content.Context
import org.json.JSONObject
import java.io.File

data class PulledTrackMetadata(
    val title: String,
    val artist: String,
    val album: String,
    val durationMs: Long,
)

/**
 * Persists clean metadata & cached artwork path for YouTube-pulled audio files,
 * since Android MediaStore overwrites ContentValues with filename/<unknown> for raw M4A streams.
 */
class YouTubeMetadataStore(context: Context) {
    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val artworkDir = File(appContext.filesDir, ARTWORK_DIR_NAME).apply { mkdirs() }

    fun save(
        trackId: Long?,
        displayName: String,
        metadata: PulledTrackMetadata,
    ) {
        val json = JSONObject().apply {
            put("title", metadata.title)
            put("artist", metadata.artist)
            put("album", metadata.album)
            put("durationMs", metadata.durationMs)
        }.toString()

        prefs.edit().apply {
            if (trackId != null && trackId > 0L) {
                putString(keyById(trackId), json)
            }
            if (displayName.isNotBlank()) {
                putString(keyByName(displayName), json)
            }
        }.apply()
    }

    fun get(trackId: Long, displayName: String?): PulledTrackMetadata? {
        val raw = prefs.getString(keyById(trackId), null)
            ?: displayName?.takeIf { it.isNotBlank() }?.let { prefs.getString(keyByName(it), null) }
            ?: return null

        return runCatching {
            val obj = JSONObject(raw)
            PulledTrackMetadata(
                title = obj.optString("title", "").trim(),
                artist = obj.optString("artist", "").trim(),
                album = obj.optString("album", "").trim(),
                durationMs = obj.optLong("durationMs", 0L),
            )
        }.getOrNull()
    }

    fun artworkFile(trackId: Long): File = File(artworkDir, "$trackId.jpg")

    companion object {
        private const val PREFS_NAME = "armin_yt_metadata"
        private const val ARTWORK_DIR_NAME = "yt_art"

        private fun keyById(id: Long) = "id:$id"
        private fun keyByName(name: String) = "name:${name.trim().lowercase()}"

        /**
         * Fallback parser for files previously saved as `<title>_<artist> - Topic.m4a`
         * when MediaStore falls back to filename title and Unknown Artist.
         */
        fun parseLegacyArminFilename(rawTitle: String): Pair<String, String>? {
            val idx = rawTitle.lastIndexOf('_')
            if (idx <= 0 || idx >= rawTitle.lastIndex) return null
            val titlePart = rawTitle.substring(0, idx).trim()
            val artistPart = rawTitle.substring(idx + 1)
                .removeSuffix(" - Topic")
                .removeSuffix("- Topic")
                .trim()
            if (titlePart.isBlank() || artistPart.isBlank()) return null
            return titlePart to artistPart
        }
    }
}
