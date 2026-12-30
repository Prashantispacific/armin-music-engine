package com.armin.music.data.audio

import com.armin.music.data.db.TrackEntity
import com.armin.music.engine.TrackMetadataNormalizer
import com.armin.music.engine.VectorMath
import kotlin.math.exp
import kotlin.math.ln

/**
 * Deterministic v1 fallback analyzer derived from normalized track metadata
 * (cleaned genre, parsed multi-artists, meaningful folder, album, duration).
 * Kept free of Android framework dependencies so it runs deterministically on JVM and device.
 */
class MetadataFallbackAnalyzer : AudioAnalyzer {
    override val featureVersion: Int = TrackEntity.FEATURE_VERSION_METADATA

    override suspend fun analyze(track: TrackEntity): AudioAnalysisResult {
        return AudioAnalysisResult(
            featureVersion = featureVersion,
            vector = computeVector(
                genre = track.genre,
                artist = track.artist,
                album = track.album,
                folder = track.folder,
                durationMs = track.durationMs,
            ),
        )
    }

    fun computeVector(
        genre: String?,
        artist: String,
        album: String,
        folder: String,
        durationMs: Long,
    ): FloatArray {
        val vec = FloatArray(VECTOR_DIMS)

        TrackMetadataNormalizer.cleanGenre(genre)?.let { cleanGenre ->
            addHashedTokens(vec, "genre", cleanGenre, weight = 2.0f)
        }
        val parsedArtists = TrackMetadataNormalizer.parseArtists(artist)
        if (parsedArtists.isNotEmpty()) {
            val perArtistWeight = 1.5f / parsedArtists.size.toFloat()
            for (token in parsedArtists) {
                addHashedTokens(vec, "artist", token, weight = perArtistWeight)
            }
        }
        if (TrackMetadataNormalizer.isMeaningfulFolder(folder)) {
            addHashedTokens(vec, "folder", folder, weight = 1.1f)
        }
        if (album.isNotBlank() &&
            !album.equals("Unknown Album", ignoreCase = true) &&
            !album.equals("Music", ignoreCase = true) &&
            !album.equals("YouTube", ignoreCase = true)
        ) {
            addHashedTokens(vec, "album", album, weight = 0.8f)
        }

        // Duration profile across 8 dimensions (indices 24..31)
        val minutes = (durationMs.coerceAtLeast(1_000L) / 60_000.0)
        val logMin = ln(minutes + 0.5)
        val centers = doubleArrayOf(0.8, 1.2, 1.5, 1.8, 2.1, 2.4, 2.8)
        for (i in centers.indices) {
            val diff = logMin - centers[i]
            vec[HASH_DIMS + i] = exp(-(diff * diff) / 0.18).toFloat() * 0.65f
        }
        vec[VECTOR_DIMS - 1] = ((logMin / 3.0).coerceIn(0.0, 1.5)).toFloat() * 0.5f

        return VectorMath.l2Normalize(vec)
    }

    private fun addHashedTokens(
        vec: FloatArray,
        namespace: String,
        rawText: String,
        weight: Float,
    ) {
        val normalized = rawText.lowercase().trim()
        if (normalized.isEmpty()) return

        // Whole phrase contribution
        projectToken(vec, "$namespace:$normalized", weight)

        // Individual token contribution
        val tokens = normalized.split(TOKEN_SPLIT_REGEX).filter { it.length >= 2 }
        val tokenWeight = weight / tokens.size.coerceAtLeast(1).toFloat()
        for (token in tokens) {
            projectToken(vec, "$namespace:tok:$token", tokenWeight)
        }
    }

    private fun projectToken(vec: FloatArray, key: String, weight: Float) {
        val hash = fnv1a32(key)
        val bucket = ((hash ushr 1) % HASH_DIMS)
        val sign = if ((hash and 1) == 0) 1.0f else -1.0f
        vec[bucket] += sign * weight
    }

    private fun fnv1a32(input: String): Int {
        var hash = 0x811c9dc5.toInt()
        for (ch in input) {
            hash = hash xor ch.code
            hash *= 0x01000193
        }
        return hash
    }

    companion object {
        const val HASH_DIMS = 24
        const val DURATION_DIMS = 8
        const val VECTOR_DIMS = HASH_DIMS + DURATION_DIMS
        private val TOKEN_SPLIT_REGEX = Regex("[\\s/_\\-.,&()]+")
    }
}
