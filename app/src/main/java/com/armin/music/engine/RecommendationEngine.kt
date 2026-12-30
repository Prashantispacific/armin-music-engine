package com.armin.music.engine

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt
import kotlin.math.tanh
import kotlin.random.Random

/**
 * Pure-Kotlin recommendation engine implementing:
 * - Implicit feedback weights with forgiving skip half-life & grace threshold
 * - 30-day half-life positive affinity over 90-day window + 14-day skip decay
 * - EWMA session & time-bucket taste vectors with 45-min session reset
 * - Confidence-damped Laplace Markov transition graph
 * - Duplicate-twin suppression, multi-artist cooldown, novelty boost, soft recency fatigue,
 *   distinct MOOD_MIX weighting, 80/20 rediscovery split, and empty-pool fallback
 */
class RecommendationEngine(
    private val random: Random = Random.Default,
) {
    data class TrackCandidate(
        val id: Long,
        val artist: String,
        val folder: String,
        val genre: String?,
        val durationMs: Long,
        val featureVec: FloatArray?,
        val featureVersion: Int,
        val lastPlayedAt: Long,
        val isAvailable: Boolean = true,
        val title: String = "",
        val playCount: Int = 0,
    )

    data class PlayEventRecord(
        val trackId: Long,
        val timestamp: Long,
        val weight: Float,
    )

    data class TasteVectorRecord(
        val key: String,
        val vector: FloatArray,
        val featureVersion: Int,
        val updatedAt: Long,
    )

    data class TransitionRecord(
        val fromTrackId: Long,
        val toTrackId: Long,
        val successCount: Int,
        val skipCount: Int,
    )

    enum class FeedbackKind(val weight: Float) {
        LIKED(5.0f),
        REPLAYED(4.5f),
        COMPLETED(3.0f),
        MID_SKIP(-0.5f),
        EARLY_SKIP(-2.5f),
    }

    data class ScoredCandidate(
        val track: TrackCandidate,
        val score: Float,
        val sessionSimilarity: Float,
        val timeSimilarity: Float,
        val transitionScore: Float,
        val positiveAffinity: Float,
        val skipPenalty: Float,
        val metaSimilarity: Float,
        val cooldown: Float,
    )

    data class RecommendationInput(
        val candidates: List<TrackCandidate>,
        val activeQueueIds: Set<Long>,
        val recentPlayedTracks: List<TrackCandidate>,
        val currentTrack: TrackCandidate?,
        val sessionTaste: TasteVectorRecord?,
        val timeBucketTaste: TasteVectorRecord?,
        val recentEvents90d: List<PlayEventRecord>,
        val transitionsFromPrev: List<TransitionRecord>,
        val nowMs: Long,
        val mode: QueueMode = QueueMode.LIBRARY,
    )

    data class PickResult(
        val selected: TrackCandidate,
        val usedRediscovery: Boolean,
        val usedFallback: Boolean,
        val scoredCandidates: List<ScoredCandidate>,
    )

    fun classifyPlaybackFeedback(
        listenedMs: Long,
        durationMs: Long,
        isReplay: Boolean = false,
        isExplicitLike: Boolean = false,
    ): FeedbackKind {
        if (isExplicitLike) return FeedbackKind.LIKED
        if (isReplay) return FeedbackKind.REPLAYED
        val safeDuration = durationMs.coerceAtLeast(1L)
        val ratio = (listenedMs.toFloat() / safeDuration.toFloat()).coerceIn(0f, 1f)
        return when {
            ratio >= 0.80f -> FeedbackKind.COMPLETED
            ratio < 0.20f || listenedMs < EARLY_SKIP_THRESHOLD_MS -> FeedbackKind.EARLY_SKIP
            else -> FeedbackKind.MID_SKIP
        }
    }

    fun isSessionExpired(sessionTaste: TasteVectorRecord?, nowMs: Long): Boolean {
        if (sessionTaste == null) return true
        return (nowMs - sessionTaste.updatedAt) > SESSION_TIMEOUT_MS
    }

    /**
     * Updates SESSION and time-bucket taste vectors for an interaction event.
     * - Session resets after > 45 min inactivity on manual/positive plays.
     * - Stale featureVersion taste vectors are ignored and re-seeded on upgrade.
     */
    fun updateTasteVectors(
        currentSession: TasteVectorRecord?,
        currentBucket: TasteVectorRecord?,
        timeBucket: TimeBucket,
        trackVec: FloatArray?,
        trackFeatureVersion: Int,
        feedback: FeedbackKind,
        isManualPlay: Boolean,
        nowMs: Long,
    ): Pair<TasteVectorRecord?, TasteVectorRecord?> {
        if (trackVec == null || trackFeatureVersion <= 0) {
            return currentSession to currentBucket
        }
        val normalizedTrack = VectorMath.l2NormalizeOrNull(trackVec)
            ?: return currentSession to currentBucket

        val isPositive = feedback == FeedbackKind.COMPLETED ||
            feedback == FeedbackKind.LIKED ||
            feedback == FeedbackKind.REPLAYED
        val isEarlySkip = feedback == FeedbackKind.EARLY_SKIP

        val sessionExpired = isSessionExpired(currentSession, nowMs)
        val sessionVersionMismatch = currentSession != null &&
            currentSession.featureVersion != trackFeatureVersion
        val sessionDowngrade = currentSession != null &&
            trackFeatureVersion < currentSession.featureVersion

        val nextSessionVec: FloatArray? = when {
            isPositive -> {
                if (!sessionExpired && sessionDowngrade) {
                    // Do not wipe an active higher-version session with a lower-version fallback track.
                    currentSession?.vector
                } else {
                    val baseSession = if (sessionExpired || sessionVersionMismatch) {
                        null
                    } else {
                        currentSession?.vector
                    }
                    VectorMath.ewmaPositive(baseSession, normalizedTrack, SESSION_ALPHA)
                }
            }
            isEarlySkip -> {
                if (sessionExpired || sessionVersionMismatch) {
                    currentSession?.vector
                } else {
                    VectorMath.ewmaNegative(currentSession?.vector, normalizedTrack, SESSION_SKIP_BETA)
                }
            }
            else -> {
                if (sessionExpired && isManualPlay) {
                    normalizedTrack
                } else {
                    currentSession?.vector
                }
            }
        }

        val shouldUpdateSession = nextSessionVec != null &&
            (isPositive || isEarlySkip || (sessionExpired && isManualPlay)) &&
            (sessionExpired || !sessionDowngrade)

        val updatedSession = if (shouldUpdateSession) {
            val resultingVersion = if (sessionVersionMismatch && !isPositive) {
                currentSession!!.featureVersion
            } else {
                trackFeatureVersion
            }
            TasteVectorRecord(
                key = KEY_SESSION,
                vector = nextSessionVec!!,
                featureVersion = resultingVersion,
                updatedAt = nowMs,
            )
        } else {
            currentSession
        }

        val bucketDowngrade = currentBucket != null &&
            trackFeatureVersion < currentBucket.featureVersion
        val bucketUpgrade = currentBucket != null &&
            trackFeatureVersion > currentBucket.featureVersion

        val updatedBucket = if (isPositive && !bucketDowngrade) {
            val baseBucket = if (bucketUpgrade) null else currentBucket?.vector
            val nextBucketVec = VectorMath.ewmaPositive(baseBucket, normalizedTrack, TIME_BUCKET_ALPHA)
            if (nextBucketVec != null) {
                TasteVectorRecord(
                    key = timeBucket.tasteKey,
                    vector = nextBucketVec,
                    featureVersion = trackFeatureVersion,
                    updatedAt = nowMs,
                )
            } else {
                currentBucket
            }
        } else {
            currentBucket
        }

        return updatedSession to updatedBucket
    }

    fun computeAffinity(
        events: List<PlayEventRecord>,
        nowMs: Long,
    ): Double {
        if (events.isEmpty()) return 0.0
        var sum = 0.0
        for (event in events) {
            if (!event.weight.isFinite()) continue
            val ageMs = nowMs - event.timestamp
            if (ageMs > NINETY_DAYS_MS) continue
            val daysAgo = max(0.0, ageMs.toDouble() / MILLIS_PER_DAY)
            sum += event.weight.toDouble() * exp(-DECAY_LAMBDA * daysAgo)
        }
        return sum
    }

    internal fun computePositiveAffinity(
        events: List<PlayEventRecord>,
        nowMs: Long,
    ): Double {
        if (events.isEmpty()) return 0.0
        var sum = 0.0
        for (event in events) {
            if (!event.weight.isFinite() || event.weight <= 0f) continue
            val ageMs = nowMs - event.timestamp
            if (ageMs > NINETY_DAYS_MS) continue
            val daysAgo = max(0.0, ageMs.toDouble() / MILLIS_PER_DAY)
            sum += event.weight.toDouble() * exp(-DECAY_LAMBDA * daysAgo)
        }
        return sum
    }

    internal fun computeSkipLoad(
        events: List<PlayEventRecord>,
        nowMs: Long,
    ): Double {
        if (events.isEmpty()) return 0.0
        var negSum = 0.0
        var posHeal = 0.0
        for (event in events) {
            if (!event.weight.isFinite()) continue
            val ageMs = nowMs - event.timestamp
            if (ageMs > NINETY_DAYS_MS) continue
            val daysAgo = max(0.0, ageMs.toDouble() / MILLIS_PER_DAY)
            if (event.weight < STRONG_SKIP_WEIGHT_THRESHOLD) {
                negSum += (-event.weight.toDouble()) * exp(-SKIP_DECAY_LAMBDA * daysAgo)
            } else if (event.weight > 0f) {
                posHeal += event.weight.toDouble() * exp(-SKIP_DECAY_LAMBDA * daysAgo)
            }
        }
        return max(0.0, negSum - 0.25 * posHeal)
    }

    fun positiveAffinityScore(affinity: Double): Float {
        return tanh(max(0.0, affinity) / 10.0).toFloat()
    }

    fun skipPenaltyScore(affinity: Double): Float {
        return tanh(max(0.0, -affinity) / 5.0).toFloat()
    }

    internal fun forgivenSkipPenaltyScore(skipLoad: Double): Float {
        return tanh(max(0.0, skipLoad - SKIP_GRACE_WEIGHT) / 5.5).toFloat()
    }

    fun transitionScore(
        candidateId: Long,
        transitionsFromPrev: List<TransitionRecord>,
    ): Float {
        if (transitionsFromPrev.isEmpty()) return 0.0f
        var totalSuccess = 0
        var maxSuccess = 0
        var candidateSuccess = 0
        var candidateSkip = 0
        for (t in transitionsFromPrev) {
            val count = t.successCount.coerceAtLeast(0)
            totalSuccess += count
            if (count > maxSuccess) maxSuccess = count
            if (t.toTrackId == candidateId) {
                candidateSuccess = count
                candidateSkip = t.skipCount.coerceAtLeast(0)
            }
        }
        if (totalSuccess == 0) return 0.0f

        val denom = totalSuccess.toDouble() + 1.0
        val pCandidate = (candidateSuccess.toDouble() + 0.1) / denom
        val maxP = (maxSuccess.toDouble() + 0.1) / denom
        if (maxP <= 0.0) return 0.0f

        val totalAttempts = candidateSuccess + candidateSkip
        val reliability = if (totalAttempts > 0) {
            (candidateSuccess.toDouble() + 1.0) / (totalAttempts.toDouble() + 1.0)
        } else {
            1.0
        }
        return ((pCandidate / maxP) * reliability).toFloat().coerceIn(0.0f, 1.0f)
    }

    private fun boundedTransitionScore(
        candidateId: Long,
        transitionsFromPrev: List<TransitionRecord>,
    ): Float {
        val edge = transitionsFromPrev.firstOrNull { it.toTrackId == candidateId }
        val edgeSuccess = edge?.successCount?.coerceAtLeast(0) ?: 0
        if (edgeSuccess <= 0) return 0.0f
        val raw = transitionScore(candidateId, transitionsFromPrev)
        val confidence = sqrt(min(1.0f, edgeSuccess.toFloat() / TRANSITION_CONFIDENCE_FULL_COUNT))
        return (raw * confidence).coerceIn(0.0f, 1.0f)
    }

    fun metaSimilarity(
        candidate: TrackCandidate,
        anchor: TrackCandidate?,
    ): Float {
        if (anchor == null) return 0.0f
        var score = 0.0f
        val candArtists = TrackMetadataNormalizer.parseArtists(candidate.artist)
        val anchorArtists = TrackMetadataNormalizer.parseArtists(anchor.artist)
        if (candArtists.isNotEmpty() && candArtists.any { it in anchorArtists }) {
            score += 0.40f
        }
        val candGenre = TrackMetadataNormalizer.cleanGenre(candidate.genre)
        val anchorGenre = TrackMetadataNormalizer.cleanGenre(anchor.genre)
        if (candGenre != null && anchorGenre != null && candGenre.equals(anchorGenre, ignoreCase = true)) {
            score += 0.35f
        }
        if (TrackMetadataNormalizer.isMeaningfulFolder(candidate.folder) &&
            TrackMetadataNormalizer.isMeaningfulFolder(anchor.folder) &&
            candidate.folder.equals(anchor.folder, ignoreCase = true)
        ) {
            score += 0.25f
        }
        if (anchor.durationMs > 0L && candidate.durationMs > 0L) {
            val delta = abs(candidate.durationMs - anchor.durationMs).toDouble()
            if (delta <= 0.25 * anchor.durationMs.toDouble()) {
                score += 0.25f
            }
        }
        return score.coerceIn(0.0f, 1.0f)
    }

    private fun areDuplicateTracks(
        a: TrackCandidate,
        b: TrackCandidate,
    ): Boolean {
        if (a.id == b.id) return true
        if (a.title.isBlank() || b.title.isBlank()) return false
        if (a.durationMs <= 0L || b.durationMs <= 0L) return false
        if (abs(a.durationMs - b.durationMs) > DUPLICATE_DURATION_TOLERANCE_MS) return false

        val sameCanonTitle =
            TrackMetadataNormalizer.canonicalTitle(a.title) == TrackMetadataNormalizer.canonicalTitle(b.title)
        if (!sameCanonTitle) return false

        val artistsA = TrackMetadataNormalizer.parseArtists(a.artist)
        val artistsB = TrackMetadataNormalizer.parseArtists(b.artist)
        if (artistsA.isEmpty() || artistsB.isEmpty() || artistsA.any { it in artistsB }) {
            return true
        }

        if (a.featureVersion > 0 && a.featureVersion == b.featureVersion) {
            val sim = VectorMath.versionSafeSimilarity(
                v = a.featureVec,
                vVersion = a.featureVersion,
                u = b.featureVec,
                uVersion = b.featureVersion,
            )
            if (sim >= DUPLICATE_SIMILARITY_THRESHOLD) {
                return true
            }
        }
        return false
    }

    fun scoreCandidates(input: RecommendationInput): List<ScoredCandidate> {
        val available = input.candidates.filter { it.isAvailable }
        val librarySize = available.size
        if (librarySize == 0) return emptyList()

        val activeAnchors = available.filter { it.id in input.activeQueueIds }
        val eligible = available.filter { candidate ->
            candidate.id !in input.activeQueueIds &&
                activeAnchors.none { anchor -> areDuplicateTracks(candidate, anchor) }
        }
        if (eligible.isEmpty()) return emptyList()

        val activeSession = input.sessionTaste?.takeUnless { isSessionExpired(it, input.nowMs) }
        val eventsByTrack = input.recentEvents90d.groupBy { it.trackId }

        val recentTrackLimit = min(20, max(1, librarySize / 2))
        val recentTracks = input.recentPlayedTracks.take(recentTrackLimit)
        val recentTrackIds = recentTracks.map { it.id }.toSet()

        val recentArtistLimit = min(3, librarySize / 4)
        val recentArtists = if (recentArtistLimit > 0) {
            input.recentPlayedTracks
                .take(recentArtistLimit)
                .flatMapTo(HashSet()) { TrackMetadataNormalizer.parseArtists(it.artist) }
        } else {
            emptySet()
        }

        val prioritizeTimeBucket = input.mode == QueueMode.MOOD_MIX && input.timeBucketTaste != null
        val sessionWeight = if (prioritizeTimeBucket) 0.16f else 0.38f
        val timeWeight = if (prioritizeTimeBucket) 0.40f else 0.18f

        return eligible.map { candidate ->
            val sSession = if (activeSession != null) {
                VectorMath.versionSafeSimilarity(
                    v = candidate.featureVec,
                    vVersion = candidate.featureVersion,
                    u = activeSession.vector,
                    uVersion = activeSession.featureVersion,
                )
            } else if (input.currentTrack != null) {
                VectorMath.versionSafeSimilarity(
                    v = candidate.featureVec,
                    vVersion = candidate.featureVersion,
                    u = input.currentTrack.featureVec,
                    uVersion = input.currentTrack.featureVersion,
                )
            } else {
                VectorMath.NEUTRAL_SIMILARITY
            }

            val sTime = if (input.timeBucketTaste != null) {
                VectorMath.versionSafeSimilarity(
                    v = candidate.featureVec,
                    vVersion = candidate.featureVersion,
                    u = input.timeBucketTaste.vector,
                    uVersion = input.timeBucketTaste.featureVersion,
                )
            } else {
                VectorMath.NEUTRAL_SIMILARITY
            }

            val transScore = boundedTransitionScore(candidate.id, input.transitionsFromPrev)
            val trackEvents = eventsByTrack[candidate.id].orEmpty()
            val posAffRaw = computePositiveAffinity(trackEvents, input.nowMs)
            val posAff = tanh(max(0.0, posAffRaw) / 12.0).toFloat()
            val skipLoad = computeSkipLoad(trackEvents, input.nowMs)
            val skipPen = forgivenSkipPenaltyScore(skipLoad)
            val metaSim = metaSimilarity(candidate, input.currentTrack)

            val isTrueUnplayed = candidate.playCount == 0 &&
                candidate.lastPlayedAt == 0L &&
                trackEvents.isEmpty()
            val noveltyBoost = when {
                isTrueUnplayed -> UNPLAYED_NOVELTY_BOOST
                candidate.playCount == 1 -> ONE_PLAY_NOVELTY_BOOST
                else -> 0.0f
            }

            val recencyFatigue = if (candidate.lastPlayedAt > 0L && input.nowMs > candidate.lastPlayedAt) {
                val hoursSince = (input.nowMs - candidate.lastPlayedAt).toDouble() / MILLIS_PER_HOUR
                (RECENCY_FATIGUE_WEIGHT * exp(-hoursSince / RECENCY_FATIGUE_TAU_HOURS)).toFloat()
            } else {
                0.0f
            }

            val isTrackCooldown = candidate.id in recentTrackIds ||
                recentTracks.any { recent -> areDuplicateTracks(candidate, recent) }
            val trackCooldown = if (isTrackCooldown) 10.0f else 0.0f
            val candidateArtists = TrackMetadataNormalizer.parseArtists(candidate.artist)
            val artistCooldown = if (candidateArtists.any { it in recentArtists }) 0.25f else 0.0f
            val cooldown = trackCooldown + artistCooldown

            val finalScore =
                sessionWeight * sSession +
                    timeWeight * sTime +
                    0.10f * transScore +
                    0.12f * posAff +
                    0.08f * metaSim +
                    noveltyBoost -
                    0.25f * skipPen -
                    recencyFatigue -
                    cooldown

            ScoredCandidate(
                track = candidate,
                score = finalScore,
                sessionSimilarity = sSession,
                timeSimilarity = sTime,
                transitionScore = transScore,
                positiveAffinity = posAff,
                skipPenalty = skipPen,
                metaSimilarity = metaSim,
                cooldown = cooldown,
            )
        }.sortedWith(
            compareByDescending<ScoredCandidate> { it.score }
                .thenBy { it.track.lastPlayedAt }
                .thenBy { it.track.id },
        )
    }

    fun pickNext(input: RecommendationInput): PickResult? {
        val available = input.candidates.filter { it.isAvailable }
        if (available.isEmpty()) return null

        val scored = scoreCandidates(input)
        if (scored.isEmpty()) {
            // Active queue exhausted all tracks; fall back to least-recently-played available track.
            val lrp = available.minWithOrNull(
                compareBy<TrackCandidate> { it.lastPlayedAt }.thenBy { it.id },
            ) ?: return null
            return PickResult(
                selected = lrp,
                usedRediscovery = false,
                usedFallback = true,
                scoredCandidates = emptyList(),
            )
        }

        // If every eligible candidate is in track cooldown (>= 10.0f), fall back to least-recently-played.
        val allInCooldown = scored.all { it.cooldown >= 10.0f }
        if (allInCooldown) {
            val lrp = scored
                .map { it.track }
                .minWithOrNull(compareBy<TrackCandidate> { it.lastPlayedAt }.thenBy { it.id })
                ?: return null
            return PickResult(
                selected = lrp,
                usedRediscovery = false,
                usedFallback = true,
                scoredCandidates = scored,
            )
        }

        val nonCooldown = scored.filter { it.cooldown < 10.0f }
        val useRediscovery = random.nextDouble() >= 0.80
        val topK = if (nonCooldown.size >= 12) 4 else 3

        if (useRediscovery) {
            val rediscoveryPool = findRediscoveryPool(nonCooldown, input.nowMs)
            if (rediscoveryPool.isNotEmpty()) {
                val chosen = sampleSoftmaxTopK(rediscoveryPool, topK = topK, temperature = SOFTMAX_TEMPERATURE)
                return PickResult(
                    selected = chosen.track,
                    usedRediscovery = true,
                    usedFallback = false,
                    scoredCandidates = scored,
                )
            }
        }

        val chosen = sampleSoftmaxTopK(nonCooldown, topK = topK, temperature = SOFTMAX_TEMPERATURE)
        return PickResult(
            selected = chosen.track,
            usedRediscovery = false,
            usedFallback = false,
            scoredCandidates = scored,
        )
    }

    internal fun findRediscoveryPool(
        scoredCandidates: List<ScoredCandidate>,
        nowMs: Long,
    ): List<ScoredCandidate> {
        if (scoredCandidates.isEmpty()) return emptyList()
        val eligibleOld = scoredCandidates.filter { candidate ->
            val lastPlayed = candidate.track.lastPlayedAt
            lastPlayed > 0L &&
                (nowMs - lastPlayed) >= FOURTEEN_DAYS_MS &&
                candidate.skipPenalty < MAX_REDISCOVERY_SKIP_PENALTY
        }
        if (eligibleOld.isEmpty()) return emptyList()

        val medianSessionSim = median(scoredCandidates.map { it.sessionSimilarity })
        val strictlyAboveMedian = eligibleOld.filter { it.sessionSimilarity > medianSessionSim }
        return if (strictlyAboveMedian.isNotEmpty()) {
            strictlyAboveMedian
        } else {
            eligibleOld.filter { it.sessionSimilarity >= medianSessionSim }
        }
    }

    private fun median(values: List<Float>): Float {
        if (values.isEmpty()) return 0.5f
        val sorted = values.sorted()
        val mid = sorted.size / 2
        return if (sorted.size % 2 == 1) {
            sorted[mid]
        } else {
            (sorted[mid - 1] + sorted[mid]) / 2.0f
        }
    }

    private fun sampleSoftmaxTopK(
        sortedCandidates: List<ScoredCandidate>,
        topK: Int,
        temperature: Double,
    ): ScoredCandidate {
        val top = sortedCandidates.take(topK)
        if (top.size == 1) return top.first()
        val maxScore = top.maxOf { it.score.toDouble() }
        val weights = DoubleArray(top.size) { i ->
            exp((top[i].score.toDouble() - maxScore) / temperature)
        }
        val totalWeight = weights.sum()
        if (totalWeight <= 0.0 || totalWeight.isNaN()) {
            return top.first()
        }
        var target = random.nextDouble() * totalWeight
        for (i in top.indices) {
            target -= weights[i]
            if (target <= 0.0) {
                return top[i]
            }
        }
        return top.last()
    }

    companion object {
        const val KEY_SESSION = "SESSION"
        const val EARLY_SKIP_THRESHOLD_MS = 20_000L
        const val SESSION_TIMEOUT_MS = 45L * 60L * 1000L
        const val SESSION_ALPHA = 0.35f
        const val SESSION_SKIP_BETA = 0.22f
        const val TIME_BUCKET_ALPHA = 0.08f
        const val SOFTMAX_TEMPERATURE = 0.08

        const val MILLIS_PER_DAY = 86_400_000.0
        const val MILLIS_PER_HOUR = 3_600_000.0
        const val NINETY_DAYS_MS = 90L * 86_400_000L
        const val FOURTEEN_DAYS_MS = 14L * 86_400_000L
        const val MAX_REDISCOVERY_SKIP_PENALTY = 0.45f
        const val STRONG_SKIP_WEIGHT_THRESHOLD = -1.0f
        const val SKIP_GRACE_WEIGHT = 1.25
        const val TRANSITION_CONFIDENCE_FULL_COUNT = 3.0f
        const val UNPLAYED_NOVELTY_BOOST = 0.10f
        const val ONE_PLAY_NOVELTY_BOOST = 0.04f
        const val RECENCY_FATIGUE_WEIGHT = 0.10
        const val RECENCY_FATIGUE_TAU_HOURS = 2.5
        const val DUPLICATE_DURATION_TOLERANCE_MS = 2_500L
        const val DUPLICATE_SIMILARITY_THRESHOLD = 0.9992f
        val DECAY_LAMBDA: Double = ln(2.0) / 30.0
        val SKIP_DECAY_LAMBDA: Double = ln(2.0) / 14.0
    }
}
