package com.armin.music.engine

import com.armin.music.data.audio.MetadataFallbackAnalyzer
import com.armin.music.data.db.ArminDatabase
import com.armin.music.data.db.PlayEventEntity
import com.armin.music.data.db.TasteVectorEntity
import com.armin.music.data.db.TrackEntity
import com.armin.music.playback.MonotonicListenTracker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

enum class QueueMode {
    LIBRARY,
    RADIO,
    MOOD_MIX,
}

class RecommenderRepository(
    private val database: ArminDatabase,
    private val fallbackAnalyzer: MetadataFallbackAnalyzer = MetadataFallbackAnalyzer(),
    private val engine: RecommendationEngine = RecommendationEngine(),
) {
    private val trackDao = database.trackDao()
    private val playEventDao = database.playEventDao()
    private val transitionDao = database.transitionDao()
    private val tasteVectorDao = database.tasteVectorDao()

    private val feedbackMutex = Mutex()

    suspend fun ensureFallbackFeatures(): Int = withContext(Dispatchers.Default) {
        val pending = trackDao.getTracksWithoutFeatures()
        if (pending.isEmpty()) return@withContext 0
        var updated = 0
        for (track in pending) {
            val result = fallbackAnalyzer.analyze(track)
            trackDao.updateFeatureVector(
                trackId = track.id,
                featureVec = VectorMath.toByteArray(result.vector),
                featureVersion = result.featureVersion,
                analysisStatus = TrackEntity.ANALYSIS_PENDING,
                analysisAttempts = track.analysisAttempts,
            )
            updated++
        }
        updated
    }

    suspend fun recordListenSnapshot(
        snapshot: MonotonicListenTracker.ListenSnapshot,
        nowMs: Long = System.currentTimeMillis(),
    ) = withContext(Dispatchers.IO) {
        // Ignore ultra-short accidental bounces (< 500ms) unless it was a loop replay
        if (!snapshot.isReplayCycle && snapshot.listenedMs < 500L) {
            return@withContext
        }
        feedbackMutex.withLock {
            val track = trackDao.getTrackById(snapshot.trackId) ?: return@withLock
            val durationMs = maxOf(track.durationMs, snapshot.durationMs)
            val feedback = engine.classifyPlaybackFeedback(
                listenedMs = snapshot.listenedMs,
                durationMs = durationMs,
                isReplay = snapshot.isReplayCycle,
            )
            val completionRatio = (snapshot.listenedMs.toFloat() / durationMs.coerceAtLeast(1L).toFloat())
                .coerceIn(0f, 1f)
            val timeBucket = TimeBucket.fromTimestamp(nowMs)

            playEventDao.insert(
                PlayEventEntity(
                    trackId = track.id,
                    prevTrackId = snapshot.prevTrackId,
                    timestamp = nowMs,
                    timeBucket = timeBucket.tasteKey,
                    completionRatio = completionRatio,
                    weight = feedback.weight,
                ),
            )

            val isEarlySkip = feedback == RecommendationEngine.FeedbackKind.EARLY_SKIP
            trackDao.recordPlayStats(
                trackId = track.id,
                lastPlayedAt = nowMs,
                playIncrement = if (isEarlySkip) 0 else 1,
                skipIncrement = if (isEarlySkip) 1 else 0,
            )

            val prevId = snapshot.prevTrackId
            if (prevId != null && prevId != track.id) {
                transitionDao.recordTransition(
                    fromTrackId = prevId,
                    toTrackId = track.id,
                    isSuccess = !isEarlySkip,
                )
            }

            applyTasteUpdate(
                track = track,
                timeBucket = timeBucket,
                feedback = feedback,
                isManualPlay = snapshot.isManualStart,
                nowMs = nowMs,
            )
        }
    }

    suspend fun setTrackLiked(
        trackId: Long,
        liked: Boolean,
        nowMs: Long = System.currentTimeMillis(),
    ) = withContext(Dispatchers.IO) {
        feedbackMutex.withLock {
            val track = trackDao.getTrackById(trackId) ?: return@withLock
            trackDao.setLiked(trackId, liked)
            if (liked) {
                val timeBucket = TimeBucket.fromTimestamp(nowMs)
                playEventDao.insert(
                    PlayEventEntity(
                        trackId = track.id,
                        prevTrackId = null,
                        timestamp = nowMs,
                        timeBucket = timeBucket.tasteKey,
                        completionRatio = 1.0f,
                        weight = RecommendationEngine.FeedbackKind.LIKED.weight,
                    ),
                )
                applyTasteUpdate(
                    track = track,
                    timeBucket = timeBucket,
                    feedback = RecommendationEngine.FeedbackKind.LIKED,
                    isManualPlay = true,
                    nowMs = nowMs,
                )
            }
        }
    }

    suspend fun seedSessionFromTrack(
        trackId: Long,
        nowMs: Long = System.currentTimeMillis(),
    ) = withContext(Dispatchers.IO) {
        feedbackMutex.withLock {
            val track = trackDao.getTrackById(trackId) ?: return@withLock
            val vec = VectorMath.toFloatArray(track.featureVec) ?: return@withLock
            val norm = VectorMath.l2NormalizeOrNull(vec) ?: return@withLock
            if (track.featureVersion <= 0) return@withLock
            tasteVectorDao.upsert(
                TasteVectorEntity(
                    key = TasteVectorEntity.KEY_SESSION,
                    vector = VectorMath.toByteArray(norm),
                    featureVersion = track.featureVersion,
                    updatedAt = nowMs,
                ),
            )
        }
    }

    suspend fun pickNextTrack(
        activeQueueIds: Set<Long>,
        mode: QueueMode,
        currentTrackId: Long?,
        nowMs: Long = System.currentTimeMillis(),
    ): TrackEntity? = withContext(Dispatchers.Default) {
        val availableEntities = trackDao.getAvailableTracks()
        if (availableEntities.isEmpty()) return@withContext null

        val entityById = availableEntities.associateBy { it.id }
        val candidates = availableEntities.map { it.toCandidate() }
        val currentCandidate = currentTrackId?.let { entityById[it]?.toCandidate() }

        val recentPlayed = trackDao.getRecentPlayedTracks(limit = 20).map { it.toCandidate() }
        val since90d = nowMs - RecommendationEngine.NINETY_DAYS_MS
        val events90d = playEventDao.getEventsSince(since90d).map {
            RecommendationEngine.PlayEventRecord(
                trackId = it.trackId,
                timestamp = it.timestamp,
                weight = it.weight,
            )
        }

        val transitions = if (currentTrackId != null) {
            transitionDao.getTransitionsFrom(currentTrackId).map {
                RecommendationEngine.TransitionRecord(
                    fromTrackId = it.fromTrackId,
                    toTrackId = it.toTrackId,
                    successCount = it.successCount,
                    skipCount = it.skipCount,
                )
            }
        } else {
            emptyList()
        }

        val timeBucket = TimeBucket.fromTimestamp(nowMs)
        val sessionTasteEntity = tasteVectorDao.getByKey(TasteVectorEntity.KEY_SESSION)
        val timeBucketEntity = tasteVectorDao.getByKey(timeBucket.tasteKey)

        val sessionTaste = if (mode == QueueMode.MOOD_MIX) {
            // In Mood Mix mode, emphasize the TimeBucket vector if SESSION isn't active
            sessionTasteEntity?.toRecord() ?: timeBucketEntity?.toRecord()
        } else {
            sessionTasteEntity?.toRecord()
        }

        val pickResult = engine.pickNext(
            RecommendationEngine.RecommendationInput(
                candidates = candidates,
                activeQueueIds = activeQueueIds,
                recentPlayedTracks = recentPlayed,
                currentTrack = currentCandidate,
                sessionTaste = sessionTaste,
                timeBucketTaste = timeBucketEntity?.toRecord(),
                recentEvents90d = events90d,
                transitionsFromPrev = transitions,
                nowMs = nowMs,
            ),
        ) ?: return@withContext null

        entityById[pickResult.selected.id]
    }

    private suspend fun applyTasteUpdate(
        track: TrackEntity,
        timeBucket: TimeBucket,
        feedback: RecommendationEngine.FeedbackKind,
        isManualPlay: Boolean,
        nowMs: Long,
    ) {
        val trackVec = VectorMath.toFloatArray(track.featureVec) ?: return
        val currentSession = tasteVectorDao.getByKey(TasteVectorEntity.KEY_SESSION)?.toRecord()
        val currentBucket = tasteVectorDao.getByKey(timeBucket.tasteKey)?.toRecord()

        val (updatedSession, updatedBucket) = engine.updateTasteVectors(
            currentSession = currentSession,
            currentBucket = currentBucket,
            timeBucket = timeBucket,
            trackVec = trackVec,
            trackFeatureVersion = track.featureVersion,
            feedback = feedback,
            isManualPlay = isManualPlay,
            nowMs = nowMs,
        )

        if (updatedSession != null && updatedSession != currentSession) {
            tasteVectorDao.upsert(
                TasteVectorEntity(
                    key = TasteVectorEntity.KEY_SESSION,
                    vector = VectorMath.toByteArray(updatedSession.vector),
                    featureVersion = updatedSession.featureVersion,
                    updatedAt = updatedSession.updatedAt,
                ),
            )
        }
        if (updatedBucket != null && updatedBucket != currentBucket) {
            tasteVectorDao.upsert(
                TasteVectorEntity(
                    key = timeBucket.tasteKey,
                    vector = VectorMath.toByteArray(updatedBucket.vector),
                    featureVersion = updatedBucket.featureVersion,
                    updatedAt = updatedBucket.updatedAt,
                ),
            )
        }
    }

    private fun TrackEntity.toCandidate(): RecommendationEngine.TrackCandidate =
        RecommendationEngine.TrackCandidate(
            id = id,
            artist = artist,
            folder = folder,
            genre = genre,
            durationMs = durationMs,
            featureVec = VectorMath.toFloatArray(featureVec),
            featureVersion = featureVersion,
            lastPlayedAt = lastPlayedAt,
            isAvailable = isAvailable,
        )

    private fun TasteVectorEntity.toRecord(): RecommendationEngine.TasteVectorRecord? {
        val arr = VectorMath.toFloatArray(vector) ?: return null
        return RecommendationEngine.TasteVectorRecord(
            key = key,
            vector = arr,
            featureVersion = featureVersion,
            updatedAt = updatedAt,
        )
    }
}
