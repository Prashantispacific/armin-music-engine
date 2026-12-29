package com.armin.music.engine

import android.os.Bundle
import androidx.core.os.bundleOf
import com.armin.music.data.db.TrackEntity

data class TrackPlayReason(
    val mode: QueueMode = QueueMode.LIBRARY,
    val isAlgorithmPick: Boolean = false,
    val totalScore: Float = 0f,
    val sessionSimilarity: Float = 0.5f,
    val timeSimilarity: Float = 0.5f,
    val transitionScore: Float = 0f,
    val positiveAffinity: Float = 0f,
    val skipPenalty: Float = 0f,
    val metaSimilarity: Float = 0f,
    val usedRediscovery: Boolean = false,
    val usedFallback: Boolean = false,
    val featureVersion: Int = TrackEntity.FEATURE_VERSION_NONE,
    val seedTrackTitle: String? = null,
) {
    fun toExtras(): Bundle = bundleOf(
        KEY_PRESENT to true,
        KEY_MODE to mode.name,
        KEY_IS_ALGO to isAlgorithmPick,
        KEY_TOTAL_SCORE to totalScore,
        KEY_SESSION_SIM to sessionSimilarity,
        KEY_TIME_SIM to timeSimilarity,
        KEY_TRANSITION to transitionScore,
        KEY_POS_AFFINITY to positiveAffinity,
        KEY_SKIP_PENALTY to skipPenalty,
        KEY_META_SIM to metaSimilarity,
        KEY_REDISCOVERY to usedRediscovery,
        KEY_FALLBACK to usedFallback,
        KEY_FEATURE_VERSION to featureVersion,
        KEY_SEED_TITLE to seedTrackTitle,
    )

    companion object {
        private const val KEY_PRESENT = "armin_reason_present"
        private const val KEY_MODE = "armin_reason_mode"
        private const val KEY_IS_ALGO = "armin_reason_is_algo"
        private const val KEY_TOTAL_SCORE = "armin_reason_score"
        private const val KEY_SESSION_SIM = "armin_reason_session"
        private const val KEY_TIME_SIM = "armin_reason_time"
        private const val KEY_TRANSITION = "armin_reason_transition"
        private const val KEY_POS_AFFINITY = "armin_reason_affinity"
        private const val KEY_SKIP_PENALTY = "armin_reason_skip"
        private const val KEY_META_SIM = "armin_reason_meta"
        private const val KEY_REDISCOVERY = "armin_reason_rediscovery"
        private const val KEY_FALLBACK = "armin_reason_fallback"
        private const val KEY_FEATURE_VERSION = "armin_reason_feature_ver"
        private const val KEY_SEED_TITLE = "armin_reason_seed_title"

        fun fromExtras(extras: Bundle?): TrackPlayReason? {
            if (extras == null || !extras.getBoolean(KEY_PRESENT, false)) return null
            val modeName = extras.getString(KEY_MODE) ?: QueueMode.LIBRARY.name
            val mode = runCatching { QueueMode.valueOf(modeName) }.getOrDefault(QueueMode.LIBRARY)
            return TrackPlayReason(
                mode = mode,
                isAlgorithmPick = extras.getBoolean(KEY_IS_ALGO, false),
                totalScore = extras.getFloat(KEY_TOTAL_SCORE, 0f),
                sessionSimilarity = extras.getFloat(KEY_SESSION_SIM, 0.5f),
                timeSimilarity = extras.getFloat(KEY_TIME_SIM, 0.5f),
                transitionScore = extras.getFloat(KEY_TRANSITION, 0f),
                positiveAffinity = extras.getFloat(KEY_POS_AFFINITY, 0f),
                skipPenalty = extras.getFloat(KEY_SKIP_PENALTY, 0f),
                metaSimilarity = extras.getFloat(KEY_META_SIM, 0f),
                usedRediscovery = extras.getBoolean(KEY_REDISCOVERY, false),
                usedFallback = extras.getBoolean(KEY_FALLBACK, false),
                featureVersion = extras.getInt(KEY_FEATURE_VERSION, TrackEntity.FEATURE_VERSION_NONE),
                seedTrackTitle = extras.getString(KEY_SEED_TITLE),
            )
        }
    }
}
