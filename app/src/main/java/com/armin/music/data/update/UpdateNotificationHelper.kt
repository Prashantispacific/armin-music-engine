package com.armin.music.data.update

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.armin.music.MainActivity
import com.armin.music.R

object UpdateNotificationHelper {
    const val CHANNEL_ID = "armin_app_updates"
    const val NOTIFICATION_ID = 2001
    const val EXTRA_OPEN_UPDATE_SHEET = "com.armin.music.extra.OPEN_UPDATE_SHEET"
    const val EXTRA_START_UPDATE_NOW = "com.armin.music.extra.START_UPDATE_NOW"

    private const val REQUEST_OPEN_APP = 2101
    private const val REQUEST_INSTALL_NOW = 2102
    private const val REQUEST_OPEN_SITE = 2103

    fun hasNotificationPermission(context: Context): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) return false
        }
        return NotificationManagerCompat.from(context).areNotificationsEnabled()
    }

    fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        if (manager.getNotificationChannel(CHANNEL_ID) != null) return
        val channel = NotificationChannel(
            CHANNEL_ID,
            "App Updates",
            NotificationManager.IMPORTANCE_DEFAULT,
        ).apply {
            description = "Notifies when a new Armin APK release is available."
        }
        manager.createNotificationChannel(channel)
    }

    @SuppressLint("MissingPermission")
    fun showUpdateAvailableNotification(
        context: Context,
        release: AppReleaseInfo,
    ): Boolean {
        val appContext = context.applicationContext
        if (!hasNotificationPermission(appContext)) return false
        ensureChannel(appContext)

        val openDialogIntent = Intent(appContext, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_OPEN_UPDATE_SHEET, true)
        }
        val openDialogPending = PendingIntent.getActivity(
            appContext,
            REQUEST_OPEN_APP,
            openDialogIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val installNowIntent = Intent(appContext, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_OPEN_UPDATE_SHEET, true)
            putExtra(EXTRA_START_UPDATE_NOW, true)
        }
        val installNowPending = PendingIntent.getActivity(
            appContext,
            REQUEST_INSTALL_NOW,
            installNowIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val summary = buildSummaryText(release)
        val builder = NotificationCompat.Builder(appContext, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_armin)
            .setContentTitle("Armin v${release.versionName} is out")
            .setContentText(summary)
            .setStyle(NotificationCompat.BigTextStyle().bigText(summary))
            .setContentIntent(openDialogPending)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .addAction(0, "Install update", installNowPending)

        if (AppUpdateChecker.isSafeHttpsUrl(release.releasePageUrl)) {
            val siteIntent = Intent(Intent.ACTION_VIEW, Uri.parse(release.releasePageUrl)).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK
            }
            val sitePending = PendingIntent.getActivity(
                appContext,
                REQUEST_OPEN_SITE,
                siteIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            builder.addAction(0, "Download page", sitePending)
        }

        NotificationManagerCompat.from(appContext).notify(NOTIFICATION_ID, builder.build())
        return true
    }

    fun cancelUpdateNotification(context: Context) {
        NotificationManagerCompat.from(context.applicationContext).cancel(NOTIFICATION_ID)
    }

    private fun buildSummaryText(release: AppReleaseInfo): String {
        val headline = release.notes.firstOrNull()?.takeIf { it.isNotBlank() }
        return if (headline != null) {
            "$headline · Tap to update in-app or visit download page."
        } else {
            "New APK ready · Tap to install in-app or open the download page."
        }
    }
}
