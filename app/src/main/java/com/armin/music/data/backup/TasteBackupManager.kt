package com.armin.music.data.backup

import android.content.Context
import android.net.Uri
import androidx.room.withTransaction
import com.armin.music.data.db.ArminDatabase
import com.armin.music.data.db.TasteVectorEntity
import com.armin.music.data.db.TrackEntity
import com.armin.music.data.db.TransitionEntity
import com.armin.music.engine.VectorMath
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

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
        context.contentResolver.openOutputStream(uri)?.use { stream ->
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
        val tasteVectors = database.tasteVectorDao().getAll()
        val transitions = database.transitionDao().getAll()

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

        return TasteBackupPayload(
            version = 1,
            exportedAt = nowMs,
            tasteVectors = vectorBackups,
            tracks = trackBackups,
            transitions = transitionBackups,
        )
    }

    internal suspend fun applyPayload(payload: TasteBackupPayload): BackupImportSummary {
        val localTracks = database.trackDao().getAllTracks()
        val byUri = localTracks.associateBy { it.uri }
        val bySignature = localTracks.associateBy { signature(it.title, it.artist, it.durationMs) }

        fun resolveTrack(uri: String, title: String, artist: String, durationMs: Long): TrackEntity? {
            return byUri[uri] ?: bySignature[signature(title, artist, durationMs)]
        }

        var matchedTracks = 0
        var restoredTransitions = 0
        var restoredTasteVectors = 0

        database.withTransaction {
            for (tb in payload.tracks) {
                val match = resolveTrack(tb.uri, tb.title, tb.artist, tb.durationMs) ?: continue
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
                val from = resolveTrack(tr.fromUri, tr.fromTitle, tr.fromArtist, tr.fromDurationMs) ?: continue
                val to = resolveTrack(tr.toUri, tr.toTitle, tr.toArtist, tr.toDurationMs) ?: continue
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
        }

        return BackupImportSummary(
            matchedTracks = matchedTracks,
            restoredTransitions = restoredTransitions,
            restoredTasteVectors = restoredTasteVectors,
        )
    }

    private fun signature(title: String, artist: String, durationMs: Long): Triple<String, String, Long> =
        Triple(title.trim().lowercase(), artist.trim().lowercase(), durationMs)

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
