package com.armin.music.engine

import kotlin.math.max
import kotlin.math.roundToLong
import kotlin.math.sqrt

/**
 * Fits a per-dimension damped z-score projection across tracks of a single featureVersion
 * when vectors exhibit directional DC cone compression (as in raw Bliss v2 features).
 * Already zero-centered or synthetic unit vectors pass through uncalibrated.
 */
data class CalibrationModel(
    val featureVersion: Int,
    val dimensions: Int,
    val mean: FloatArray,
    val scale: FloatArray,
    val trackCount: Int,
    val signatureHash: Long,
) {
    fun transform(rawVector: FloatArray?): FloatArray? {
        if (rawVector == null || rawVector.size != dimensions) return null
        if (rawVector.any { !it.isFinite() }) return null
        val calibrated = FloatArray(dimensions) { d ->
            (rawVector[d] - mean[d]) / scale[d]
        }
        return VectorMath.l2NormalizeOrNull(calibrated)
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is CalibrationModel) return false
        return featureVersion == other.featureVersion &&
            dimensions == other.dimensions &&
            trackCount == other.trackCount &&
            signatureHash == other.signatureHash &&
            mean.contentEquals(other.mean) &&
            scale.contentEquals(other.scale)
    }

    override fun hashCode(): Int {
        var result = featureVersion
        result = 31 * result + dimensions
        result = 31 * result + trackCount
        result = 31 * result + signatureHash.hashCode()
        result = 31 * result + mean.contentHashCode()
        result = 31 * result + scale.contentHashCode()
        return result
    }
}

object FeatureSpaceCalibrator {
    const val MIN_LIBRARY_SIZE = 4
    const val MIN_DC_OFFSET_NORM = 0.40f
    const val STD_FLOOR_RATIO = 0.35f

    fun fit(
        featureVersion: Int,
        vectors: List<FloatArray>,
        minDcNorm: Float = MIN_DC_OFFSET_NORM,
    ): CalibrationModel? {
        if (featureVersion <= 0 || vectors.size < MIN_LIBRARY_SIZE) return null

        val nonEmpty = vectors.filter { vec ->
            vec.isNotEmpty() && vec.all { it.isFinite() } && VectorMath.norm(vec) >= VectorMath.EPSILON
        }
        if (nonEmpty.size < MIN_LIBRARY_SIZE) return null

        val modalDims = nonEmpty
            .groupingBy { it.size }
            .eachCount()
            .maxByOrNull { it.value }
            ?.key ?: return null

        val valid = nonEmpty.filter { it.size == modalDims }
        if (valid.size < MIN_LIBRARY_SIZE) return null

        val n = valid.size.toDouble()
        val meanDouble = DoubleArray(modalDims)
        for (vec in valid) {
            for (d in 0 until modalDims) {
                meanDouble[d] += vec[d].toDouble()
            }
        }
        for (d in 0 until modalDims) {
            meanDouble[d] /= n
        }

        val mean = FloatArray(modalDims) { d -> meanDouble[d].toFloat() }
        val dcNorm = VectorMath.norm(mean)
        if (!dcNorm.isFinite() || dcNorm < minDcNorm) {
            return null
        }

        val stds = FloatArray(modalDims)
        for (d in 0 until modalDims) {
            var varSum = 0.0
            val m = meanDouble[d]
            for (vec in valid) {
                val diff = vec[d].toDouble() - m
                varSum += diff * diff
            }
            stds[d] = sqrt(varSum / n).toFloat()
        }

        val positiveStds = stds.filter { it > VectorMath.EPSILON }.sorted()
        val medianStd = if (positiveStds.isNotEmpty()) {
            positiveStds[positiveStds.size / 2]
        } else {
            1.0f
        }
        val floor = max(VectorMath.EPSILON, STD_FLOOR_RATIO * medianStd)
        val scale = FloatArray(modalDims) { d ->
            if (positiveStds.isEmpty()) 1.0f else max(stds[d], floor)
        }

        var hash = 17L
        hash = 31L * hash + featureVersion
        hash = 31L * hash + modalDims
        hash = 31L * hash + valid.size
        for (d in 0 until modalDims) {
            hash = 31L * hash + (mean[d] * 10_000f).roundToLong()
            hash = 31L * hash + (scale[d] * 10_000f).roundToLong()
        }

        return CalibrationModel(
            featureVersion = featureVersion,
            dimensions = modalDims,
            mean = mean,
            scale = scale,
            trackCount = valid.size,
            signatureHash = hash,
        )
    }
}
