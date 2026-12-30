package com.armin.music.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FeatureSpaceCalibratorTest {
    @Test
    fun `calibrator expands cone-compressed Bliss vectors while bypassing centered or small libraries`() {
        // Synthetic biased vectors pointing in a narrow cone (simulating real Bliss v2 output)
        val coneVectors = listOf(
            VectorMath.l2Normalize(floatArrayOf(1.0f, 1.0f, 0.25f, 0.0f)),
            VectorMath.l2Normalize(floatArrayOf(1.0f, 1.0f, 0.20f, 0.05f)),
            VectorMath.l2Normalize(floatArrayOf(1.0f, 1.0f, -0.20f, 0.0f)),
            VectorMath.l2Normalize(floatArrayOf(1.0f, 1.0f, -0.25f, -0.05f)),
        )
        val rawSimOpposite = VectorMath.safeCosineSimilarity(coneVectors[0], coneVectors[3])
        assertTrue("Expected raw cone similarity > 0.90, got $rawSimOpposite", rawSimOpposite > 0.90f)

        val model = FeatureSpaceCalibrator.fit(featureVersion = 2, vectors = coneVectors)
        assertNotNull(model)

        val cal0 = model!!.transform(coneVectors[0])!!
        val cal1 = model.transform(coneVectors[1])!!
        val cal3 = model.transform(coneVectors[3])!!

        assertEquals(1.0f, VectorMath.norm(cal0), 1e-5f)
        assertTrue(
            "Same-side pair must be similar (${VectorMath.safeCosineSimilarity(cal0, cal1)})",
            VectorMath.safeCosineSimilarity(cal0, cal1) > 0.70f,
        )
        assertTrue(
            "Opposite residuals must separate cleanly (${VectorMath.safeCosineSimilarity(cal0, cal3)})",
            VectorMath.safeCosineSimilarity(cal0, cal3) < 0.30f,
        )

        // Zero-centered synthetic vectors do not trigger unneeded calibration
        val centeredVectors = listOf(
            floatArrayOf(1f, 0f, 0f),
            floatArrayOf(-1f, 0f, 0f),
            floatArrayOf(0f, 1f, 0f),
            floatArrayOf(0f, -1f, 0f),
        )
        assertNull(FeatureSpaceCalibrator.fit(featureVersion = 2, vectors = centeredVectors))

        // Libraries smaller than MIN_LIBRARY_SIZE stay uncalibrated
        assertNull(FeatureSpaceCalibrator.fit(featureVersion = 2, vectors = coneVectors.take(3)))
    }

    @Test
    fun `metadata normalizer parses multi-artists and strips generic YT genres and folders`() {
        assertNull(TrackMetadataNormalizer.cleanGenre("People & Blogs"))
        assertNull(TrackMetadataNormalizer.cleanGenre("Music"))
        assertNull(TrackMetadataNormalizer.cleanGenre("Autos & Vehicles"))
        assertEquals("Hip-Hop", TrackMetadataNormalizer.cleanGenre("  Hip-Hop "))

        assertFalse(TrackMetadataNormalizer.isMeaningfulFolder("Music"))
        assertFalse(TrackMetadataNormalizer.isMeaningfulFolder("Music/Armin"))
        assertTrue(TrackMetadataNormalizer.isMeaningfulFolder("Music/GymMix"))

        val collab = TrackMetadataNormalizer.parseArtists("KR\$NA x Seedhe Maut feat. Raftaar - Topic")
        assertTrue("kr\$na" in collab)
        assertTrue("seedhe maut" in collab)
        assertTrue("raftaar" in collab)

        assertEquals(
            "fillet mignion - kr\$na",
            TrackMetadataNormalizer.canonicalTitle("FILLET MIGNION - KR\$NA (Official Video) [HD]"),
        )
    }
}
