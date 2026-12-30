package com.armin.music.data.backup

import android.content.Context
import android.net.Uri
import androidx.room.withTransaction
import com.armin.music.data.db.ArminDatabase
import com.armin.music.data.db.PlayEventEntity
import com.armin.music.data.db.TasteVectorEntity
import com.armin.music.data.db.TrackEntity
import com.armin.music.data.db.TransitionEntity
import com.armin.music.engine.RecommendationEngine
import com.armin.music.engine.RecommenderRepository
import com.armin.music.engine.TrackMetadataNormalizer
import com.armin.music.engine.VectorMath
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.abs

data class BackupExportSummary(
    val tracksExported: Int,
    val transitionsExported: Int,
    val tasteVectorsExported: Int,
)

data class BackupImportSummary(
    val matchedTracks: Int,
    val restoredTransitions: Int,
    val restoredTasteVectors: Int,
)

class TasteBackupManager(
    private val context: Context,
    private val database: ArminDatabase,
) {
    suspend fun exportToUri(uri: Uri): BackupExportSummary = withContext(Dispatchers.IO) {
        val payload = buildPayload()
        val json = TasteBackupCodec.encode(payload)
        val outputStream = try {
            context.contentResolver.openOutputStream(uri, "wt")
        } catch (_: IllegalArgumentException) {
            context.contentResolver.openOutputStream(uri)
        } catch (_: UnsupportedOperationException) {
            context.contentResolver.openOutputStream(uri)
        }
        outputStream?.use { stream ->
            stream.bufferedWriter(Charsets.UTF_8).use { writer ->
                writer.write(json)
            }
        } ?: throw IllegalStateException("Unable to open destination file for backup")

        BackupExportSummary(
            tracksExported = payload.tracks.size,
            transitionsExported = payload.transitions.size,
            tasteVectorsExported = payload.tasteVectors.size,
        )
    }

    suspend fun importFromUri(uri: Uri): BackupImportSummary = withContext(Dispatchers.IO) {
        val json = context.contentResolver.openInputStream(uri)?.use { stream ->
            stream.bufferedReader(Charsets.UTF_8).readText()
        } ?: throw IllegalStateException("Unable to read selected backup file")

        val payload = TasteBackupCodec.decode(json)
        applyPayload(payload)
    }

    internal suspend fun buildPayload(nowMs: Long = System.currentTimeMillis()): TasteBackupPayload {
        val tracks = database.trackDao().getAllTracks()
        val trackById = tracks.associateBy { it.id }
        val tasteVectors = database.tasteVectorDao()
            .getAll()
            .filter { it.key in VALID_TASTE_KEYS }
        val transitions = database.transitionDao().getAll()
        val recentEvents = database.playEventDao().getEventsSince(
            nowMs - RecommendationEngine.NINETY_DAYS_MS,
        )

        val trackBackups = tracks.filter {
            it.isLiked || it.playCount > 0 || it.skipCount > 0 || it.lastPlayedAt > 0L
        }.map {
            TrackBackup(
                uri = it.uri,
                title = it.title,
                artist = it.artist,
                durationMs = it.durationMs,
                isLiked = it.isLiked,
                playCount = it.playCount,
                skipCount = it.skipCount,
                lastPlayedAt = it.lastPlayedAt,
            )
        }

        val transitionBackups = transitions.mapNotNull { tr ->
            val from = trackById[tr.fromTrackId] ?: return@mapNotNull null
            val to = trackById[tr.toTrackId] ?: return@mapNotNull null
            TransitionBackup(
                fromUri = from.uri,
                fromTitle = from.title,
                fromArtist = from.artist,
                fromDurationMs = from.durationMs,
                toUri = to.uri,
                toTitle = to.title,
                toArtist = to.artist,
                toDurationMs = to.durationMs,
                successCount = tr.successCount,
                skipCount = tr.skipCount,
            )
        }

        val vectorBackups = tasteVectors.mapNotNull { tv ->
            val floats = VectorMath.toFloatArray(tv.vector) ?: return@mapNotNull null
            TasteVectorBackup(
                key = tv.key,
                featureVersion = tv.featureVersion,
                updatedAt = tv.updatedAt,
                vector = floats.toList(),
            )
        }

        val eventBackups = recentEvents.mapNotNull { ev ->
            val track = trackById[ev.trackId] ?: return@mapNotNull null
            PlayEventBackup(
                trackUri = track.uri,
                trackTitle = track.title,
                trackArtist = track.artist,
                trackDurationMs = track.durationMs,
                timestamp = ev.timestamp,
                timeBucket = ev.timeBucket,
                completionRatio = ev.completionRatio,
                weight = ev.weight,
                listenedMs = ev.listenedMs,
            )
        }

        return TasteBackupPayload(
            version = 1,
            exportedAt = nowMs,
            tasteVectors = vectorBackups,
            tracks = trackBackups,
            transitions = transitionBackups,
            playEvents = eventBackups,
        )
    }

    internal suspend fun applyPayload(payload: TasteBackupPayload): BackupImportSummary {
        val localTracks = database.trackDao().getAllTracks()
        val index = TasteBackupResolver.indexTracks(localTracks)

        var matchedTracks = 0
        var restoredTransitions = 0
        var restoredTasteVectors = 0

        val existingEventKeys = database.playEventDao()
            .getEventsSince(0L)
            .mapTo(HashSet()) { Triple(it.trackId, it.timestamp, it.weight) }

        database.withTransaction {
            for (tb in payload.tracks) {
                val match = index.resolve(tb.uri, tb.title, tb.artist, tb.durationMs) ?: continue
                database.trackDao().restoreTrackStats(
                    trackId = match.id,
                    isLiked = tb.isLiked || match.isLiked,
                    playCount = tb.playCount,
                    skipCount = tb.skipCount,
                    lastPlayedAt = tb.lastPlayedAt,
                )
                matchedTracks++
            }

            for (tr in payload.transitions) {
                val from = index.resolve(tr.fromUri, tr.fromTitle, tr.fromArtist, tr.fromDurationMs) ?: continue
                val to = index.resolve(tr.toUri, tr.toTitle, tr.toArtist, tr.toDurationMs) ?: continue
                val existing = database.transitionDao().getTransition(from.id, to.id)
                database.transitionDao().upsert(
                    TransitionEntity(
                        fromTrackId = from.id,
                        toTrackId = to.id,
                        successCount = maxOf(existing?.successCount ?: 0, tr.successCount),
                        skipCount = maxOf(existing?.skipCount ?: 0, tr.skipCount),
                    ),
                )
                restoredTransitions++
            }

            for (tv in payload.tasteVectors) {
                if (tv.key !in VALID_TASTE_KEYS) continue
                val floatArray = tv.vector.toFloatArray()
                val normalized = VectorMath.l2NormalizeOrNull(floatArray) ?: continue
                val existingVec = database.tasteVectorDao().getByKey(tv.key)
                if (!TasteBackupResolver.shouldAcceptVector(
                        incoming = tv,
                        existing = existingVec,
                        expectedDim = index.expectedDimsByVersion[tv.featureVersion],
                    )
                ) {
                    continue
                }

                database.tasteVectorDao().upsert(
                    TasteVectorEntity(
                        key = tv.key,
                        vector = VectorMath.toByteArray(normalized),
                        featureVersion = tv.featureVersion,
                        updatedAt = tv.updatedAt,
                    ),
                )
                restoredTasteVectors++
            }

            for (ev in payload.playEvents) {
                val track = index.resolve(ev.trackUri, ev.trackTitle, ev.trackArtist, ev.trackDurationMs)
                    ?: continue
                val key = Triple(track.id, ev.timestamp, ev.weight)
                if (existingEventKeys.add(key)) {
                    database.playEventDao().insert(
                        PlayEventEntity(
                            trackId = track.id,
                            prevTrackId = null,
                            timestamp = ev.timestamp,
                            timeBucket = ev.timeBucket,
                            completionRatio = ev.completionRatio,
                            weight = ev.weight,
                            listenedMs = ev.listenedMs,
                        ),
                    )
                }
            }

            database.tasteVectorDao().deleteByKey(RecommenderRepository.KEY_CALIB_META)
        }

        return BackupImportSummary(
            matchedTracks = matchedTracks,
            restoredTransitions = restoredTransitions,
            restoredTasteVectors = restoredTasteVectors,
        )
    }

    companion object {
        const val DEFAULT_FILENAME = "armin_backup.json"
        private val VALID_TASTE_KEYS = setOf(
            TasteVectorEntity.KEY_SESSION,
            TasteVectorEntity.KEY_MORNING,
            TasteVectorEntity.KEY_AFTERNOON,
            TasteVectorEntity.KEY_EVENING,
            TasteVectorEntity.KEY_LATE_NIGHT,
        )
    }
}

internal object TasteBackupResolver {
    private const val DURATION_TOLERANCE_MS = 2_500L

    class TrackIndex(
        private val byUri: Map<String, TrackEntity>,
        private val bySignature: Map<Triple<String, String, Long>, List<TrackEntity>>,
        private val byFuzzyTitle: Map<String, List<TrackEntity>>,
        val expectedDimsByVersion: Map<Int, Int>,
    ) {
        fun resolve(uri: String, title: String, artist: String, durationMs: Long): TrackEntity? {
            val uriMatch = byUri[uri]
            if (uriMatch != null && uriMatch.isAvailable) {
                return uriMatch
            }
            val sigMatch = bySignature[signature(title, artist, durationMs)]?.firstOrNull()
            if (sigMatch != null) {
                return sigMatch
            }
            val canonTitle = TrackMetadataNormalizer.canonicalTitle(title)
            val fuzzyCandidates = byFuzzyTitle[canonTitle].orEmpty()
            if (fuzzyCandidates.isNotEmpty()) {
                val expectedArtists = TrackMetadataNormalizer.parseArtists(artist)
                val matched = fuzzyCandidates
                    .filter { candidate ->
                        val durClose = durationMs <= 0L || candidate.durationMs <= 0L ||
                            abs(candidate.durationMs - durationMs) <= DURATION_TOLERANCE_MS
                        val candArtists = TrackMetadataNormalizer.parseArtists(candidate.artist)
                        val artistOk = expectedArtists.isEmpty() || candArtists.isEmpty() ||
                            expectedArtists.any { it in candArtists }
                        durClose && artistOk
                    }
                    .minByOrNull { abs(it.durationMs - durationMs) }
                if (matched != null) return matched
            }
            return uriMatch
        }
    }

    fun indexTracks(localTracks: List<TrackEntity>): TrackIndex {
        val prioritized = localTracks.sortedWith(
            compareByDescending<TrackEntity> { it.isAvailable }
                .thenByDescending { it.playCount }
                .thenByDescending { it.isLiked }
                .thenBy { it.id },
        )
        val byUri = prioritized.associateBy { it.uri }
        val bySignature = prioritized.groupBy { signature(it.title, it.artist, it.durationMs) }
        val byFuzzyTitle = prioritized.groupBy { TrackMetadataNormalizer.canonicalTitle(it.title) }
        val expectedDims = prioritized
            .filter { it.featureVersion > 0 && it.featureVec != null }
            .mapNotNull { track ->
                VectorMath.toFloatArray(track.featureVec)?.let { track.featureVersion to it.size }
            }
            .groupBy({ it.first }, { it.second })
            .mapValues { (_, sizes) -> sizes.groupingBy { it }.eachCount().maxByOrNull { it.value }?.key }
            .filterValues { it != null }
            .mapValues { it.value!! }
        return TrackIndex(byUri, bySignature, byFuzzyTitle, expectedDims)
    }

    fun shouldAcceptVector(
        incoming: TasteVectorBackup,
        existing: TasteVectorEntity?,
        expectedDim: Int?,
    ): Boolean {
        val arr = incoming.vector.toFloatArray()
        if (expectedDim != null && arr.size != expectedDim) return false
        if (VectorMath.l2NormalizeOrNull(arr) == null) return false
        return existing == null ||
            incoming.featureVersion > existing.featureVersion ||
            (incoming.featureVersion == existing.featureVersion && incoming.updatedAt > existing.updatedAt)
    }

    private fun signature(title: String, artist: String, durationMs: Long): Triple<String, String, Long> =
        Triple(title.trim().lowercase(), artist.trim().lowercase(), durationMs)
}
