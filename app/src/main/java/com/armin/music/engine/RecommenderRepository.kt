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
import kotlin.math.abs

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
    @Volatile
    private var cachedBlissModel: CalibrationModel? = null
    @Volatile
    private var cachedBlissTrackCount: Int = -1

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

            val calibrationModel = resolveCalibrationLocked(trackDao.getAvailableTracks(), nowMs)
            applyTasteUpdate(
                track = track,
                timeBucket = timeBucket,
                feedback = feedback,
                isManualPlay = snapshot.isManualStart,
                calibrationModel = calibrationModel,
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
                    val calibrationModel = resolveCalibrationLocked(trackDao.getAvailableTracks(), nowMs)
                    applyTasteUpdate(
                        track = track,
                        timeBucket = timeBucket,
                        feedback = RecommendationEngine.FeedbackKind.LIKED,
                        isManualPlay = true,
                        calibrationModel = calibrationModel,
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
            val rawVec = VectorMath.toFloatArray(track.featureVec) ?: return@withLock
            val available = trackDao.getAvailableTracks()
            val calibrationModel = resolveCalibrationLocked(available, nowMs)
            val calibratedVec = transformTrackVec(rawVec, track.featureVersion, calibrationModel)
            val norm = VectorMath.l2NormalizeOrNull(calibratedVec) ?: return@withLock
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
        val context = feedbackMutex.withLock {
            val availableEntities = trackDao.getAvailableTracks()
            if (availableEntities.isEmpty()) return@withLock null
            val calibrationModel = resolveCalibrationLocked(availableEntities, nowMs)
            loadScoringContextLocked(
                availableEntities = availableEntities,
                calibrationModel = calibrationModel,
                anchorTrackId = currentTrackId,
                queuedTailTrackIds = queuedTailTrackIds,
                nowMs = nowMs,
            )
        } ?: return@withContext null

        val sessionTaste = context.activeSessionTaste

        val pickResult = engine.pickNext(
            RecommendationEngine.RecommendationInput(
                candidates = context.candidates,
                activeQueueIds = activeQueueIds,
                recentPlayedTracks = context.recentPlayed,
                currentTrack = currentTrackId?.let { context.candidateById[it] },
                sessionTaste = sessionTaste,
                timeBucketTaste = context.timeBucketTaste,
                recentEvents90d = context.events90d,
                transitionsFromPrev = context.transitions,
                nowMs = nowMs,
                mode = mode,
            ),
        ) ?: return@withContext null

        val selectedEntity = context.entityById[pickResult.selected.id] ?: return@withContext null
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
            seedTrackTitle = currentTrackId?.let { context.entityById[it]?.title },
        )
        selectedEntity to reason
    }

    suspend fun previewQueueRecommendations(
        mode: QueueMode,
        seedTrackId: Long? = null,
        limit: Int = 15,
        nowMs: Long = System.currentTimeMillis(),
    ): List<TrackEntity> = withContext(Dispatchers.Default) {
        val context = feedbackMutex.withLock {
            val availableEntities = trackDao.getAvailableTracks()
            if (availableEntities.isEmpty()) return@withLock null
            val calibrationModel = resolveCalibrationLocked(availableEntities, nowMs)
            loadScoringContextLocked(
                availableEntities = availableEntities,
                calibrationModel = calibrationModel,
                anchorTrackId = seedTrackId,
                queuedTailTrackIds = emptyList(),
                nowMs = nowMs,
            )
        } ?: return@withContext emptyList()

        val seedTrack = seedTrackId?.let { context.entityById[it] }
        val seedCandidate = seedTrackId?.let { context.candidateById[it] }

        val seedTaste = if (mode == QueueMode.RADIO && seedCandidate != null && seedCandidate.featureVersion > 0) {
            seedCandidate.featureVec?.let { vec ->
                VectorMath.l2NormalizeOrNull(vec)?.let { norm ->
                    RecommendationEngine.TasteVectorRecord(
                        key = TasteVectorEntity.KEY_SESSION,
                        vector = norm,
                        featureVersion = seedCandidate.featureVersion,
                        updatedAt = nowMs,
                    )
                }
            }
        } else {
            null
        }
        val activeSessionTaste = seedTaste ?: context.activeSessionTaste

        val scored = engine.scoreCandidates(
            RecommendationEngine.RecommendationInput(
                candidates = context.candidates,
                activeQueueIds = if (seedTrackId != null) setOf(seedTrackId) else emptySet(),
                recentPlayedTracks = context.recentPlayed,
                currentTrack = seedCandidate,
                sessionTaste = activeSessionTaste,
                timeBucketTaste = context.timeBucketTaste,
                recentEvents90d = context.events90d,
                transitionsFromPrev = context.transitions,
                nowMs = nowMs,
                mode = mode,
            ),
        )

        buildList {
            if (seedTrack != null) add(seedTrack)
            for (sc in scored) {
                if (size >= limit) break
                context.entityById[sc.track.id]?.let { add(it) }
            }
        }
    }

    private suspend fun loadScoringContextLocked(
        availableEntities: List<TrackEntity>,
        calibrationModel: CalibrationModel?,
        anchorTrackId: Long?,
        queuedTailTrackIds: List<Long>,
        nowMs: Long,
    ): ScoringContext {
        val entityById = availableEntities.associateBy { it.id }
        val candidates = availableEntities.map { it.toCandidate(calibrationModel) }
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
        val recentEventTracks = rawEvents90d
            .asSequence()
            .filter { it.weight != RecommendationEngine.FeedbackKind.LIKED.weight }
            .mapNotNull { event -> candidateById[event.trackId]?.let { event.timestamp to it } }
            .distinctBy { it.second.id }
            .take(25)
            .toList()
        val recentTrackFallback = trackDao.getRecentPlayedTracks(limit = 25)
            .mapNotNull { entity -> candidateById[entity.id]?.let { entity.lastPlayedAt to it } }
        val virtualRecent = queuedTailTrackIds.mapNotNull { candidateById[it] }
        val recentPlayed = (virtualRecent + (recentEventTracks + recentTrackFallback)
            .sortedByDescending { it.first }
            .map { it.second })
            .distinctBy { it.id }
            .take(25)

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
            entityById = entityById,
            candidates = candidates,
            candidateById = candidateById,
            events90d = events90d,
            recentPlayed = recentPlayed,
            transitions = transitions,
            activeSessionTaste = activeSessionTaste,
            timeBucketTaste = timeBucketEntity?.toRecord(),
        )
    }

    private data class ScoringContext(
        val entityById: Map<Long, TrackEntity>,
        val candidates: List<RecommendationEngine.TrackCandidate>,
        val candidateById: Map<Long, RecommendationEngine.TrackCandidate>,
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
        calibrationModel: CalibrationModel?,
        nowMs: Long,
    ) {
        val rawVec = VectorMath.toFloatArray(track.featureVec) ?: return
        val trackVec = transformTrackVec(rawVec, track.featureVersion, calibrationModel)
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

    private suspend fun resolveCalibrationLocked(
        availableEntities: List<TrackEntity>,
        nowMs: Long,
    ): CalibrationModel? {
        val blissTracks = availableEntities.filter {
            it.featureVersion == TrackEntity.FEATURE_VERSION_BLISS
        }
        if (blissTracks.size < FeatureSpaceCalibrator.MIN_LIBRARY_SIZE) {
            cachedBlissModel = null
            cachedBlissTrackCount = blissTracks.size
            return null
        }

        val currentCached = cachedBlissModel
        val model = if (currentCached != null && cachedBlissTrackCount == blissTracks.size) {
            currentCached
        } else {
            val rawVectors = blissTracks.mapNotNull { VectorMath.toFloatArray(it.featureVec) }
            FeatureSpaceCalibrator.fit(
                featureVersion = TrackEntity.FEATURE_VERSION_BLISS,
                vectors = rawVectors,
            ).also { fitted ->
                cachedBlissModel = fitted
                cachedBlissTrackCount = blissTracks.size
            }
        }

        if (model == null) return null

        val marker = tasteVectorDao.getByKey(KEY_CALIB_META)
        val markerMeta = marker?.let { VectorMath.toFloatArray(it.vector) }
        val prevCount = markerMeta?.getOrNull(1)?.toInt() ?: 0
        val countDrift = abs(blissTracks.size - prevCount)
        val significantGrowth = prevCount > 0 && countDrift >= maxOf(4, prevCount / 4)
        val needsRebuild = marker == null ||
            marker.featureVersion != model.featureVersion ||
            significantGrowth

        if (needsRebuild) {
            rebuildCalibratedTasteVectorsLocked(
                availableEntities = availableEntities,
                model = model,
                nowMs = nowMs,
            )
        }
        return model
    }

    private suspend fun rebuildCalibratedTasteVectorsLocked(
        availableEntities: List<TrackEntity>,
        model: CalibrationModel,
        nowMs: Long,
    ) {
        val vecByTrackId = availableEntities.associateNotNull { track ->
            val raw = VectorMath.toFloatArray(track.featureVec) ?: return@associateNotNull null
            val calibrated = transformTrackVec(raw, track.featureVersion, model)
            track.id to (track.featureVersion to calibrated)
        }

        val eventsAsc = playEventDao.getEventsSinceAscending(nowMs - RecommendationEngine.NINETY_DAYS_MS)
        val rebuiltBuckets = mutableMapOf<String, RecommendationEngine.TasteVectorRecord>()
        var rebuiltSession: RecommendationEngine.TasteVectorRecord? = null

        for (ev in eventsAsc) {
            val (trackVer, trackVec) = vecByTrackId[ev.trackId] ?: continue
            val feedback = feedbackFromEvent(ev) ?: continue
            val bucket = runCatching { TimeBucket.valueOf(ev.timeBucket) }
                .getOrElse { TimeBucket.fromTimestamp(ev.timestamp) }

            val (nextSess, nextBucket) = engine.updateTasteVectors(
                currentSession = rebuiltSession,
                currentBucket = rebuiltBuckets[bucket.tasteKey],
                timeBucket = bucket,
                trackVec = trackVec,
                trackFeatureVersion = trackVer,
                feedback = feedback,
                isManualPlay = false,
                nowMs = ev.timestamp,
            )
            if (nextSess != null) rebuiltSession = nextSess
            if (nextBucket != null) rebuiltBuckets[bucket.tasteKey] = nextBucket
        }

        for (bucket in TimeBucket.entries) {
            val rebuilt = rebuiltBuckets[bucket.tasteKey]
            if (rebuilt != null) {
                tasteVectorDao.upsert(
                    TasteVectorEntity(
                        key = rebuilt.key,
                        vector = VectorMath.toByteArray(rebuilt.vector),
                        featureVersion = rebuilt.featureVersion,
                        updatedAt = rebuilt.updatedAt,
                    ),
                )
            } else {
                // Project any imported legacy vector that has no accompanying play events.
                val existing = tasteVectorDao.getByKey(bucket.tasteKey)
                val existingArr = existing?.let { VectorMath.toFloatArray(it.vector) }
                if (existing != null &&
                    existing.featureVersion == model.featureVersion &&
                    existingArr != null
                ) {
                    model.transform(existingArr)?.let { projected ->
                        tasteVectorDao.upsert(
                            existing.copy(vector = VectorMath.toByteArray(projected)),
                        )
                    }
                }
            }
        }

        val finalSession = rebuiltSession?.takeUnless { engine.isSessionExpired(it, nowMs) }
        if (finalSession != null) {
            tasteVectorDao.upsert(
                TasteVectorEntity(
                    key = TasteVectorEntity.KEY_SESSION,
                    vector = VectorMath.toByteArray(finalSession.vector),
                    featureVersion = finalSession.featureVersion,
                    updatedAt = finalSession.updatedAt,
                ),
            )
        } else {
            val existingSess = tasteVectorDao.getByKey(TasteVectorEntity.KEY_SESSION)?.toRecord()
            if (existingSess != null && !engine.isSessionExpired(existingSess, nowMs) &&
                existingSess.featureVersion == model.featureVersion
            ) {
                model.transform(existingSess.vector)?.let { projected ->
                    tasteVectorDao.upsert(
                        TasteVectorEntity(
                            key = TasteVectorEntity.KEY_SESSION,
                            vector = VectorMath.toByteArray(projected),
                            featureVersion = existingSess.featureVersion,
                            updatedAt = existingSess.updatedAt,
                        ),
                    )
                }
            }
        }

        tasteVectorDao.upsert(
            TasteVectorEntity(
                key = KEY_CALIB_META,
                vector = VectorMath.toByteArray(
                    floatArrayOf(model.dimensions.toFloat(), model.trackCount.toFloat()),
                ),
                featureVersion = model.featureVersion,
                updatedAt = model.signatureHash,
            ),
        )
    }

    private inline fun <T, K, V> Iterable<T>.associateNotNull(transform: (T) -> Pair<K, V>?): Map<K, V> {
        val dest = LinkedHashMap<K, V>()
        for (item in this) {
            val pair = transform(item) ?: continue
            dest[pair.first] = pair.second
        }
        return dest
    }

    private fun feedbackFromEvent(ev: PlayEventEntity): RecommendationEngine.FeedbackKind? = when {
        ev.weight >= RecommendationEngine.FeedbackKind.LIKED.weight - 0.01f -> RecommendationEngine.FeedbackKind.LIKED
        ev.weight >= RecommendationEngine.FeedbackKind.REPLAYED.weight - 0.01f -> RecommendationEngine.FeedbackKind.REPLAYED
        ev.weight >= RecommendationEngine.FeedbackKind.COMPLETED.weight - 0.01f -> RecommendationEngine.FeedbackKind.COMPLETED
        ev.weight <= RecommendationEngine.FeedbackKind.EARLY_SKIP.weight + 0.01f -> RecommendationEngine.FeedbackKind.EARLY_SKIP
        ev.weight < 0f -> RecommendationEngine.FeedbackKind.MID_SKIP
        else -> null
    }

    private fun transformTrackVec(
        rawVec: FloatArray,
        featureVersion: Int,
        calibrationModel: CalibrationModel?,
    ): FloatArray {
        if (calibrationModel != null && featureVersion == calibrationModel.featureVersion) {
            calibrationModel.transform(rawVec)?.let { return it }
        }
        return rawVec
    }

    private fun TrackEntity.toCandidate(calibrationModel: CalibrationModel? = null): RecommendationEngine.TrackCandidate {
        val raw = VectorMath.toFloatArray(featureVec)
        val effective = raw?.let { transformTrackVec(it, featureVersion, calibrationModel) }
        return RecommendationEngine.TrackCandidate(
            id = id,
            artist = artist,
            folder = folder,
            genre = genre,
            durationMs = durationMs,
            featureVec = effective,
            featureVersion = featureVersion,
            lastPlayedAt = lastPlayedAt,
            isAvailable = isAvailable,
            title = title,
            playCount = playCount,
        )
    }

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
        const val KEY_CALIB_META = "CALIB_BLISS_V2"
        private const val LIKE_COOLDOWN_MS = 24L * 60L * 60L * 1000L
    }
}
