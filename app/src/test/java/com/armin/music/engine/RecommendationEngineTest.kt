package com.armin.music.engine

import com.armin.music.engine.RecommendationEngine.FeedbackKind
import com.armin.music.engine.RecommendationEngine.PlayEventRecord
import com.armin.music.engine.RecommendationEngine.RecommendationInput
import com.armin.music.engine.RecommendationEngine.TasteVectorRecord
import com.armin.music.engine.RecommendationEngine.TrackCandidate
import com.armin.music.engine.RecommendationEngine.TransitionRecord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.exp
import kotlin.math.ln
import kotlin.random.Random

class RecommendationEngineTest {
    private val dayMs = 86_400_000L

    private fun candidate(
        id: Long,
        vec: FloatArray = floatArrayOf(1f, 0f, 0f),
        version: Int = 2,
        artist: String = "Artist $id",
        folder: String = "Music",
        genre: String? = "Electronic",
        durationMs: Long = 180_000L,
        lastPlayedAt: Long = 0L,
        title: String = "",
        playCount: Int = 0,
    ) = TrackCandidate(
        id = id,
        artist = artist,
        folder = folder,
        genre = genre,
        durationMs = durationMs,
        featureVec = VectorMath.l2Normalize(vec),
        featureVersion = version,
        lastPlayedAt = lastPlayedAt,
        isAvailable = true,
        title = title,
        playCount = playCount,
    )

    @Test
    fun `ewma update moves session toward played, away from skip, and resets after 45 min timeout`() {
        val engine = RecommendationEngine()
        val now = 1_000_000_000L
        val v1 = floatArrayOf(1f, 0f)
        val v2 = floatArrayOf(0f, 1f)

        val (s1, b1) = engine.updateTasteVectors(
            currentSession = null,
            currentBucket = null,
            timeBucket = TimeBucket.EVENING,
            trackVec = v1,
            trackFeatureVersion = 2,
            feedback = FeedbackKind.COMPLETED,
            isManualPlay = true,
            nowMs = now,
        )
        assertNotNull(s1)
        assertNotNull(b1)
        assertEquals(1f, s1!!.vector[0], 1e-6f)
        assertEquals(0f, s1.vector[1], 1e-6f)

        // Within 45 minutes: EWMA alpha=0.35 blends v1 and v2
        val (s2, b2) = engine.updateTasteVectors(
            currentSession = s1,
            currentBucket = b1,
            timeBucket = TimeBucket.EVENING,
            trackVec = v2,
            trackFeatureVersion = 2,
            feedback = FeedbackKind.COMPLETED,
            isManualPlay = false,
            nowMs = now + 10 * 60_000L,
        )
        assertTrue(s2!!.vector[1] > b2!!.vector[1]) // alpha 0.35 > 0.08

        // Early skip moves away from v2
        val (s3, _) = engine.updateTasteVectors(
            currentSession = s2,
            currentBucket = b2,
            timeBucket = TimeBucket.EVENING,
            trackVec = v2,
            trackFeatureVersion = 2,
            feedback = FeedbackKind.EARLY_SKIP,
            isManualPlay = false,
            nowMs = now + 11 * 60_000L,
        )
        assertTrue(s3!!.vector[1] < s2.vector[1])

        // After > 45 minutes: session resets and re-seeds purely from next track
        val (sReset, _) = engine.updateTasteVectors(
            currentSession = s3,
            currentBucket = b2,
            timeBucket = TimeBucket.EVENING,
            trackVec = v2,
            trackFeatureVersion = 2,
            feedback = FeedbackKind.COMPLETED,
            isManualPlay = true,
            nowMs = now + 60 * 60_000L,
        )
        assertEquals(0f, sReset!!.vector[0], 1e-6f)
        assertEquals(1f, sReset.vector[1], 1e-6f)
    }

    @Test
    fun `featureVersion upgrade ignores stale taste vectors and re-seeds cleanly`() {
        val engine = RecommendationEngine()
        val now = 1_000_000_000L
        val staleSession = TasteVectorRecord(
            key = "SESSION",
            vector = floatArrayOf(1f, 0f, 0f, 0f),
            featureVersion = 1,
            updatedAt = now,
        )
        val upgradedVec = floatArrayOf(0f, 1f, 0f)
        val (nextSession, _) = engine.updateTasteVectors(
            currentSession = staleSession,
            currentBucket = null,
            timeBucket = TimeBucket.MORNING,
            trackVec = upgradedVec,
            trackFeatureVersion = 2,
            feedback = FeedbackKind.COMPLETED,
            isManualPlay = false,
            nowMs = now + 60_000L,
        )
        assertEquals(2, nextSession!!.featureVersion)
        assertEquals(3, nextSession.vector.size)
        assertEquals(1f, nextSession.vector[1], 1e-6f)
    }

    @Test
    fun `lower featureVersion track does not downgrade v2 timeBucket or active session`() {
        val engine = RecommendationEngine()
        val now = 1_000_000_000L
        val v2Session = TasteVectorRecord(
            key = "SESSION",
            vector = floatArrayOf(0f, 1f, 0f),
            featureVersion = 2,
            updatedAt = now,
        )
        val v2Bucket = TasteVectorRecord(
            key = TimeBucket.EVENING.tasteKey,
            vector = floatArrayOf(0f, 1f, 0f),
            featureVersion = 2,
            updatedAt = now,
        )
        val v1FallbackVec = floatArrayOf(1f, 0f, 0f, 0f)

        val (nextSession, nextBucket) = engine.updateTasteVectors(
            currentSession = v2Session,
            currentBucket = v2Bucket,
            timeBucket = TimeBucket.EVENING,
            trackVec = v1FallbackVec,
            trackFeatureVersion = 1,
            feedback = FeedbackKind.COMPLETED,
            isManualPlay = false,
            nowMs = now + 60_000L,
        )
        assertEquals(2, nextSession!!.featureVersion)
        assertEquals(3, nextSession.vector.size)
        assertEquals(1f, nextSession.vector[1], 1e-6f)

        assertEquals(2, nextBucket!!.featureVersion)
        assertEquals(3, nextBucket.vector.size)
        assertEquals(1f, nextBucket.vector[1], 1e-6f)

        // Once session expires, a new session can start at v1, while v2 timeBucket stays preserved
        val (restartedSession, preservedBucket) = engine.updateTasteVectors(
            currentSession = v2Session,
            currentBucket = v2Bucket,
            timeBucket = TimeBucket.EVENING,
            trackVec = v1FallbackVec,
            trackFeatureVersion = 1,
            feedback = FeedbackKind.COMPLETED,
            isManualPlay = true,
            nowMs = now + 60 * 60_000L,
        )
        assertEquals(1, restartedSession!!.featureVersion)
        assertEquals(4, restartedSession.vector.size)
        assertEquals(2, preservedBucket!!.featureVersion)
        assertEquals(3, preservedBucket.vector.size)
    }

    @Test
    fun `30 day half life decay weights recent events higher and ignores events older than 90 days`() {
        val engine = RecommendationEngine()
        val now = 200L * dayMs
        val events = listOf(
            PlayEventRecord(trackId = 1L, timestamp = now, weight = 3.0f),
            PlayEventRecord(trackId = 1L, timestamp = now - 30L * dayMs, weight = 3.0f),
            PlayEventRecord(trackId = 1L, timestamp = now - 91L * dayMs, weight = 100.0f),
        )
        val aff = engine.computeAffinity(events, now)
        val expected = 3.0 + 3.0 * exp(-(ln(2.0) / 30.0) * 30.0)
        assertEquals(expected, aff, 1e-4)
        assertEquals(4.5, aff, 1e-4)
        assertTrue(engine.positiveAffinityScore(aff) > 0.4f)
        assertEquals(0f, engine.skipPenaltyScore(aff), 1e-6f)
    }

    @Test
    fun `normalized transition score handles zero counts and excluded top transition`() {
        val engine = RecommendationEngine()
        assertEquals(0f, engine.transitionScore(10L, emptyList()), 1e-6f)

        val transitions = listOf(
            TransitionRecord(fromTrackId = 1L, toTrackId = 2L, successCount = 10, skipCount = 0),
            TransitionRecord(fromTrackId = 1L, toTrackId = 3L, successCount = 4, skipCount = 1),
            TransitionRecord(fromTrackId = 1L, toTrackId = 4L, successCount = 4, skipCount = 0),
            TransitionRecord(fromTrackId = 1L, toTrackId = 5L, successCount = 0, skipCount = 5),
        )
        assertEquals(1.0f, engine.transitionScore(2L, transitions), 1e-6f)
        val score4NoSkip = engine.transitionScore(4L, transitions)
        val score3WithSkip = engine.transitionScore(3L, transitions)
        assertEquals((4.1 / 10.1).toFloat(), score4NoSkip, 1e-5f)
        assertEquals(((4.1 / 10.1) * (5.0 / 6.0)).toFloat(), score3WithSkip, 1e-5f)
        assertTrue(score3WithSkip < score4NoSkip)

        // Candidate with 0 transitions does NOT falsely get 1.0, and repeated skips rank below unseen
        val scoreZero = engine.transitionScore(99L, transitions)
        val scoreSkippedOnly = engine.transitionScore(5L, transitions)
        assertEquals((0.1 / 10.1).toFloat(), scoreZero, 1e-5f)
        assertTrue(scoreSkippedOnly < scoreZero)

        // A single noisy transition (1 success, 20 skips) is penalized rather than normalized to 1.0
        val noisyOnly = listOf(
            TransitionRecord(fromTrackId = 1L, toTrackId = 7L, successCount = 1, skipCount = 20),
        )
        assertEquals((2.0 / 22.0).toFloat(), engine.transitionScore(7L, noisyOnly), 1e-5f)
    }

    @Test
    fun `activeQueueIds are excluded and empty pool falls back to least recently played`() {
        val engine = RecommendationEngine(Random(42))
        val now = 100L * dayMs
        val t1 = candidate(1L, lastPlayedAt = now - 10_000L)
        val t2 = candidate(2L, lastPlayedAt = now - 50_000L)
        val t3 = candidate(3L, lastPlayedAt = now - 20_000L)

        // When 1 and 2 are in activeQueueIds, only 3 can be picked
        val pick = engine.pickNext(
            RecommendationInput(
                candidates = listOf(t1, t2, t3),
                activeQueueIds = setOf(1L, 2L),
                recentPlayedTracks = emptyList(),
                currentTrack = t1,
                sessionTaste = null,
                timeBucketTaste = null,
                recentEvents90d = emptyList(),
                transitionsFromPrev = emptyList(),
                nowMs = now,
            ),
        )!!
        assertEquals(3L, pick.selected.id)
        assertFalse(pick.usedFallback)

        // When ALL tracks are in activeQueueIds, falls back to least-recently-played (t2)
        val fallbackPick = engine.pickNext(
            RecommendationInput(
                candidates = listOf(t1, t2, t3),
                activeQueueIds = setOf(1L, 2L, 3L),
                recentPlayedTracks = listOf(t1, t3, t2),
                currentTrack = t1,
                sessionTaste = null,
                timeBucketTaste = null,
                recentEvents90d = emptyList(),
                transitionsFromPrev = emptyList(),
                nowMs = now,
            ),
        )!!
        assertEquals(2L, fallbackPick.selected.id)
        assertTrue(fallbackPick.usedFallback)
    }

    @Test
    fun `small library cooldown scales safely and falls back when all eligible in cooldown`() {
        val engine = RecommendationEngine(Random(7))
        val now = 100L * dayMs
        // 2-track library: recentTrackLimit = min(15, max(1, 2/2)) = 1
        val t1 = candidate(1L, lastPlayedAt = now - 5_000L)
        val t2 = candidate(2L, lastPlayedAt = now - 60_000L)

        // t1 was played most recently (cooldown), t2 is NOT in cooldown -> t2 wins
        val pick = engine.pickNext(
            RecommendationInput(
                candidates = listOf(t1, t2),
                activeQueueIds = setOf(1L),
                recentPlayedTracks = listOf(t1),
                currentTrack = t1,
                sessionTaste = null,
                timeBucketTaste = null,
                recentEvents90d = emptyList(),
                transitionsFromPrev = emptyList(),
                nowMs = now,
            ),
        )!!
        assertEquals(2L, pick.selected.id)
        assertFalse(pick.usedFallback)

        // If the only eligible track (t2) is in recentTrackLimit=1 cooldown, all eligible are in cooldown -> fallback LRP
        val fallbackAllCooldown = engine.pickNext(
            RecommendationInput(
                candidates = listOf(t1, t2),
                activeQueueIds = setOf(1L),
                recentPlayedTracks = listOf(t2),
                currentTrack = t1,
                sessionTaste = null,
                timeBucketTaste = null,
                recentEvents90d = emptyList(),
                transitionsFromPrev = emptyList(),
                nowMs = now,
            ),
        )!!
        assertEquals(2L, fallbackAllCooldown.selected.id)
        assertTrue(fallbackAllCooldown.usedFallback)
    }

    @Test
    fun `80-20 rediscovery selects old high-affinity track and falls back cleanly when empty`() {
        val now = 100L * dayMs
        val session = TasteVectorRecord(
            key = "SESSION",
            vector = floatArrayOf(1f, 0f, 0f),
            featureVersion = 2,
            updatedAt = now - 60_000L,
        )
        val recentHigh = candidate(1L, vec = floatArrayOf(1f, 0f, 0f), lastPlayedAt = now - 1L * dayMs)
        val recentLow = candidate(2L, vec = floatArrayOf(0f, 1f, 0f), lastPlayedAt = now - 2L * dayMs)
        val oldHigh = candidate(3L, vec = floatArrayOf(0.95f, 0.31f, 0f), lastPlayedAt = now - 20L * dayMs)
        val oldLow = candidate(4L, vec = floatArrayOf(-1f, 0f, 0f), lastPlayedAt = now - 25L * dayMs)

        // Custom Random returning 0.90 (>= 0.80 triggers rediscovery) then 0.0 (first softmax item)
        val alwaysRediscover = object : Random() {
            override fun nextBits(bitCount: Int): Int = 0
            override fun nextDouble(): Double = 0.90
        }
        val engine = RecommendationEngine(alwaysRediscover)

        val pick = engine.pickNext(
            RecommendationInput(
                candidates = listOf(recentHigh, recentLow, oldHigh, oldLow),
                activeQueueIds = setOf(1L),
                recentPlayedTracks = listOf(recentHigh),
                currentTrack = recentHigh,
                sessionTaste = session,
                timeBucketTaste = null,
                recentEvents90d = emptyList(),
                transitionsFromPrev = emptyList(),
                nowMs = now,
            ),
        )!!
        assertTrue(pick.usedRediscovery)
        assertEquals(3L, pick.selected.id)

        // When no tracks qualify for rediscovery (>= 14 days), gracefully falls back to standard pool
        val noOldPick = engine.pickNext(
            RecommendationInput(
                candidates = listOf(recentHigh, recentLow),
                activeQueueIds = setOf(1L),
                recentPlayedTracks = listOf(recentHigh),
                currentTrack = recentHigh,
                sessionTaste = session,
                timeBucketTaste = null,
                recentEvents90d = emptyList(),
                transitionsFromPrev = emptyList(),
                nowMs = now,
            ),
        )!!
        assertFalse(noOldPick.usedRediscovery)
        assertEquals(2L, noOldPick.selected.id)
    }

    @Test
    fun `mood mix weights timeBucket higher than active session taste`() {
        val engine = RecommendationEngine(Random(1))
        val now = 100L * dayMs
        val sessionTrack = candidate(1L, vec = floatArrayOf(1f, 0f, 0f), genre = null, folder = "Music", lastPlayedAt = now - 120_000L, playCount = 3)
        val sessionAligned = candidate(2L, vec = floatArrayOf(0.95f, 0.3f, 0f), genre = null, folder = "Music", lastPlayedAt = now - 2L * dayMs, playCount = 3)
        val morningAligned = candidate(3L, vec = floatArrayOf(0f, 1f, 0f), genre = null, folder = "Music", lastPlayedAt = now - 2L * dayMs, playCount = 3)

        val sessionTaste = TasteVectorRecord("SESSION", floatArrayOf(1f, 0f, 0f), 2, now - 60_000L)
        val morningTaste = TasteVectorRecord("MORNING", floatArrayOf(0f, 1f, 0f), 2, now - dayMs)

        val radioScores = engine.scoreCandidates(
            RecommendationInput(
                candidates = listOf(sessionTrack, sessionAligned, morningAligned),
                activeQueueIds = setOf(1L),
                recentPlayedTracks = emptyList(),
                currentTrack = sessionTrack,
                sessionTaste = sessionTaste,
                timeBucketTaste = morningTaste,
                recentEvents90d = emptyList(),
                transitionsFromPrev = emptyList(),
                nowMs = now,
                mode = QueueMode.RADIO,
            ),
        )
        assertEquals(2L, radioScores.first().track.id)

        val moodMixScores = engine.scoreCandidates(
            RecommendationInput(
                candidates = listOf(sessionTrack, sessionAligned, morningAligned),
                activeQueueIds = setOf(1L),
                recentPlayedTracks = emptyList(),
                currentTrack = sessionTrack,
                sessionTaste = sessionTaste,
                timeBucketTaste = morningTaste,
                recentEvents90d = emptyList(),
                transitionsFromPrev = emptyList(),
                nowMs = now,
                mode = QueueMode.MOOD_MIX,
            ),
        )
        assertEquals(3L, moodMixScores.first().track.id)
    }

    @Test
    fun `single early skip keeps track rediscoverable while duplicate twins and multi-artist tokens respect cooldown`() {
        val engine = RecommendationEngine(Random(3))
        val now = 200L * dayMs
        val sharedVec = floatArrayOf(1f, 0f, 0f)
        val seed = candidate(1L, vec = sharedVec, artist = "KR\$NA, Seedhe Maut", genre = "People & Blogs", folder = "Music", title = "Collab Track", lastPlayedAt = now - 60_000L, playCount = 4)
        val oneSkipOld = candidate(2L, vec = floatArrayOf(0.95f, 0.31f, 0f), artist = "Artist 2", genre = "Music", folder = "Music", title = "Old Gem", lastPlayedAt = now - 20L * dayMs, playCount = 1)
        val sameArtistToken = candidate(3L, vec = floatArrayOf(0.9f, 0.4f, 0f), artist = "Seedhe Maut", genre = null, folder = "Music", title = "Solo Track", lastPlayedAt = now - 5L * dayMs, playCount = 2)
        val exactDupOfSeed = candidate(4L, vec = sharedVec, artist = "KR\$NA, Seedhe Maut", genre = null, folder = "Music/Armin", title = "Collab Track (Official Video)", lastPlayedAt = 0L, playCount = 0)
        val unplayedFresh = candidate(5L, vec = floatArrayOf(0.85f, 0.5f, 0f), artist = "Fresh Artist", genre = "People & Blogs", folder = "Music", title = "Unheard Song", lastPlayedAt = 0L, playCount = 0)

        // Single early skip on oneSkipOld must stay below rediscovery block threshold, whereas noisy YT genre adds zero meta similarity
        val events = listOf(PlayEventRecord(2L, now - 20L * dayMs, FeedbackKind.EARLY_SKIP.weight))
        val scored = engine.scoreCandidates(
            RecommendationInput(
                candidates = listOf(seed, oneSkipOld, sameArtistToken, exactDupOfSeed, unplayedFresh),
                activeQueueIds = setOf(1L),
                recentPlayedTracks = listOf(seed),
                currentTrack = seed,
                sessionTaste = TasteVectorRecord("SESSION", sharedVec, 2, now),
                timeBucketTaste = null,
                recentEvents90d = events,
                transitionsFromPrev = emptyList(),
                nowMs = now,
                mode = QueueMode.RADIO,
            ),
        )

        // Exact duplicate #4 of active track #1 must be excluded
        assertTrue(scored.none { it.track.id == 4L })
        // Overlapping artist token "Seedhe Maut" triggers artist cooldown (+0.25)
        val tokenScore = scored.first { it.track.id == 3L }
        assertTrue(tokenScore.cooldown >= 0.25f)
        // YouTube noise category "People & Blogs" must NOT give genre bonus
        val freshScore = scored.first { it.track.id == 5L }
        assertEquals(0.25f, freshScore.metaSimilarity, 1e-5f) // only duration match (+0.25)
        // Single early skip stays eligible in 14d rediscovery pool
        val rediscovery = engine.findRediscoveryPool(scored, now)
        assertTrue(rediscovery.any { it.track.id == 2L })
    }

    @Test
    fun `timeBucket maps hours accurately`() {
        assertEquals(TimeBucket.MORNING, TimeBucket.fromHour(7))
        assertEquals(TimeBucket.AFTERNOON, TimeBucket.fromHour(14))
        assertEquals(TimeBucket.EVENING, TimeBucket.fromHour(19))
        assertEquals(TimeBucket.LATE_NIGHT, TimeBucket.fromHour(23))
        assertEquals(TimeBucket.LATE_NIGHT, TimeBucket.fromHour(2))
    }
}
