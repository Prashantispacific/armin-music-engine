package com.armin.music.worker

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.armin.music.ArminApplication
import com.armin.music.data.audio.AudioAnalyzer
import com.armin.music.data.audio.BlissAudioAnalyzer
import com.armin.music.data.db.TrackEntity
import com.armin.music.engine.VectorMath
import kotlinx.coroutines.delay
import java.util.concurrent.TimeUnit

class AnalyzeLibraryWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        if (!BlissAudioAnalyzer.isNativeLoaded) {
            return Result.success()
        }

        val container = (applicationContext as ArminApplication).container
        val trackDao = container.trackDao
        val analyzer: AudioAnalyzer = container.blissAudioAnalyzer

        val prefs = applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        if (!prefs.getBoolean(KEY_WAV_FALLBACK_RETRY_V1, false)) {
            trackDao.resetFailedAnalysis()
            prefs.edit().putBoolean(KEY_WAV_FALLBACK_RETRY_V1, true).apply()
        }

        while (!isStopped) {
            val batch = trackDao.getPendingAnalysisTracks(
                targetVersion = TrackEntity.FEATURE_VERSION_BLISS,
                maxAttempts = MAX_ATTEMPTS,
                limit = BATCH_SIZE,
            )
            if (batch.isEmpty()) break

            for (track in batch) {
                if (isStopped) break
                val analysis = runCatching { analyzer.analyze(track) }.getOrNull()
                if (analysis != null) {
                    trackDao.updateFeatureVector(
                        trackId = track.id,
                        featureVec = VectorMath.toByteArray(analysis.vector),
                        featureVersion = analysis.featureVersion,
                        analysisStatus = TrackEntity.ANALYSIS_OK,
                        analysisAttempts = track.analysisAttempts + 1,
                    )
                } else {
                    trackDao.recordAnalysisFailure(
                        trackId = track.id,
                        maxAttempts = MAX_ATTEMPTS,
                    )
                }
                delay(INTER_TRACK_DELAY_MS)
            }
        }

        val cutoff = System.currentTimeMillis() - TimeUnit.DAYS.toMillis(PLAY_EVENT_RETENTION_DAYS)
        container.playEventDao.pruneOlderThan(cutoff)

        return Result.success()
    }

    companion object {
        const val UNIQUE_WORK_NAME = "armin_analyze_library"
        const val BATCH_SIZE = 5
        const val MAX_ATTEMPTS = 2
        private const val INTER_TRACK_DELAY_MS = 150L
        private const val PLAY_EVENT_RETENTION_DAYS = 180L
        private const val PREFS_NAME = "armin_analysis_prefs"
        private const val KEY_WAV_FALLBACK_RETRY_V1 = "wav_fallback_retry_v1"

        fun enqueue(
            context: Context,
            forceReplace: Boolean = false,
            appendIfActive: Boolean = false,
        ) {
            val constraints = Constraints.Builder()
                .setRequiresBatteryNotLow(true)
                .build()
            val request = OneTimeWorkRequestBuilder<AnalyzeLibraryWorker>()
                .setConstraints(constraints)
                .build()
            val policy = when {
                forceReplace -> ExistingWorkPolicy.REPLACE
                appendIfActive -> ExistingWorkPolicy.APPEND_OR_REPLACE
                else -> ExistingWorkPolicy.KEEP
            }
            WorkManager.getInstance(context.applicationContext).enqueueUniqueWork(
                UNIQUE_WORK_NAME,
                policy,
                request,
            )
        }
    }
}
