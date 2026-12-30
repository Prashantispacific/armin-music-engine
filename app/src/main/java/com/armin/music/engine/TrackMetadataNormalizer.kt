package com.armin.music.engine

/**
 * Shared pure-Kotlin metadata normalization utilities used across the recommender,
 * metadata fallback analyzer, and taste-backup matching.
 */
object TrackMetadataNormalizer {
    private val NOISY_GENRES = setOf(
        "music",
        "people & blogs",
        "autos & vehicles",
        "entertainment",
        "film & animation",
        "gaming",
        "comedy",
        "news & politics",
        "howto & style",
        "education",
        "science & technology",
        "sports",
        "travel & events",
        "nonprofits & activism",
        "pets & animals",
        "video",
        "youtube",
        "unknown",
        "<unknown>",
        "other",
        "misc",
        "audio",
    )

    private val GENERIC_FOLDERS = setOf(
        "music",
        "music/armin",
        "armin",
        "download",
        "downloads",
        "audio",
        "sdcard",
        "internal storage",
        "media",
    )

    private val UNKNOWN_ARTISTS = setOf(
        "unknown",
        "unknown artist",
        "<unknown>",
        "various artists",
        "va",
        "n/a",
        "none",
    )

    private val FEAT_SPLIT_REGEX = Regex("""\b(?:featuring|feat|ft|vs|with)\.?(?=\s|$)""", RegexOption.IGNORE_CASE)
    private val COLLAB_X_REGEX = Regex("""\s+[xX×]\s+""")
    private val ARTIST_SEP_REGEX = Regex("""[,&/|;+]+""")
    private val MULTISPACE_REGEX = Regex("""\s+""")
    private val BRACKET_NOISE_REGEX = Regex(
        """[\[(][^)\]]*(?:official|video|audio|lyric|lyrical|visuali[sz]er|studio\s+version|hd|4k|hq|revival|classic|prod\.?)[^)\]]*[\])]""",
        RegexOption.IGNORE_CASE,
    )
    private val TRAILING_TAG_REGEX = Regex(
        """\s*[-–|]\s*(?:official\s+(?:music\s+)?(?:video|audio|visuali[sz]er|lyrical?\s+video)|lyrical?\s+video|audio)\s*$""",
        RegexOption.IGNORE_CASE,
    )

    fun cleanGenre(rawGenre: String?): String? {
        val cleaned = rawGenre?.trim()?.replace(MULTISPACE_REGEX, " ") ?: return null
        if (cleaned.isEmpty() || cleaned.lowercase() in NOISY_GENRES) {
            return null
        }
        return cleaned
    }

    fun isMeaningfulFolder(rawFolder: String): Boolean {
        val normalized = rawFolder.trim().trim('/').replace('\\', '/').lowercase()
        return normalized.isNotEmpty() && normalized !in GENERIC_FOLDERS
    }

    fun parseArtists(rawArtist: String): Set<String> {
        val base = rawArtist
            .trim()
            .removeSuffix(" - Topic")
            .removeSuffix("- Topic")
        if (base.isEmpty()) return emptySet()

        val expanded = base
            .replace(FEAT_SPLIT_REGEX, ",")
            .replace(COLLAB_X_REGEX, ",")

        val tokens = ARTIST_SEP_REGEX
            .split(expanded)
            .map { it.trim().lowercase().replace(MULTISPACE_REGEX, " ") }
            .filter { token ->
                token.length >= 2 && token !in UNKNOWN_ARTISTS
            }
            .toSet()

        if (tokens.isEmpty()) {
            val whole = base.lowercase().replace(MULTISPACE_REGEX, " ")
            return if (whole.length >= 2 && whole !in UNKNOWN_ARTISTS) setOf(whole) else emptySet()
        }
        return tokens
    }

    fun canonicalTitle(rawTitle: String): String {
        val stripped = rawTitle
            .replace(BRACKET_NOISE_REGEX, " ")
            .replace(TRAILING_TAG_REGEX, " ")
            .lowercase()
            .replace(MULTISPACE_REGEX, " ")
            .trim()
        return stripped.ifEmpty { rawTitle.trim().lowercase().replace(MULTISPACE_REGEX, " ") }
    }

    fun durationBucket(durationMs: Long): Long {
        return (durationMs.coerceAtLeast(0L) + 1_000L) / 2_000L
    }
}
