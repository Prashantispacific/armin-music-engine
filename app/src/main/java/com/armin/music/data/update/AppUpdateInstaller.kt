package com.armin.music.data.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import kotlin.coroutines.coroutineContext

sealed interface ApkDownloadOutcome {
    data class ReadyToInstall(val apkFile: File) : ApkDownloadOutcome
    data class Error(val message: String) : ApkDownloadOutcome
}

class AppUpdateInstaller(private val context: Context) {
    private val appContext = context.applicationContext
    private val updatesDir = File(appContext.cacheDir, UPDATES_DIR_NAME)

    private val downloadClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(45, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }

    fun targetApkFile(release: AppReleaseInfo): File {
        val safeVersion = sanitizeVersionSegment(release.versionName)
        return File(updatesDir, "Armin-v$safeVersion-${release.versionCode}.apk")
    }

    fun cachedApkIfValid(release: AppReleaseInfo): File? {
        val target = targetApkFile(release)
        if (!target.exists() || target.length() <= 0L) return null
        val expectedSha = release.sha256 ?: return target
        val actualSha = runCatching { computeSha256Hex(target) }.getOrNull() ?: return null
        return if (actualSha.equals(expectedSha, ignoreCase = true)) {
            target
        } else {
            target.delete()
            null
        }
    }

    suspend fun downloadAndVerifyApk(
        release: AppReleaseInfo,
        onProgress: (downloadedBytes: Long, totalBytes: Long) -> Unit,
    ): ApkDownloadOutcome = withContext(Dispatchers.IO) {
        if (!AppUpdateChecker.isSafeHttpsUrl(release.apkUrl)) {
            return@withContext ApkDownloadOutcome.Error("Invalid APK download URL")
        }

        if (!updatesDir.exists() && !updatesDir.mkdirs()) {
            return@withContext ApkDownloadOutcome.Error("Unable to prepare update cache folder")
        }

        cachedApkIfValid(release)?.let { existing ->
            val size = existing.length()
            onProgress(size, size)
            return@withContext ApkDownloadOutcome.ReadyToInstall(existing)
        }

        val finalFile = targetApkFile(release)
        cleanupOtherFiles(keepFileName = finalFile.name)
        val tempFile = File(updatesDir, "${finalFile.name}.tmp")
        if (tempFile.exists()) tempFile.delete()

        try {
            val request = Request.Builder()
                .url(release.apkUrl)
                .header("Accept", "application/vnd.android.package-archive,application/octet-stream,*/*")
                .build()

            downloadClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    return@withContext ApkDownloadOutcome.Error(
                        "APK download failed (HTTP ${response.code})",
                    )
                }
                val body = response.body
                    ?: return@withContext ApkDownloadOutcome.Error("Empty APK download response")
                val expectedTotal = body.contentLength().takeIf { it > 0L } ?: release.sizeBytes
                val digest = MessageDigest.getInstance("SHA-256")
                var downloaded = 0L

                body.byteStream().use { input ->
                    FileOutputStream(tempFile).use { output ->
                        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                        while (true) {
                            coroutineContext.ensureActive()
                            val read = input.read(buffer)
                            if (read < 0) break
                            if (read == 0) continue
                            output.write(buffer, 0, read)
                            digest.update(buffer, 0, read)
                            downloaded += read
                            onProgress(downloaded, expectedTotal)
                        }
                        output.flush()
                    }
                }

                if (downloaded <= 0L) {
                    tempFile.delete()
                    return@withContext ApkDownloadOutcome.Error("Downloaded APK was empty")
                }

                val actualSha = digest.digest().joinToString("") { "%02x".format(it) }
                val expectedSha = release.sha256
                if (expectedSha != null && !actualSha.equals(expectedSha, ignoreCase = true)) {
                    tempFile.delete()
                    return@withContext ApkDownloadOutcome.Error(
                        "SHA-256 verification failed. Try downloading from the website instead.",
                    )
                }

                if (finalFile.exists()) finalFile.delete()
                if (!tempFile.renameTo(finalFile)) {
                    tempFile.copyTo(finalFile, overwrite = true)
                    tempFile.delete()
                }
                ApkDownloadOutcome.ReadyToInstall(finalFile)
            }
        } catch (cancel: CancellationException) {
            tempFile.delete()
            throw cancel
        } catch (err: Throwable) {
            tempFile.delete()
            val detail = err.localizedMessage?.takeIf { it.isNotBlank() } ?: err.javaClass.simpleName
            ApkDownloadOutcome.Error("Download failed: $detail")
        }
    }

    fun canInstallPackages(): Boolean {
        return Build.VERSION.SDK_INT < Build.VERSION_CODES.O ||
            appContext.packageManager.canRequestPackageInstalls()
    }

    fun launchInstallPermissionSettings(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return false
        val intent = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES).apply {
            data = Uri.parse("package:${appContext.packageName}")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching {
            appContext.startActivity(intent)
            true
        }.getOrDefault(false)
    }

    fun launchApkInstaller(apkFile: File): Boolean {
        if (!apkFile.exists()) return false
        return runCatching {
            val uri = FileProvider.getUriForFile(
                appContext,
                "${appContext.packageName}.fileprovider",
                apkFile,
            )
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, APK_MIME_TYPE)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            appContext.startActivity(intent)
            true
        }.getOrDefault(false)
    }

    fun openDownloadPage(url: String): Boolean {
        if (!AppUpdateChecker.isSafeHttpsUrl(url)) return false
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching {
            appContext.startActivity(intent)
            true
        }.getOrDefault(false)
    }

    private fun cleanupOtherFiles(keepFileName: String) {
        updatesDir.listFiles()?.forEach { file ->
            if (file.name != keepFileName) {
                file.delete()
            }
        }
    }

    companion object {
        private const val UPDATES_DIR_NAME = "updates"
        private const val APK_MIME_TYPE = "application/vnd.android.package-archive"
        private const val DEFAULT_BUFFER_SIZE = 32 * 1024

        fun sanitizeVersionSegment(versionName: String): String {
            val cleaned = versionName.trim().replace(Regex("[^a-zA-Z0-9._-]"), "_")
            return cleaned.ifEmpty { "latest" }
        }

        fun computeSha256Hex(file: File): String {
            val digest = MessageDigest.getInstance("SHA-256")
            FileInputStream(file).use { input ->
                val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                while (true) {
                    val read = input.read(buffer)
                    if (read <= 0) break
                    digest.update(buffer, 0, read)
                }
            }
            return digest.digest().joinToString("") { "%02x".format(it) }
        }
    }
}
