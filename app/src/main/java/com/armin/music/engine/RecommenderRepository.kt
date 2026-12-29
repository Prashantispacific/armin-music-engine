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
                    listenedMs = snapshot.listenedMs.coerceAtLeast(0L),
                ),
            )

            val isEarlySkip = feedback == RecommendationEngine.FeedbackKind.EARLY_SKIP
            trackDao.recordPlayStats(
                trackId = track.id,
                lastPlayedAt = nowMs,
                playIncrement = if (isEarlySkip) 0 else 1,
                skipIncrement = if (isEarlySkip) 1 else 0,
                updateLastPlayed = !isEarlySkip,
            )

            val prevId = snapshot.prevTrackId
            if (prevId != null && prevId != track.id && feedback != RecommendationEngine.FeedbackKind.MID_SKIP) {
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
            if (track.isLiked == liked) return@withLock
            trackDao.setLiked(trackId, liked)
            if (liked) {
                val recentEvents = playEventDao.getRecentEventsForTrack(
                    trackId = track.id,
                    sinceTimestamp = nowMs - LIKE_COOLDOWN_MS,
                )
                val alreadyBoostedRecently = recentEvents.any {
                    it.weight == RecommendationEngine.FeedbackKind.LIKED.weight
                }
                if (!alreadyBoostedRecently) {
                    val timeBucket = TimeBucket.fromTimestamp(nowMs)
                    playEventDao.insert(
                        PlayEventEntity(
                            trackId = track.id,
                            prevTrackId = null,
                            timestamp = nowMs,
                            timeBucket = timeBucket.tasteKey,
                            completionRatio = 1.0f,
                            weight = RecommendationEngine.FeedbackKind.LIKED.weight,
                            listenedMs = 0L,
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
            val currentSession = tasteVectorDao.getByKey(TasteVectorEntity.KEY_SESSION)?.toRecord()
            val activeHigherSession = currentSession != null &&
                !engine.isSessionExpired(currentSession, nowMs) &&
                track.featureVersion < currentSession.featureVersion
            if (activeHigherSession) return@withLock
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
        queuedTailTrackIds: List<Long> = emptyList(),
        nowMs: Long = System.currentTimeMillis(),
    ): TrackEntity? = pickNextTrackWithReason(
        activeQueueIds = activeQueueIds,
        mode = mode,
        currentTrackId = currentTrackId,
        queuedTailTrackIds = queuedTailTrackIds,
        nowMs = nowMs,
    )?.first

    suspend fun pickNextTrackWithReason(
        activeQueueIds: Set<Long>,
        mode: QueueMode,
        currentTrackId: Long?,
        queuedTailTrackIds: List<Long> = emptyList(),
        nowMs: Long = System.currentTimeMillis(),
    ): Pair<TrackEntity, TrackPlayReason>? = withContext(Dispatchers.Default) {
        val availableEntities = trackDao.getAvailableTracks()
        if (availableEntities.isEmpty()) return@withContext null

        val entityById = availableEntities.associateBy { it.id }
        val candidates = availableEntities.map { it.toCandidate() }
        val currentCandidate = currentTrackId?.let { entityById[it]?.toCandidate() }

        val context = loadScoringContext(
            entityById = entityById,
            candidates = candidates,
            anchorTrackId = currentTrackId,
            queuedTailTrackIds = queuedTailTrackIds,
            nowMs = nowMs,
        )

        val sessionTaste = if (mode == QueueMode.MOOD_MIX) {
            // In Mood Mix mode, fall back to TimeBucket taste whenever SESSION isn't active.
            context.activeSessionTaste ?: context.timeBucketTaste
        } else {
            context.activeSessionTaste
        }

        val pickResult = engine.pickNext(
            RecommendationEngine.RecommendationInput(
                candidates = candidates,
                activeQueueIds = activeQueueIds,
                recentPlayedTracks = context.recentPlayed,
                currentTrack = currentCandidate,
                sessionTaste = sessionTaste,
                timeBucketTaste = context.timeBucketTaste,
                recentEvents90d = context.events90d,
                transitionsFromPrev = context.transitions,
                nowMs = nowMs,
            ),
        ) ?: return@withContext null

        val selectedEntity = entityById[pickResult.selected.id] ?: return@withContext null
        val scored = pickResult.scoredCandidates.firstOrNull { it.track.id == selectedEntity.id }
        val reason = TrackPlayReason(
            mode = mode,
            isAlgorithmPick = true,
            totalScore = scored?.score ?: 0f,
            sessionSimilarity = scored?.sessionSimilarity ?: VectorMath.NEUTRAL_SIMILARITY,
            timeSimilarity = scored?.timeSimilarity ?: VectorMath.NEUTRAL_SIMILARITY,
            transitionScore = scored?.transitionScore ?: 0f,
            positiveAffinity = scored?.positiveAffinity ?: 0f,
            skipPenalty = scored?.skipPenalty ?: 0f,
            metaSimilarity = scored?.metaSimilarity ?: 0f,
            usedRediscovery = pickResult.usedRediscovery,
            usedFallback = pickResult.usedFallback,
            featureVersion = selectedEntity.featureVersion,
            seedTrackTitle = currentTrackId?.let { entityById[it]?.title },
        )
        selectedEntity to reason
    }

    suspend fun previewQueueRecommendations(
        mode: QueueMode,
        seedTrackId: Long? = null,
        limit: Int = 15,
        nowMs: Long = System.currentTimeMillis(),
    ): List<TrackEntity> = withContext(Dispatchers.Default) {
        val availableEntities = trackDao.getAvailableTracks()
        if (availableEntities.isEmpty()) return@withContext emptyList()

        val entityById = availableEntities.associateBy { it.id }
        val candidates = availableEntities.map { it.toCandidate() }
        val seedTrack = seedTrackId?.let { entityById[it] }
        val currentCandidate = seedTrack?.toCandidate()

        val context = loadScoringContext(
            entityById = entityById,
            candidates = candidates,
            anchorTrackId = seedTrackId,
            queuedTailTrackIds = emptyList(),
            nowMs = nowMs,
        )

        val seedTaste = if (mode == QueueMode.RADIO && seedTrack != null && seedTrack.featureVersion > 0) {
            VectorMath.toFloatArray(seedTrack.featureVec)?.let { vec ->
                VectorMath.l2NormalizeOrNull(vec)?.let { norm ->
                    RecommendationEngine.TasteVectorRecord(
                        key = TasteVectorEntity.KEY_SESSION,
                        vector = norm,
                        featureVersion = seedTrack.featureVersion,
                        updatedAt = nowMs,
                    )
                }
            }
        } else {
            null
        }
        val activeSessionTaste = seedTaste ?: context.activeSessionTaste
        val sessionTaste = if (mode == QueueMode.MOOD_MIX) {
            activeSessionTaste ?: context.timeBucketTaste
        } else {
            activeSessionTaste
        }

        val scored = engine.scoreCandidates(
            RecommendationEngine.RecommendationInput(
                candidates = candidates,
                activeQueueIds = if (seedTrackId != null) setOf(seedTrackId) else emptySet(),
                recentPlayedTracks = context.recentPlayed,
                currentTrack = currentCandidate,
                sessionTaste = sessionTaste,
                timeBucketTaste = context.timeBucketTaste,
                recentEvents90d = context.events90d,
                transitionsFromPrev = context.transitions,
                nowMs = nowMs,
            ),
        )

        buildList {
            if (seedTrack != null) add(seedTrack)
            for (sc in scored) {
                if (size >= limit) break
                entityById[sc.track.id]?.let { add(it) }
            }
        }
    }

    private suspend fun loadScoringContext(
        entityById: Map<Long, TrackEntity>,
        candidates: List<RecommendationEngine.TrackCandidate>,
        anchorTrackId: Long?,
        queuedTailTrackIds: List<Long>,
        nowMs: Long,
    ): ScoringContext {
        val candidateById = candidates.associateBy { it.id }
        val since90d = nowMs - RecommendationEngine.NINETY_DAYS_MS
        val rawEvents90d = playEventDao.getEventsSince(since90d)
        val events90d = rawEvents90d.map {
            RecommendationEngine.PlayEventRecord(
                trackId = it.trackId,
                timestamp = it.timestamp,
                weight = it.weight,
            )
        }
        // Build recent-played cooldown list from playback events (including early skips)
        // merged with TrackEntity.lastPlayedAt (e.g. after backup restore), most recent first.
        val recentEventTracks = rawEvents90d
            .asSequence()
            .filter { it.weight != RecommendationEngine.FeedbackKind.LIKED.weight }
            .mapNotNull { event -> candidateById[event.trackId]?.let { event.timestamp to it } }
            .distinctBy { it.second.id }
            .take(20)
            .toList()
        val recentTrackFallback = trackDao.getRecentPlayedTracks(limit = 20)
            .mapNotNull { entity -> candidateById[entity.id]?.let { entity.lastPlayedAt to it } }
        val virtualRecent = queuedTailTrackIds.mapNotNull { candidateById[it] }
        val recentPlayed = (virtualRecent + (recentEventTracks + recentTrackFallback)
            .sortedByDescending { it.first }
            .map { it.second })
            .distinctBy { it.id }
            .take(20)

        val transitions = if (anchorTrackId != null) {
            transitionDao.getTransitionsFrom(anchorTrackId).map {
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
        val activeSessionTaste = sessionTasteEntity?.toRecord()?.takeUnless {
            engine.isSessionExpired(it, nowMs)
        }
        return ScoringContext(
            events90d = events90d,
            recentPlayed = recentPlayed,
            transitions = transitions,
            activeSessionTaste = activeSessionTaste,
            timeBucketTaste = timeBucketEntity?.toRecord(),
        )
    }

    private data class ScoringContext(
        val events90d: List<RecommendationEngine.PlayEventRecord>,
        val recentPlayed: List<RecommendationEngine.TrackCandidate>,
        val transitions: List<RecommendationEngine.TransitionRecord>,
        val activeSessionTaste: RecommendationEngine.TasteVectorRecord?,
        val timeBucketTaste: RecommendationEngine.TasteVectorRecord?,
    )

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

    companion object {
        private const val LIKE_COOLDOWN_MS = 24L * 60L * 60L * 1000L
    }
}
