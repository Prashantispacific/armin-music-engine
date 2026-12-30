package com.armin.music.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

@Dao
interface TrackDao {
    @Query("SELECT * FROM tracks WHERE isAvailable = 1 ORDER BY title COLLATE NOCASE ASC")
    fun observeAvailableTracks(): Flow<List<TrackEntity>>

    @Query("SELECT COUNT(*) FROM tracks WHERE isAvailable = 1")
    fun observeAvailableCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM tracks WHERE isAvailable = 1 AND featureVersion = :featureVersion")
    fun observeAnalyzedCount(featureVersion: Int = TrackEntity.FEATURE_VERSION_BLISS): Flow<Int>

    @Query("SELECT COUNT(*) FROM tracks WHERE isAvailable = 1 AND analysisStatus = ${TrackEntity.ANALYSIS_FAILED}")
    fun observeFailedAnalysisCount(): Flow<Int>

    @Query("SELECT * FROM tracks WHERE isAvailable = 1 AND isLiked = 1 ORDER BY title COLLATE NOCASE ASC")
    fun observeLikedTracks(): Flow<List<TrackEntity>>

    @Query(
        """
        SELECT * FROM tracks
        WHERE isAvailable = 1 AND lastPlayedAt > 0 AND lastPlayedAt <= :olderThanMs
        ORDER BY lastPlayedAt ASC
        LIMIT :limit
        """,
    )
    fun observeRediscoveredTracks(olderThanMs: Long, limit: Int = 20): Flow<List<TrackEntity>>

    @Query("SELECT * FROM tracks WHERE isAvailable = 1 ORDER BY title COLLATE NOCASE ASC")
    suspend fun getAvailableTracks(): List<TrackEntity>

    @Query("SELECT * FROM tracks")
    suspend fun getAllTracks(): List<TrackEntity>

    @Query("SELECT * FROM tracks WHERE id = :id LIMIT 1")
    suspend fun getTrackById(id: Long): TrackEntity?

    @Query("SELECT * FROM tracks WHERE isAvailable = 1 AND lastPlayedAt > 0 ORDER BY lastPlayedAt DESC LIMIT :limit")
    suspend fun getRecentPlayedTracks(limit: Int): List<TrackEntity>

    @Query("SELECT * FROM tracks WHERE isAvailable = 1 AND featureVersion = 0")
    suspend fun getTracksWithoutFeatures(): List<TrackEntity>

    @Query(
        """
        SELECT * FROM tracks
        WHERE isAvailable = 1
          AND featureVersion < :targetVersion
          AND analysisStatus != ${TrackEntity.ANALYSIS_FAILED}
          AND analysisAttempts < :maxAttempts
        ORDER BY lastPlayedAt DESC, id ASC
        LIMIT :limit
        """,
    )
    suspend fun getPendingAnalysisTracks(
        targetVersion: Int = TrackEntity.FEATURE_VERSION_BLISS,
        maxAttempts: Int = 2,
        limit: Int = 10,
    ): List<TrackEntity>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIgnore(tracks: List<TrackEntity>): LongArray

    @Query(
        """
        UPDATE tracks
        SET uri = :uri,
            title = :title,
            artist = :artist,
            album = :album,
            folder = :folder,
            genre = :genre,
            durationMs = :durationMs,
            isAvailable = 1
        WHERE id = :id
        """,
    )
    suspend fun updateScannedMetadata(
        id: Long,
        uri: String,
        title: String,
        artist: String,
        album: String,
        folder: String,
        genre: String?,
        durationMs: Long,
    )

    @Query("UPDATE tracks SET isAvailable = 0")
    suspend fun markAllUnavailable()

    @Query("UPDATE tracks SET isLiked = :isLiked WHERE id = :trackId")
    suspend fun setLiked(trackId: Long, isLiked: Boolean)

    @Query(
        """
        UPDATE tracks
        SET featureVec = :featureVec,
            featureVersion = :featureVersion,
            analysisStatus = :analysisStatus,
            analysisAttempts = :analysisAttempts
        WHERE id = :trackId
        """,
    )
    suspend fun updateFeatureVector(
        trackId: Long,
        featureVec: ByteArray,
        featureVersion: Int,
        analysisStatus: Int,
        analysisAttempts: Int,
    )

    @Query(
        """
        UPDATE tracks
        SET analysisStatus = ${TrackEntity.ANALYSIS_PENDING},
            analysisAttempts = 0
        WHERE isAvailable = 1
          AND featureVersion < ${TrackEntity.FEATURE_VERSION_BLISS}
          AND analysisStatus = ${TrackEntity.ANALYSIS_FAILED}
        """,
    )
    suspend fun resetFailedAnalysis(): Int

    @Query(
        """
        UPDATE tracks
        SET analysisAttempts = analysisAttempts + 1,
            analysisStatus = CASE
                WHEN analysisAttempts + 1 >= :maxAttempts THEN ${TrackEntity.ANALYSIS_FAILED}
                ELSE ${TrackEntity.ANALYSIS_PENDING}
            END
        WHERE id = :trackId
        """,
    )
    suspend fun recordAnalysisFailure(trackId: Long, maxAttempts: Int = 2)

    @Query(
        """
        UPDATE tracks
        SET lastPlayedAt = CASE WHEN :updateLastPlayed = 1 THEN :lastPlayedAt ELSE lastPlayedAt END,
            playCount = playCount + :playIncrement,
            skipCount = skipCount + :skipIncrement
        WHERE id = :trackId
        """,
    )
    suspend fun recordPlayStats(
        trackId: Long,
        lastPlayedAt: Long,
        playIncrement: Int,
        skipIncrement: Int,
        updateLastPlayed: Boolean = true,
    )

    @Query(
        """
        UPDATE tracks
        SET isLiked = :isLiked,
            playCount = CASE WHEN :playCount > playCount THEN :playCount ELSE playCount END,
            skipCount = CASE WHEN :skipCount > skipCount THEN :skipCount ELSE skipCount END,
            lastPlayedAt = CASE WHEN :lastPlayedAt > lastPlayedAt THEN :lastPlayedAt ELSE lastPlayedAt END
        WHERE id = :trackId
        """,
    )
    suspend fun restoreTrackStats(
        trackId: Long,
        isLiked: Boolean,
        playCount: Int,
        skipCount: Int,
        lastPlayedAt: Long,
    )

    @Query("SELECT * FROM tracks WHERE isAvailable = 0")
    suspend fun getUnavailableTracks(): List<TrackEntity>

    @Query(
        """
        UPDATE tracks
        SET featureVec = :featureVec,
            featureVersion = :featureVersion,
            analysisStatus = :analysisStatus,
            analysisAttempts = :analysisAttempts,
            lastPlayedAt = :lastPlayedAt,
            playCount = :playCount,
            skipCount = :skipCount,
            isLiked = :isLiked
        WHERE id = :trackId
        """,
    )
    suspend fun copyPreservedState(
        trackId: Long,
        featureVec: ByteArray?,
        featureVersion: Int,
        analysisStatus: Int,
        analysisAttempts: Int,
        lastPlayedAt: Long,
        playCount: Int,
        skipCount: Int,
        isLiked: Boolean,
    )

    @Query("DELETE FROM tracks WHERE id IN (:ids)")
    suspend fun deleteByIds(ids: List<Long>)

    @Transaction
    suspend fun syncScannedTracks(scannedTracks: List<TrackEntity>): SyncStats {
        val unavailableBefore = getUnavailableTracks().associateBy { it.id }.toMutableMap()
        markAllUnavailable()
        if (scannedTracks.isEmpty()) {
            return SyncStats(totalScanned = 0, inserted = 0, updated = 0)
        }
        val insertResults = insertIgnore(scannedTracks)
        var inserted = 0
        var updated = 0
        val newlyInserted = mutableListOf<TrackEntity>()
        for (index in scannedTracks.indices) {
            if (insertResults[index] == -1L) {
                val track = scannedTracks[index]
                updateScannedMetadata(
                    id = track.id,
                    uri = track.uri,
                    title = track.title,
                    artist = track.artist,
                    album = track.album,
                    folder = track.folder,
                    genre = track.genre,
                    durationMs = track.durationMs,
                )
                updated++
            } else {
                inserted++
                newlyInserted.add(scannedTracks[index])
            }
        }

        // Preserve vectors & stats when MediaStore assigns a new _ID after moving/renaming a file.
        if (newlyInserted.isNotEmpty()) {
            val allUnavailable = getUnavailableTracks() + unavailableBefore.values
            val uniqueOldBySig = allUnavailable
                .distinctBy { it.id }
                .filter {
                    it.featureVersion > TrackEntity.FEATURE_VERSION_NONE ||
                        it.playCount > 0 ||
                        it.skipCount > 0 ||
                        it.isLiked ||
                        it.lastPlayedAt > 0L
                }
                .groupBy { sigKey(it) }
                .filterValues { it.size == 1 }
                .mapValues { it.value.first() }

            val newBySig = newlyInserted.groupBy { sigKey(it) }
            val idsToDelete = mutableListOf<Long>()
            for ((sig, newTracks) in newBySig) {
                if (newTracks.size != 1) continue
                val old = uniqueOldBySig[sig] ?: continue
                val fresh = newTracks.first()
                if (old.id != fresh.id) {
                    copyPreservedState(
                        trackId = fresh.id,
                        featureVec = old.featureVec,
                        featureVersion = old.featureVersion,
                        analysisStatus = old.analysisStatus,
                        analysisAttempts = old.analysisAttempts,
                        lastPlayedAt = old.lastPlayedAt,
                        playCount = old.playCount,
                        skipCount = old.skipCount,
                        isLiked = old.isLiked,
                    )
                    idsToDelete.add(old.id)
                }
            }
            if (idsToDelete.isNotEmpty()) {
                deleteByIds(idsToDelete)
            }
        }

        return SyncStats(
            totalScanned = scannedTracks.size,
            inserted = inserted,
            updated = updated,
        )
    }

    private fun sigKey(track: TrackEntity): Triple<String, String, Long> =
        Triple(track.title.trim().lowercase(), track.artist.trim().lowercase(), track.durationMs)

    data class SyncStats(
        val totalScanned: Int,
        val inserted: Int,
        val updated: Int,
    )
}

@Dao
interface PlayEventDao {
    @Insert
    suspend fun insert(event: PlayEventEntity): Long

    @Query("SELECT * FROM play_events WHERE trackId = :trackId AND timestamp >= :sinceTimestamp ORDER BY timestamp DESC")
    suspend fun getRecentEventsForTrack(trackId: Long, sinceTimestamp: Long): List<PlayEventEntity>

    @Query("SELECT * FROM play_events WHERE timestamp >= :sinceTimestamp ORDER BY timestamp DESC")
    suspend fun getEventsSince(sinceTimestamp: Long): List<PlayEventEntity>

    @Query("SELECT * FROM play_events WHERE timestamp >= :sinceTimestamp ORDER BY timestamp ASC")
    suspend fun getEventsSinceAscending(sinceTimestamp: Long): List<PlayEventEntity>

    @Query("SELECT * FROM play_events ORDER BY timestamp DESC")
    fun observeAllEvents(): Flow<List<PlayEventEntity>>

    @Query("DELETE FROM play_events WHERE timestamp < :cutoffTimestamp")
    suspend fun pruneOlderThan(cutoffTimestamp: Long): Int
}

@Dao
interface TransitionDao {
    @Query("SELECT * FROM transitions WHERE fromTrackId = :fromTrackId")
    suspend fun getTransitionsFrom(fromTrackId: Long): List<TransitionEntity>

    @Query("SELECT * FROM transitions")
    suspend fun getAll(): List<TransitionEntity>

    @Query("SELECT * FROM transitions WHERE fromTrackId = :fromTrackId AND toTrackId = :toTrackId LIMIT 1")
    suspend fun getTransition(fromTrackId: Long, toTrackId: Long): TransitionEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(transition: TransitionEntity)

    @Transaction
    suspend fun recordTransition(fromTrackId: Long, toTrackId: Long, isSuccess: Boolean) {
        val existing = getTransition(fromTrackId, toTrackId)
        val updated = if (existing == null) {
            TransitionEntity(
                fromTrackId = fromTrackId,
                toTrackId = toTrackId,
                successCount = if (isSuccess) 1 else 0,
                skipCount = if (isSuccess) 0 else 1,
            )
        } else {
            existing.copy(
                successCount = existing.successCount + if (isSuccess) 1 else 0,
                skipCount = existing.skipCount + if (isSuccess) 0 else 1,
            )
        }
        upsert(updated)
    }
}

@Dao
interface TasteVectorDao {
    @Query("SELECT * FROM taste_vectors WHERE `key` = :key LIMIT 1")
    suspend fun getByKey(key: String): TasteVectorEntity?

    @Query("SELECT * FROM taste_vectors")
    suspend fun getAll(): List<TasteVectorEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: TasteVectorEntity)

    @Query("DELETE FROM taste_vectors WHERE `key` = :key")
    suspend fun deleteByKey(key: String)
}
