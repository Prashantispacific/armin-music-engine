package com.armin.music.engine

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.sqrt

object VectorMath {
    const val EPSILON = 1e-6f
    const val NEUTRAL_SIMILARITY = 0.5f

    fun toByteArray(vector: FloatArray): ByteArray {
        val buffer = ByteBuffer.allocate(vector.size * 4).order(ByteOrder.LITTLE_ENDIAN)
        for (value in vector) {
            buffer.putFloat(value)
        }
        return buffer.array()
    }

    fun toFloatArray(bytes: ByteArray?): FloatArray? {
        if (bytes == null || bytes.isEmpty() || bytes.size % 4 != 0) {
            return null
        }
        val buffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        val arr = FloatArray(bytes.size / 4) { buffer.getFloat() }
        if (arr.any { !it.isFinite() }) {
            return null
        }
        return arr
    }

    fun dot(a: FloatArray, b: FloatArray): Float {
        var sum = 0.0
        for (i in a.indices) {
            sum += a[i].toDouble() * b[i].toDouble()
        }
        return sum.toFloat()
    }

    fun norm(vector: FloatArray): Float {
        var sumSq = 0.0
        for (v in vector) {
            sumSq += v.toDouble() * v.toDouble()
        }
        return sqrt(sumSq).toFloat()
    }

    fun l2Normalize(vector: FloatArray): FloatArray {
        if (vector.any { !it.isFinite() }) {
            return FloatArray(vector.size)
        }
        val n = norm(vector)
        if (n < EPSILON || n.isNaN() || n.isInfinite()) {
            return FloatArray(vector.size)
        }
        return FloatArray(vector.size) { i -> vector[i] / n }
    }

    fun l2NormalizeOrNull(vector: FloatArray): FloatArray? {
        if (vector.any { !it.isFinite() }) {
            return null
        }
        val n = norm(vector)
        if (n < EPSILON || n.isNaN() || n.isInfinite()) {
            return null
        }
        return FloatArray(vector.size) { i -> vector[i] / n }
    }

    /**
     * Maps cosine similarity from [-1, 1] to [0, 1].
     * Returns neutral 0.5f on null, empty, dimension mismatch, non-finite values, or near-zero norm.
     */
    fun safeCosineSimilarity(v: FloatArray?, u: FloatArray?): Float {
        if (v == null || u == null || v.isEmpty() || v.size != u.size) {
            return NEUTRAL_SIMILARITY
        }
        if (v.any { !it.isFinite() } || u.any { !it.isFinite() }) {
            return NEUTRAL_SIMILARITY
        }
        val nv = norm(v)
        val nu = norm(u)
        if (nv < EPSILON || nu < EPSILON || !nv.isFinite() || !nu.isFinite()) {
            return NEUTRAL_SIMILARITY
        }
        val cosine = (dot(v, u) / (nv * nu)).coerceIn(-1.0f, 1.0f)
        if (cosine.isNaN()) return NEUTRAL_SIMILARITY
        return ((cosine + 1.0f) / 2.0f).coerceIn(0.0f, 1.0f)
    }

    fun versionSafeSimilarity(
        v: FloatArray?,
        vVersion: Int,
        u: FloatArray?,
        uVersion: Int,
    ): Float {
        if (vVersion <= 0 || uVersion <= 0 || vVersion != uVersion) {
            return NEUTRAL_SIMILARITY
        }
        return safeCosineSimilarity(v, u)
    }

    /**
     * Positive EWMA update: s_next = normalize((1 - alpha) * s + alpha * v_played).
     */
    fun ewmaPositive(
        current: FloatArray?,
        played: FloatArray,
        alpha: Float,
    ): FloatArray? {
        val playedNorm = l2NormalizeOrNull(played) ?: return current
        if (current == null || current.size != playedNorm.size || norm(current) < EPSILON) {
            return playedNorm
        }
        val updated = FloatArray(current.size) { i ->
            (1.0f - alpha) * current[i] + alpha * playedNorm[i]
        }
        return l2NormalizeOrNull(updated) ?: current
    }

    /**
     * Negative EWMA update on early skip: s_next = normalize(s - beta * (v_skipped - s)).
     * Keeps previous s if norm(s_next) < 1e-6.
     */
    fun ewmaNegative(
        current: FloatArray?,
        skipped: FloatArray,
        beta: Float = 0.10f,
    ): FloatArray? {
        if (current == null || current.size != skipped.size) {
            return current
        }
        val currentNorm = l2NormalizeOrNull(current) ?: return current
        val skippedNorm = l2NormalizeOrNull(skipped) ?: return current
        val updated = FloatArray(currentNorm.size) { i ->
            currentNorm[i] - beta * (skippedNorm[i] - currentNorm[i])
        }
        return l2NormalizeOrNull(updated) ?: currentNorm
    }
}
