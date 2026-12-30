package com.armin.music.data.backup

/**
 * Pure-Kotlin JSON codec for [TasteBackupPayload] without external dependencies or Android stubs.
 */
data class TasteBackupPayload(
    val version: Int = 1,
    val exportedAt: Long,
    val tasteVectors: List<TasteVectorBackup>,
    val tracks: List<TrackBackup>,
    val transitions: List<TransitionBackup>,
    val playEvents: List<PlayEventBackup> = emptyList(),
)

data class PlayEventBackup(
    val trackUri: String,
    val trackTitle: String,
    val trackArtist: String,
    val trackDurationMs: Long,
    val timestamp: Long,
    val timeBucket: String,
    val completionRatio: Float,
    val weight: Float,
    val listenedMs: Long = 0L,
)

data class TasteVectorBackup(
    val key: String,
    val featureVersion: Int,
    val updatedAt: Long,
    val vector: List<Float>,
)

data class TrackBackup(
    val uri: String,
    val title: String,
    val artist: String,
    val durationMs: Long,
    val isLiked: Boolean,
    val playCount: Int,
    val skipCount: Int,
    val lastPlayedAt: Long,
)

data class TransitionBackup(
    val fromUri: String,
    val fromTitle: String,
    val fromArtist: String,
    val fromDurationMs: Long,
    val toUri: String,
    val toTitle: String,
    val toArtist: String,
    val toDurationMs: Long,
    val successCount: Int,
    val skipCount: Int,
)

object TasteBackupCodec {
    fun encode(payload: TasteBackupPayload): String {
        val sb = StringBuilder(4096)
        sb.append("{\n")
        sb.append("  \"version\": ").append(payload.version).append(",\n")
        sb.append("  \"exportedAt\": ").append(payload.exportedAt).append(",\n")

        sb.append("  \"tasteVectors\": [\n")
        payload.tasteVectors.forEachIndexed { idx, tv ->
            sb.append("    {\n")
            sb.append("      \"key\": ").append(quote(tv.key)).append(",\n")
            sb.append("      \"featureVersion\": ").append(tv.featureVersion).append(",\n")
            sb.append("      \"updatedAt\": ").append(tv.updatedAt).append(",\n")
            sb.append("      \"vector\": [")
            tv.vector.forEachIndexed { vi, f ->
                if (vi > 0) sb.append(", ")
                sb.append(if (f.isFinite()) f.toString() else "0.0")
            }
            sb.append("]\n")
            sb.append("    }").append(if (idx < payload.tasteVectors.lastIndex) "," else "").append("\n")
        }
        sb.append("  ],\n")

        sb.append("  \"tracks\": [\n")
        payload.tracks.forEachIndexed { idx, tr ->
            sb.append("    {\n")
            sb.append("      \"uri\": ").append(quote(tr.uri)).append(",\n")
            sb.append("      \"title\": ").append(quote(tr.title)).append(",\n")
            sb.append("      \"artist\": ").append(quote(tr.artist)).append(",\n")
            sb.append("      \"durationMs\": ").append(tr.durationMs).append(",\n")
            sb.append("      \"isLiked\": ").append(tr.isLiked).append(",\n")
            sb.append("      \"playCount\": ").append(tr.playCount).append(",\n")
            sb.append("      \"skipCount\": ").append(tr.skipCount).append(",\n")
            sb.append("      \"lastPlayedAt\": ").append(tr.lastPlayedAt).append("\n")
            sb.append("    }").append(if (idx < payload.tracks.lastIndex) "," else "").append("\n")
        }
        sb.append("  ],\n")

        sb.append("  \"transitions\": [\n")
        payload.transitions.forEachIndexed { idx, tr ->
            sb.append("    {\n")
            sb.append("      \"fromUri\": ").append(quote(tr.fromUri)).append(",\n")
            sb.append("      \"fromTitle\": ").append(quote(tr.fromTitle)).append(",\n")
            sb.append("      \"fromArtist\": ").append(quote(tr.fromArtist)).append(",\n")
            sb.append("      \"fromDurationMs\": ").append(tr.fromDurationMs).append(",\n")
            sb.append("      \"toUri\": ").append(quote(tr.toUri)).append(",\n")
            sb.append("      \"toTitle\": ").append(quote(tr.toTitle)).append(",\n")
            sb.append("      \"toArtist\": ").append(quote(tr.toArtist)).append(",\n")
            sb.append("      \"toDurationMs\": ").append(tr.toDurationMs).append(",\n")
            sb.append("      \"successCount\": ").append(tr.successCount).append(",\n")
            sb.append("      \"skipCount\": ").append(tr.skipCount).append("\n")
            sb.append("    }").append(if (idx < payload.transitions.lastIndex) "," else "").append("\n")
        }
        sb.append("  ],\n")

        sb.append("  \"playEvents\": [\n")
        payload.playEvents.forEachIndexed { idx, ev ->
            sb.append("    {\n")
            sb.append("      \"trackUri\": ").append(quote(ev.trackUri)).append(",\n")
            sb.append("      \"trackTitle\": ").append(quote(ev.trackTitle)).append(",\n")
            sb.append("      \"trackArtist\": ").append(quote(ev.trackArtist)).append(",\n")
            sb.append("      \"trackDurationMs\": ").append(ev.trackDurationMs).append(",\n")
            sb.append("      \"timestamp\": ").append(ev.timestamp).append(",\n")
            sb.append("      \"timeBucket\": ").append(quote(ev.timeBucket)).append(",\n")
            sb.append("      \"completionRatio\": ").append(if (ev.completionRatio.isFinite()) ev.completionRatio else 0f).append(",\n")
            sb.append("      \"weight\": ").append(if (ev.weight.isFinite()) ev.weight else 0f).append(",\n")
            sb.append("      \"listenedMs\": ").append(ev.listenedMs).append("\n")
            sb.append("    }").append(if (idx < payload.playEvents.lastIndex) "," else "").append("\n")
        }
        sb.append("  ]\n")
        sb.append("}\n")
        return sb.toString()
    }

    @Suppress("UNCHECKED_CAST")
    internal fun parseJsonObject(json: String): Map<String, Any?> {
        return JsonParser(json).parseValue() as? Map<String, Any?>
            ?: throw IllegalArgumentException("Expected JSON object")
    }

    internal fun quoteJson(value: String): String {
        val sb = StringBuilder(value.length + 4)
        sb.append('"')
        for (ch in value) {
            when (ch) {
                '"' -> sb.append("\\\"")
                '\\' -> sb.append("\\\\")
                '\b' -> sb.append("\\b")
                '\u000C' -> sb.append("\\f")
                '\n' -> sb.append("\\n")
                '\r' -> sb.append("\\r")
                '\t' -> sb.append("\\t")
                else -> if (ch.code < 0x20) {
                    sb.append(String.format("\\u%04x", ch.code))
                } else {
                    sb.append(ch)
                }
            }
        }
        sb.append('"')
        return sb.toString()
    }

    @Suppress("UNCHECKED_CAST")
    fun decode(json: String): TasteBackupPayload {
        val root = parseJsonObject(json)

        val version = (root["version"] as? Number)?.toInt() ?: 1
        val exportedAt = (root["exportedAt"] as? Number)?.toLong() ?: 0L

        val rawTasteVectors = root["tasteVectors"] as? List<Any?> ?: emptyList()
        val tasteVectors = rawTasteVectors.mapNotNull { item ->
            val obj = item as? Map<String, Any?> ?: return@mapNotNull null
            val key = obj["key"] as? String ?: return@mapNotNull null
            val featureVersion = (obj["featureVersion"] as? Number)?.toInt() ?: return@mapNotNull null
            val updatedAt = (obj["updatedAt"] as? Number)?.toLong() ?: 0L
            val vec = (obj["vector"] as? List<Any?>).orEmpty().mapNotNull { (it as? Number)?.toFloat() }
            if (vec.isEmpty()) return@mapNotNull null
            TasteVectorBackup(
                key = key,
                featureVersion = featureVersion,
                updatedAt = updatedAt,
                vector = vec,
            )
        }

        val rawTracks = root["tracks"] as? List<Any?> ?: emptyList()
        val tracks = rawTracks.mapNotNull { item ->
            val obj = item as? Map<String, Any?> ?: return@mapNotNull null
            val uri = obj["uri"] as? String ?: ""
            val title = obj["title"] as? String ?: return@mapNotNull null
            val artist = obj["artist"] as? String ?: ""
            val durationMs = (obj["durationMs"] as? Number)?.toLong() ?: 0L
            val isLiked = obj["isLiked"] as? Boolean ?: false
            val playCount = (obj["playCount"] as? Number)?.toInt() ?: 0
            val skipCount = (obj["skipCount"] as? Number)?.toInt() ?: 0
            val lastPlayedAt = (obj["lastPlayedAt"] as? Number)?.toLong() ?: 0L
            TrackBackup(
                uri = uri,
                title = title,
                artist = artist,
                durationMs = durationMs,
                isLiked = isLiked,
                playCount = playCount,
                skipCount = skipCount,
                lastPlayedAt = lastPlayedAt,
            )
        }

        val rawTransitions = root["transitions"] as? List<Any?> ?: emptyList()
        val transitions = rawTransitions.mapNotNull { item ->
            val obj = item as? Map<String, Any?> ?: return@mapNotNull null
            val fromUri = obj["fromUri"] as? String ?: ""
            val fromTitle = obj["fromTitle"] as? String ?: return@mapNotNull null
            val fromArtist = obj["fromArtist"] as? String ?: ""
            val fromDurationMs = (obj["fromDurationMs"] as? Number)?.toLong() ?: 0L
            val toUri = obj["toUri"] as? String ?: ""
            val toTitle = obj["toTitle"] as? String ?: return@mapNotNull null
            val toArtist = obj["toArtist"] as? String ?: ""
            val toDurationMs = (obj["toDurationMs"] as? Number)?.toLong() ?: 0L
            val successCount = (obj["successCount"] as? Number)?.toInt() ?: 0
            val skipCount = (obj["skipCount"] as? Number)?.toInt() ?: 0
            TransitionBackup(
                fromUri = fromUri,
                fromTitle = fromTitle,
                fromArtist = fromArtist,
                fromDurationMs = fromDurationMs,
                toUri = toUri,
                toTitle = toTitle,
                toArtist = toArtist,
                toDurationMs = toDurationMs,
                successCount = successCount,
                skipCount = skipCount,
            )
        }

        val rawPlayEvents = root["playEvents"] as? List<Any?> ?: emptyList()
        val playEvents = rawPlayEvents.mapNotNull { item ->
            val obj = item as? Map<String, Any?> ?: return@mapNotNull null
            val trackUri = obj["trackUri"] as? String ?: ""
            val trackTitle = obj["trackTitle"] as? String ?: return@mapNotNull null
            val trackArtist = obj["trackArtist"] as? String ?: ""
            val trackDurationMs = (obj["trackDurationMs"] as? Number)?.toLong() ?: 0L
            val timestamp = (obj["timestamp"] as? Number)?.toLong() ?: return@mapNotNull null
            val timeBucket = obj["timeBucket"] as? String ?: return@mapNotNull null
            val completionRatio = (obj["completionRatio"] as? Number)?.toFloat() ?: 0f
            val weight = (obj["weight"] as? Number)?.toFloat() ?: return@mapNotNull null
            val listenedMs = (obj["listenedMs"] as? Number)?.toLong() ?: 0L
            PlayEventBackup(
                trackUri = trackUri,
                trackTitle = trackTitle,
                trackArtist = trackArtist,
                trackDurationMs = trackDurationMs,
                timestamp = timestamp,
                timeBucket = timeBucket,
                completionRatio = completionRatio,
                weight = weight,
                listenedMs = listenedMs,
            )
        }

        return TasteBackupPayload(
            version = version,
            exportedAt = exportedAt,
            tasteVectors = tasteVectors,
            tracks = tracks,
            transitions = transitions,
            playEvents = playEvents,
        )
    }

    private fun quote(value: String): String = quoteJson(value)

    private class JsonParser(private val src: String) {
        private var pos = 0

        fun parseValue(): Any? {
            skipWhitespace()
            if (pos >= src.length) throw IllegalArgumentException("Unexpected end of JSON")
            return when (src[pos]) {
                '{' -> parseObject()
                '[' -> parseArray()
                '"' -> parseString()
                't', 'f' -> parseBoolean()
                'n' -> parseNull()
                '-', in '0'..'9' -> parseNumber()
                else -> throw IllegalArgumentException("Unexpected char '${src[pos]}' at $pos")
            }
        }

        private fun parseObject(): Map<String, Any?> {
            expect('{')
            skipWhitespace()
            val map = LinkedHashMap<String, Any?>()
            if (peek('}')) {
                pos++
                return map
            }
            while (true) {
                skipWhitespace()
                val key = parseString()
                skipWhitespace()
                expect(':')
                val value = parseValue()
                map[key] = value
                skipWhitespace()
                if (peek('}')) {
                    pos++
                    return map
                }
                expect(',')
            }
        }

        private fun parseArray(): List<Any?> {
            expect('[')
            skipWhitespace()
            val list = ArrayList<Any?>()
            if (peek(']')) {
                pos++
                return list
            }
            while (true) {
                list.add(parseValue())
                skipWhitespace()
                if (peek(']')) {
                    pos++
                    return list
                }
                expect(',')
            }
        }

        private fun parseString(): String {
            expect('"')
            val sb = StringBuilder()
            while (pos < src.length) {
                val ch = src[pos++]
                when (ch) {
                    '"' -> return sb.toString()
                    '\\' -> {
                        if (pos >= src.length) throw IllegalArgumentException("Unterminated escape")
                        when (val esc = src[pos++]) {
                            '"', '\\', '/' -> sb.append(esc)
                            'b' -> sb.append('\b')
                            'f' -> sb.append('\u000C')
                            'n' -> sb.append('\n')
                            'r' -> sb.append('\r')
                            't' -> sb.append('\t')
                            'u' -> {
                                val hex = src.substring(pos, (pos + 4).coerceAtMost(src.length))
                                if (hex.length != 4) throw IllegalArgumentException("Invalid unicode escape")
                                sb.append(hex.toInt(16).toChar())
                                pos += 4
                            }
                            else -> throw IllegalArgumentException("Invalid escape \\$esc")
                        }
                    }
                    else -> sb.append(ch)
                }
            }
            throw IllegalArgumentException("Unterminated JSON string")
        }

        private fun parseBoolean(): Boolean {
            return if (src.startsWith("true", pos)) {
                pos += 4
                true
            } else if (src.startsWith("false", pos)) {
                pos += 5
                false
            } else {
                throw IllegalArgumentException("Invalid boolean at $pos")
            }
        }

        private fun parseNull(): Any? {
            if (src.startsWith("null", pos)) {
                pos += 4
                return null
            }
            throw IllegalArgumentException("Invalid null at $pos")
        }

        private fun parseNumber(): Number {
            val start = pos
            while (pos < src.length && src[pos] in "-+0123456789.eE") {
                pos++
            }
            val token = src.substring(start, pos)
            return try {
                if (token.contains('.') || token.contains('e') || token.contains('E')) {
                    token.toDouble()
                } else {
                    token.toLong()
                }
            } catch (e: NumberFormatException) {
                throw IllegalArgumentException("Invalid number '$token' at $start", e)
            }
        }

        private fun skipWhitespace() {
            while (pos < src.length && src[pos].isWhitespace()) {
                pos++
            }
        }

        private fun peek(expected: Char): Boolean = pos < src.length && src[pos] == expected

        private fun expect(expected: Char) {
            if (pos >= src.length || src[pos] != expected) {
                throw IllegalArgumentException("Expected '$expected' at $pos")
            }
            pos++
        }
    }
}
