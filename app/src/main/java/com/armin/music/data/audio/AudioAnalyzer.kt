package com.armin.music.data.audio

import com.armin.music.data.db.TrackEntity

data class AudioAnalysisResult(
    val featureVersion: Int,
    val vector: FloatArray,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is AudioAnalysisResult) return false
        return featureVersion == other.featureVersion && vector.contentEquals(other.vector)
    }

    override fun hashCode(): Int {
        var result = featureVersion
        result = 31 * result + vector.contentHashCode()
        return result
    }
}

interface AudioAnalyzer {
    val featureVersion: Int
    suspend fun analyze(track: TrackEntity): AudioAnalysisResult?
}
