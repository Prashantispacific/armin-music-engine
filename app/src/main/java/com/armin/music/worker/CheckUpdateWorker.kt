package com.armin.music.worker

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.armin.music.ArminApplication
import com.armin.music.data.update.UpdateCheckResult
import com.armin.music.data.update.UpdateNotificationHelper
import java.util.concurrent.TimeUnit

class CheckUpdateWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val container = (applicationContext as ArminApplication).container
        val checker = container.appUpdateChecker
        when (val result = checker.checkForUpdates(forceNetwork = true)) {
            is UpdateCheckResult.UpdateAvailable -> {
                if (checker.shouldShowNotificationFor(result.release.versionCode)) {
                    val posted = UpdateNotificationHelper.showUpdateAvailableNotification(
                        context = applicationContext,
                        release = result.release,
                    )
                    if (posted) {
                        checker.markNotified(result.release.versionCode)
                    }
                }
            }
            is UpdateCheckResult.UpToDate -> {
                UpdateNotificationHelper.cancelUpdateNotification(applicationContext)
            }
            is UpdateCheckResult.Error -> Unit
        }
        return Result.success()
    }

    companion object {
        const val UNIQUE_WORK_NAME = "armin_check_updates"
        private const val CHECK_INTERVAL_HOURS = 12L

        fun schedulePeriodic(context: Context) {
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()
            val request = PeriodicWorkRequestBuilder<CheckUpdateWorker>(
                CHECK_INTERVAL_HOURS,
                TimeUnit.HOURS,
            )
                .setConstraints(constraints)
                .build()
            WorkManager.getInstance(context.applicationContext).enqueueUniquePeriodicWork(
                UNIQUE_WORK_NAME,
                ExistingPeriodicWorkPolicy.KEEP,
                request,
            )
        }
    }
}
