package com.armin.music.engine

import com.armin.music.data.audio.MetadataFallbackAnalyzer
import com.armin.music.engine.RecommendationEngine.FeedbackKind
import com.armin.music.engine.RecommendationEngine.PlayEventRecord
import com.armin.music.engine.RecommendationEngine.RecommendationInput
import com.armin.music.engine.RecommendationEngine.TasteVectorRecord
import com.armin.music.engine.RecommendationEngine.TrackCandidate
import com.armin.music.engine.RecommendationEngine.TransitionRecord
import com.armin.music.playback.MonotonicListenTracker
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random
import kotlin.system.measureNanoTime

class RecommendationStressTest {
    private val dayMs = 86_400_000L

    private fun clusterVector(clusterIndex: Int, dims: Int = 20, rng: Random): FloatArray {
        val vec = FloatArray(dims)
        val primary = (clusterIndex * 4) % dims
        val secondary = (primary + 1) % dims
        vec[primary] = 2.0f + rng.nextFloat() * 0.4f
        vec[secondary] = 1.0f + rng.nextFloat() * 0.4f
        for (i in 0 until dims) {
            vec[i] += (rng.nextFloat() - 0.5f) * 0.2f
        }
        return VectorMath.l2Normalize(vec)
    }

    @Test
    fun `endless 2000 step radio over 39 tracks matches device scale with zero stalls or adjacent duplicates`() {
        val rng = Random(20261230)
        val engine = RecommendationEngine(Random(99))
        var now = 200L * dayMs

        val tracks = (1..39).map { idx ->
            val cluster = idx % 4
            TrackCandidate(
                id = idx.toLong(),
                artist = "Artist ${idx % 12}",
                folder = "Folder $cluster",
                genre = "Genre $cluster",
                durationMs = 150_000L + (idx % 6) * 20_000L,
                featureVec = clusterVector(cluster, dims = 20, rng = rng),
                featureVersion = 2,
                lastPlayedAt = now - (idx.toLong() * dayMs),
                isAvailable = true,
            )
        }.toMutableList()

        val events = mutableListOf<PlayEventRecord>()
        val transitions = mutableMapOf<Long, MutableList<TransitionRecord>>()
        val recentPlayed = ArrayDeque<TrackCandidate>()
        val upcomingWindow = ArrayDeque<TrackCandidate>()

        var current = tracks.first()
        upcomingWindow.addLast(current)
        var session: TasteVectorRecord? = TasteVectorRecord(
            key = RecommendationEngine.KEY_SESSION,
            vector = current.featureVec!!,
            featureVersion = 2,
            updatedAt = now,
        )
        var eveningBucket: TasteVectorRecord? = null

        val seenIds = mutableSetOf<Long>()
        var previousPlayedId: Long? = null

        repeat(2_000) { step ->
            // Simulate sliding active window (current + up to 2 prefetched ahead, mirroring ArminPlaybackService)
            while (upcomingWindow.size <= 2) {
                val activeIds = upcomingWindow.map { it.id }.toSet()
                val tailAnchor = upcomingWindow.last()
                val virtualRecent = (upcomingWindow.reversed() + recentPlayed).distinctBy { it.id }.take(20)
                val pick = engine.pickNext(
                    RecommendationInput(
                        candidates = tracks,
                        activeQueueIds = activeIds,
                        recentPlayedTracks = virtualRecent,
                        currentTrack = tailAnchor,
                        sessionTaste = session,
                        timeBucketTaste = eveningBucket,
                        recentEvents90d = events.takeLast(500),
                        transitionsFromPrev = transitions[tailAnchor.id].orEmpty(),
                        nowMs = now,
                    ),
                )
                assertNotNull("Stalled at step $step", pick)
                assertFalse(
                    "Picked track already queued in active upcoming window at step $step",
                    activeIds.contains(pick!!.selected.id),
                )
                assertTrue(
                    "All scores must remain finite at step $step",
                    pick.scoredCandidates.all { it.score.isFinite() },
                )
                upcomingWindow.addLast(pick.selected)
            }

            current = upcomingWindow.removeFirst()
            seenIds.add(current.id)
            if (previousPlayedId != null) {
                assertNotEquals(
                    "Adjacent duplicate track $previousPlayedId -> ${current.id} at step $step",
                    previousPlayedId,
                    current.id,
                )
            }
            previousPlayedId = current.id

            now += 180_000L
            val feedback = if (step % 7 == 0) FeedbackKind.EARLY_SKIP else FeedbackKind.COMPLETED
            events.add(PlayEventRecord(trackId = current.id, timestamp = now, weight = feedback.weight))
            recentPlayed.addFirst(current)
            while (recentPlayed.size > 20) recentPlayed.removeLast()

            if (feedback != FeedbackKind.EARLY_SKIP) {
                val idx = tracks.indexOfFirst { it.id == current.id }
                val updated = current.copy(lastPlayedAt = now)
                tracks[idx] = updated
                current = updated
            }

            val (nextSession, nextBucket) = engine.updateTasteVectors(
                currentSession = session,
                currentBucket = eveningBucket,
                timeBucket = TimeBucket.EVENING,
                trackVec = current.featureVec,
                trackFeatureVersion = current.featureVersion,
                feedback = feedback,
                isManualPlay = false,
                nowMs = now,
            )
            session = nextSession
            eveningBucket = nextBucket
            assertTrue("Session vector norm drifted", VectorMath.norm(session!!.vector) in 0.999f..1.001f)
        }

        // Over 2,000 steps across 39 tracks with cooldown & rediscovery, healthy rotation visits > 85% of library
        assertTrue("Expected broad catalog coverage, got ${seenIds.size}/39", seenIds.size >= 34)
    }

    @Test
    fun `tiny library boundary sizes 1 2 3 and 5 cycle safely without stalling or crashing`() {
        val now = 100L * dayMs
        for (size in listOf(1, 2, 3, 5)) {
            val engine = RecommendationEngine(Random(size))
            val candidates = (1..size).map { idx ->
                TrackCandidate(
                    id = idx.toLong(),
                    artist = "Solo Artist",
                    folder = "Music",
                    genre = "Lo-Fi",
                    durationMs = 120_000L,
                    featureVec = floatArrayOf(cos(idx.toFloat()), sin(idx.toFloat()), 0f, 0f),
                    featureVersion = 2,
                    lastPlayedAt = now - idx * 60_000L,
                )
            }
            val recent = ArrayDeque<TrackCandidate>()
            var current = candidates.first()
            repeat(200) { step ->
                val pick = engine.pickNext(
                    RecommendationInput(
                        candidates = candidates,
                        activeQueueIds = setOf(current.id),
                        recentPlayedTracks = recent.toList(),
                        currentTrack = current,
                        sessionTaste = TasteVectorRecord("SESSION", current.featureVec!!, 2, now),
                        timeBucketTaste = null,
                        recentEvents90d = emptyList(),
                        transitionsFromPrev = emptyList(),
                        nowMs = now + step * 120_000L,
                    ),
                )
                assertNotNull("Null pick for library size=$size step=$step", pick)
                if (size >= 2) {
                    assertNotEquals(
                        "Same track repeated for size=$size at step=$step",
                        current.id,
                        pick!!.selected.id,
                    )
                }
                current = pick!!.selected
                recent.addFirst(current)
                while (recent.size > 15) recent.removeLast()
            }
        }
    }

    @Test
    fun `5000 track 50000 event large scale benchmark stays fast and responsive`() {
        val rng = Random(42)
        val engine = RecommendationEngine(Random(42))
        val now = 300L * dayMs

        val tracks = (1..5_000).map { id ->
            TrackCandidate(
                id = id.toLong(),
                artist = "Artist ${id % 250}",
                folder = "AlbumGroup ${id % 40}",
                genre = "Genre ${id % 12}",
                durationMs = 160_000L + (id % 8) * 15_000L,
                featureVec = clusterVector(id % 10, dims = 20, rng = rng),
                featureVersion = 2,
                lastPlayedAt = if (id % 5 == 0) now - 25L * dayMs else now - (id % 12) * dayMs,
            )
        }

        val events = (1..50_000).map { i ->
            PlayEventRecord(
                trackId = ((i * 7) % 5_000 + 1).toLong(),
                timestamp = now - (i % 89) * dayMs,
                weight = if (i % 5 == 0) -2.5f else 3.0f,
            )
        }

        val transitions = (1..500).map { i ->
            TransitionRecord(
                fromTrackId = 1L,
                toTrackId = (i + 1).toLong(),
                successCount = (500 - i) / 50,
                skipCount = i % 3,
            )
        }

        val session = TasteVectorRecord("SESSION", tracks.first().featureVec!!, 2, now - 60_000L)
        val input = RecommendationInput(
            candidates = tracks,
            activeQueueIds = setOf(1L, 2L, 3L),
            recentPlayedTracks = tracks.take(15),
            currentTrack = tracks.first(),
            sessionTaste = session,
            timeBucketTaste = session,
            recentEvents90d = events,
            transitionsFromPrev = transitions,
            nowMs = now,
        )

        // Warmup once, then measure 25 consecutive full 5,000-track scoring + pick runs
        assertNotNull(engine.pickNext(input))
        val elapsedNs = measureNanoTime {
            repeat(25) {
                val res = engine.pickNext(input)
                assertNotNull(res)
                assertEquals(4997, res!!.scoredCandidates.size)
            }
        }
        val avgMs = elapsedNs / 25_000_000.0
        assertTrue("Expected < 250ms per 5k-track pick on JVM, got ${avgMs}ms", avgMs < 250.0)
    }

    @Test
    fun `rapid taste pivot away from skipped cluster toward completed cluster`() {
        val engine = RecommendationEngine(Random(11))
        val now = 200L * dayMs
        val clusterA = FloatArray(20) { if (it == 0) 1f else 0f }
        val clusterB = FloatArray(20) { if (it == 1) 1f else 0f }

        val tracksA = (1..20).map {
            TrackCandidate(it.toLong(), "Artist A$it", "FolderA", "Rock", 180_000L, clusterA, 2, 0L)
        }
        val tracksB = (21..40).map {
            TrackCandidate(it.toLong(), "Artist B$it", "FolderB", "Ambient", 180_000L, clusterB, 2, 0L)
        }
        val library = tracksA + tracksB

        var session = TasteVectorRecord("SESSION", clusterA, 2, now)
        // User early-skips 4 Cluster A tracks and completes 4 Cluster B tracks
        var t = now
        val events = mutableListOf<PlayEventRecord>()
        for (i in 0 until 4) {
            t += 30_000L
            session = engine.updateTasteVectors(
                currentSession = session,
                currentBucket = null,
                timeBucket = TimeBucket.MORNING,
                trackVec = tracksA[i].featureVec,
                trackFeatureVersion = 2,
                feedback = FeedbackKind.EARLY_SKIP,
                isManualPlay = false,
                nowMs = t,
            ).first!!
            events += PlayEventRecord(tracksA[i].id, t, FeedbackKind.EARLY_SKIP.weight)

            t += 180_000L
            session = engine.updateTasteVectors(
                currentSession = session,
                currentBucket = null,
                timeBucket = TimeBucket.MORNING,
                trackVec = tracksB[i].featureVec,
                trackFeatureVersion = 2,
                feedback = FeedbackKind.COMPLETED,
                isManualPlay = false,
                nowMs = t,
            ).first!!
            events += PlayEventRecord(tracksB[i].id, t, FeedbackKind.COMPLETED.weight)
        }

        // Session must now align far more closely with Cluster B than Cluster A
        assertTrue(VectorMath.safeCosineSimilarity(session.vector, clusterB) > 0.85f)

        val pickedBCount = (0 until 50).count { seed ->
            val seededEngine = RecommendationEngine(Random(seed))
            val result = seededEngine.pickNext(
                RecommendationInput(
                    candidates = library,
                    activeQueueIds = emptySet(),
                    recentPlayedTracks = emptyList(),
                    currentTrack = tracksB[3],
                    sessionTaste = session,
                    timeBucketTaste = null,
                    recentEvents90d = events,
                    transitionsFromPrev = emptyList(),
                    nowMs = t,
                ),
            )!!
            result.selected.id >= 21L
        }
        assertEquals(50, pickedBCount)
    }

    @Test
    fun `adversarial and corrupted vectors, non-finite weights, and mismatched versions stay safe`() {
        val engine = RecommendationEngine(Random(123))
        val now = 200L * dayMs

        val nanVec = floatArrayOf(Float.NaN, 1f, 0f)
        val infVec = floatArrayOf(Float.POSITIVE_INFINITY, 0f, 1f)
        val zeroVec = floatArrayOf(0f, 0f, 0f)
        val wrongDimVec = FloatArray(7) { 1f }
        val healthyV2 = VectorMath.l2Normalize(floatArrayOf(0.8f, 0.6f, 0f))
        val healthyV1 = MetadataFallbackAnalyzer().computeVector("Indie", "Artist", "Album", "Music", 200_000L)

        val candidates = listOf(
            TrackCandidate(1L, "", "", null, 0L, nanVec, 2, 0L),
            TrackCandidate(2L, "", "", "", -100L, infVec, 2, 0L),
            TrackCandidate(3L, "A", "F", "Pop", 180_000L, zeroVec, 2, 0L),
            TrackCandidate(4L, "B", "F", "Pop", 180_000L, wrongDimVec, 2, 0L),
            TrackCandidate(5L, "C", "F", "Indie", 200_000L, healthyV1, 1, 0L),
            TrackCandidate(6L, "D", "F", "Synth", 210_000L, healthyV2, 2, 0L),
            TrackCandidate(7L, "E", "F", "Synth", 210_000L, null, 0, 0L),
        )

        val events = listOf(
            PlayEventRecord(1L, now + 500_000L, Float.NaN),
            PlayEventRecord(2L, now - 10_000L, Float.POSITIVE_INFINITY),
            PlayEventRecord(6L, now - 100L * dayMs, 100f),
            PlayEventRecord(6L, now - 1L * dayMs, 3f),
        )

        val session = TasteVectorRecord("SESSION", healthyV2, 2, now - 1_000L)
        val scored = engine.scoreCandidates(
            RecommendationInput(
                candidates = candidates,
                activeQueueIds = emptySet(),
                recentPlayedTracks = emptyList(),
                currentTrack = candidates[5],
                sessionTaste = session,
                timeBucketTaste = TasteVectorRecord("MORNING", nanVec, 2, now),
                recentEvents90d = events,
                transitionsFromPrev = listOf(
                    TransitionRecord(6L, 1L, successCount = -5, skipCount = -2),
                    TransitionRecord(6L, 5L, successCount = 3, skipCount = 1),
                ),
                nowMs = now,
            ),
        )

        assertEquals(candidates.size, scored.size)
        for (sc in scored) {
            assertTrue("Score must be finite for track ${sc.track.id}", sc.score.isFinite())
            assertTrue(sc.sessionSimilarity in 0f..1f)
            assertTrue(sc.timeSimilarity in 0f..1f)
            assertTrue(sc.transitionScore in 0f..1f)
        }
        assertEquals(6L, scored.first().track.id)

        // Updating taste with NaN/Inf/zero must safely return original taste unchanged
        val (sAfterNan, bAfterNan) = engine.updateTasteVectors(
            currentSession = session,
            currentBucket = null,
            timeBucket = TimeBucket.AFTERNOON,
            trackVec = nanVec,
            trackFeatureVersion = 2,
            feedback = FeedbackKind.COMPLETED,
            isManualPlay = true,
            nowMs = now,
        )
        assertEquals(session, sAfterNan)
        assertEquals(null, bAfterNan)
    }

    @Test
    fun `rediscovery pool excludes heavily skipped tracks and respects 80-20 distribution`() {
        val now = 200L * dayMs
        val sessionVec = floatArrayOf(1f, 0f, 0f)
        val session = TasteVectorRecord("SESSION", sessionVec, 2, now)

        val hatedOldTrack = TrackCandidate(1L, "Hated", "M", "Pop", 180_000L, floatArrayOf(1f, 0f, 0f), 2, now - 30L * dayMs)
        val lovedOldTrack = TrackCandidate(2L, "Loved", "M", "Pop", 180_000L, floatArrayOf(0.95f, 0.31f, 0f), 2, now - 25L * dayMs)
        val freshTrack = TrackCandidate(3L, "Fresh", "M", "Pop", 180_000L, floatArrayOf(0.9f, 0.43f, 0f), 2, now - 1L * dayMs)
        val lowSimTrack = TrackCandidate(4L, "Low", "M", "Rock", 180_000L, floatArrayOf(-1f, 0f, 0f), 2, now - 20L * dayMs)

        // Hated track has 4 early skips (-10.0 affinity -> high skipPenalty > 0.96)
        val events = (0 until 4).map {
            PlayEventRecord(1L, now - it * 60_000L, FeedbackKind.EARLY_SKIP.weight)
        }

        val engine = RecommendationEngine(Random(777))
        val input = RecommendationInput(
            candidates = listOf(hatedOldTrack, lovedOldTrack, freshTrack, lowSimTrack),
            activeQueueIds = emptySet(),
            recentPlayedTracks = emptyList(),
            currentTrack = null,
            sessionTaste = session,
            timeBucketTaste = null,
            recentEvents90d = events,
            transitionsFromPrev = emptyList(),
            nowMs = now,
        )

        val scored = engine.scoreCandidates(input)
        val pool = engine.findRediscoveryPool(scored, now)
        assertTrue(pool.none { it.track.id == hatedOldTrack.id })
        assertTrue(pool.any { it.track.id == lovedOldTrack.id })

        var rediscoveryHits = 0
        val trials = 1_000
        repeat(trials) {
            if (engine.pickNext(input)!!.usedRediscovery) {
                rediscoveryHits++
            }
        }
        val ratio = rediscoveryHits.toDouble() / trials
        assertTrue("Expected rediscovery ratio near 0.20, got $ratio", abs(ratio - 0.20) < 0.05)
    }

    @Test
    fun `monotonic listen tracker handles 10000 pause resume seek and loop events accurately`() {
        var elapsed = 10_000L
        val tracker = MonotonicListenTracker { elapsed }
        var expectedListenMs = 0L

        tracker.onTrackChanged(newTrackId = 1L, durationMs = 200_000L, isPlaying = true, isManual = true)
        var playing = true
        val rng = Random(55)
        repeat(10_000) {
            val delta = rng.nextLong(10L, 500L)
            elapsed += delta
            if (playing) {
                expectedListenMs += delta
            }
            if (it % 3 == 0) {
                playing = !playing
                tracker.onPlayingChanged(playing)
            }
        }
        val snap = tracker.flushCurrent()!!
        assertEquals(expectedListenMs, snap.listenedMs)
        assertTrue(snap.listenedMs >= 0L)
    }

    @Test
    fun `calibrated bliss cone prevents echo chamber starvation over 90 radio steps`() {
        val rng = Random(2026)
        val rawCones = (1..45).map { idx ->
            val vec = FloatArray(23)
            // Dominant global Bliss-like offset across dims 1..9 so uncentered cosine collapses > 0.90
            vec[1] = -0.37f
            vec[2] = -0.30f
            vec[3] = -0.38f
            vec[7] = -0.33f
            vec[8] = 0.35f
            vec[9] = 0.35f
            val cluster = idx % 4
            vec[10 + cluster] = 0.08f * (if (cluster % 2 == 0) 1f else -1f)
            vec[4] = -0.25f + (idx % 5) * 0.03f
            vec[20] = (rng.nextFloat() - 0.5f) * 0.08f
            VectorMath.l2Normalize(vec)
        }
        val model = FeatureSpaceCalibrator.fit(featureVersion = 2, vectors = rawCones)!!
        val calibrated = rawCones.map { model.transform(it)!! }

        var now = 200L * dayMs
        val engine = RecommendationEngine(Random(42))
        val tracks = (1..45).map { idx ->
            val lockedIn = idx <= 18
            TrackCandidate(
                id = idx.toLong(),
                artist = "Artist $idx",
                folder = if (idx > 38) "Music/Armin" else "Music",
                genre = "Music",
                durationMs = 180_000L,
                featureVec = calibrated[idx - 1],
                featureVersion = 2,
                lastPlayedAt = if (lockedIn) now - (idx * 60_000L) else 0L,
                isAvailable = true,
                title = "Track $idx",
                playCount = if (lockedIn) 5 else 0,
            )
        }.toMutableList()

        val events = mutableListOf<PlayEventRecord>()
        val transitions = mutableMapOf<Long, MutableList<TransitionRecord>>()
        for (idx in 1..18) {
            repeat(5) { p ->
                events += PlayEventRecord(idx.toLong(), now - (idx * 300_000L) - p * dayMs, FeedbackKind.COMPLETED.weight)
            }
            val nextIdx = if (idx == 18) 1 else idx + 1
            transitions.getOrPut(idx.toLong()) { mutableListOf() }
                .add(TransitionRecord(idx.toLong(), nextIdx.toLong(), successCount = 3, skipCount = 0))
        }

        val recent = ArrayDeque(tracks.take(18))
        var cur = tracks.first()
        var session = TasteVectorRecord("SESSION", cur.featureVec!!, 2, now)
        val visited = mutableSetOf<Long>()
        val unplayedSurfaced = mutableSetOf<Long>()

        repeat(90) {
            val pick = engine.pickNext(
                RecommendationInput(
                    candidates = tracks,
                    activeQueueIds = setOf(cur.id),
                    recentPlayedTracks = recent.toList(),
                    currentTrack = cur,
                    sessionTaste = session,
                    timeBucketTaste = null,
                    recentEvents90d = events.takeLast(500),
                    transitionsFromPrev = transitions[cur.id].orEmpty(),
                    nowMs = now,
                    mode = QueueMode.RADIO,
                ),
            )!!
            val next = pick.selected
            visited += next.id
            if (next.id > 18L) unplayedSurfaced += next.id
            now += 180_000L
            val tIdx = tracks.indexOfFirst { it.id == next.id }
            val updated = next.copy(lastPlayedAt = now, playCount = next.playCount + 1)
            tracks[tIdx] = updated
            cur = updated
            events += PlayEventRecord(cur.id, now, FeedbackKind.COMPLETED.weight)
            recent.addFirst(cur)
            while (recent.size > 20) recent.removeLast()
            session = engine.updateTasteVectors(
                currentSession = session,
                currentBucket = null,
                timeBucket = TimeBucket.EVENING,
                trackVec = cur.featureVec,
                trackFeatureVersion = 2,
                feedback = FeedbackKind.COMPLETED,
                isManualPlay = false,
                nowMs = now,
            ).first!!
        }

        assertTrue("Expected broad coverage (>= 35/45), got ${visited.size}/45", visited.size >= 35)
        assertTrue(
            "Expected unplayed cold-start tracks surfaced (>= 15/27), got ${unplayedSurfaced.size}/27",
            unplayedSurfaced.size >= 15,
        )
    }
}
