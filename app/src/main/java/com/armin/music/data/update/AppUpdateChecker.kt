package com.armin.music.data.update

import android.content.Context
import com.armin.music.BuildConfig
import com.armin.music.data.backup.TasteBackupCodec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.CacheControl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URI
import java.util.concurrent.TimeUnit

data class AppReleaseInfo(
    val versionCode: Int,
    val versionName: String,
    val apkUrl: String,
    val releasePageUrl: String,
    val githubReleaseUrl: String? = null,
    val sha256: String? = null,
    val sizeBytes: Long = 0L,
    val publishedAt: String? = null,
    val notes: List<String> = emptyList(),
)

sealed interface UpdateCheckResult {
    data class UpToDate(
        val currentVersionCode: Int,
        val currentVersionName: String,
        val checkedAtMs: Long,
    ) : UpdateCheckResult

    data class UpdateAvailable(
        val release: AppReleaseInfo,
        val currentVersionCode: Int,
        val currentVersionName: String,
        val checkedAtMs: Long,
    ) : UpdateCheckResult

    data class Error(
        val message: String,
        val checkedAtMs: Long,
    ) : UpdateCheckResult
}

class AppUpdateChecker(
    context: Context,
    private val manifestUrl: String = DEFAULT_MANIFEST_URL,
) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }

    suspend fun checkForUpdates(forceNetwork: Boolean = false): UpdateCheckResult = withContext(Dispatchers.IO) {
        val nowMs = System.currentTimeMillis()
        val currentCode = BuildConfig.VERSION_CODE
        val currentName = BuildConfig.VERSION_NAME

        try {
            if (!isSafeHttpsUrl(manifestUrl)) {
                return@withContext UpdateCheckResult.Error("Invalid update manifest URL", nowMs)
            }
            val requestBuilder = Request.Builder()
                .url(manifestUrl)
                .header("Accept", "application/json")
                .header("User-Agent", "Armin-Android/$currentName ($currentCode)")
            if (forceNetwork) {
                requestBuilder.cacheControl(CacheControl.FORCE_NETWORK)
            }

            client.newCall(requestBuilder.build()).execute().use { response ->
                if (!response.isSuccessful) {
                    return@withContext UpdateCheckResult.Error(
                        "Update server returned HTTP ${response.code}",
                        nowMs,
                    )
                }
                val body = response.body?.string().orEmpty()
                if (body.isBlank()) {
                    return@withContext UpdateCheckResult.Error("Empty update manifest", nowMs)
                }

                val release = parseManifestJson(body)
                prefs.edit().putLong(KEY_LAST_CHECKED_MS, nowMs).apply()

                return@withContext if (isUpdateAvailable(release, currentCode)) {
                    prefs.edit()
                        .putString(KEY_CACHED_RELEASE_JSON, serializeReleaseJson(release))
                        .apply()
                    UpdateCheckResult.UpdateAvailable(
                        release = release,
                        currentVersionCode = currentCode,
                        currentVersionName = currentName,
                        checkedAtMs = nowMs,
                    )
                } else {
                    prefs.edit().remove(KEY_CACHED_RELEASE_JSON).apply()
                    UpdateCheckResult.UpToDate(
                        currentVersionCode = currentCode,
                        currentVersionName = currentName,
                        checkedAtMs = nowMs,
                    )
                }
            }
        } catch (err: Throwable) {
            val detail = err.localizedMessage?.takeIf { it.isNotBlank() } ?: err.javaClass.simpleName
            UpdateCheckResult.Error("Could not check for updates: $detail", nowMs)
        }
    }

    fun shouldAutoCheck(nowMs: Long = System.currentTimeMillis()): Boolean {
        val last = getLastCheckedAtMs()
        return last <= 0L || (nowMs - last) >= AUTO_CHECK_MIN_INTERVAL_MS
    }

    fun getLastCheckedAtMs(): Long = prefs.getLong(KEY_LAST_CHECKED_MS, 0L)

    fun getCachedAvailableRelease(): AppReleaseInfo? {
        val raw = prefs.getString(KEY_CACHED_RELEASE_JSON, null) ?: return null
        val release = runCatching { parseManifestJson(raw) }.getOrNull() ?: return null
        return if (isUpdateAvailable(release, BuildConfig.VERSION_CODE)) {
            release
        } else {
            prefs.edit().remove(KEY_CACHED_RELEASE_JSON).apply()
            null
        }
    }

    fun shouldShowNotificationFor(versionCode: Int): Boolean {
        val lastNotified = prefs.getInt(KEY_LAST_NOTIFIED_VERSION_CODE, 0)
        return versionCode > BuildConfig.VERSION_CODE && versionCode > lastNotified
    }

    fun markNotified(versionCode: Int) {
        val prev = prefs.getInt(KEY_LAST_NOTIFIED_VERSION_CODE, 0)
        if (versionCode > prev) {
            prefs.edit().putInt(KEY_LAST_NOTIFIED_VERSION_CODE, versionCode).apply()
        }
    }

    fun isVersionDismissed(versionCode: Int): Boolean {
        return prefs.getInt(KEY_DISMISSED_VERSION_CODE, 0) >= versionCode
    }

    fun dismissVersionForNow(versionCode: Int) {
        prefs.edit().putInt(KEY_DISMISSED_VERSION_CODE, versionCode).apply()
    }

    companion object {
        const val DEFAULT_MANIFEST_URL = "https://armin-music.netlify.app/version.json"
        const val DEFAULT_DOWNLOAD_PAGE_URL = "https://armin-music.netlify.app/download"
        private const val PREFS_NAME = "armin_update_prefs"
        private const val KEY_LAST_CHECKED_MS = "last_checked_ms"
        private const val KEY_CACHED_RELEASE_JSON = "cached_release_json"
        private const val KEY_LAST_NOTIFIED_VERSION_CODE = "last_notified_version_code"
        private const val KEY_DISMISSED_VERSION_CODE = "dismissed_version_code"
        private val AUTO_CHECK_MIN_INTERVAL_MS = TimeUnit.HOURS.toMillis(6)
        private val SHA256_REGEX = Regex("^[a-fA-F0-9]{64}$")

        fun isUpdateAvailable(remote: AppReleaseInfo, currentVersionCode: Int): Boolean {
            return remote.versionCode > currentVersionCode
        }

        fun isSafeHttpsUrl(raw: String): Boolean {
            val trimmed = raw.trim()
            if (trimmed.isEmpty()) return false
            return try {
                val uri = URI(trimmed)
                uri.scheme.equals("https", ignoreCase = true) && !uri.host.isNullOrBlank()
            } catch (_: Throwable) {
                false
            }
        }

        fun parseManifestJson(rawJson: String): AppReleaseInfo {
            val obj = TasteBackupCodec.parseJsonObject(rawJson)
            val versionCode = (obj["versionCode"] as? Number)?.toInt() ?: -1
            require(versionCode > 0) { "Manifest missing valid versionCode" }

            val versionName = (obj["versionName"] as? String).orEmpty().trim()
            require(versionName.isNotEmpty()) { "Manifest missing versionName" }

            val apkUrl = (obj["apkUrl"] as? String).orEmpty().trim()
            require(isSafeHttpsUrl(apkUrl)) { "Manifest apkUrl must be HTTPS" }

            val releasePageRaw = (obj["releasePageUrl"] as? String).orEmpty().trim()
            val releasePageUrl = if (isSafeHttpsUrl(releasePageRaw)) {
                releasePageRaw
            } else {
                DEFAULT_DOWNLOAD_PAGE_URL
            }

            val githubRaw = (obj["githubReleaseUrl"] as? String).orEmpty().trim()
            val githubReleaseUrl = githubRaw.takeIf { isSafeHttpsUrl(it) }

            val shaRaw = (obj["sha256"] as? String).orEmpty().trim()
            val sha256 = shaRaw.takeIf { SHA256_REGEX.matches(it) }?.lowercase()

            val sizeBytes = ((obj["sizeBytes"] as? Number)?.toLong() ?: 0L).coerceAtLeast(0L)
            val publishedAt = (obj["publishedAt"] as? String)?.trim()?.ifEmpty { null }

            val rawNotes = obj["notes"] as? List<*>
            val notes = buildList {
                rawNotes?.forEach { item ->
                    val line = (item as? String)?.trim().orEmpty()
                    if (line.isNotEmpty()) add(line)
                }
            }

            return AppReleaseInfo(
                versionCode = versionCode,
                versionName = versionName,
                apkUrl = apkUrl,
                releasePageUrl = releasePageUrl,
                githubReleaseUrl = githubReleaseUrl,
                sha256 = sha256,
                sizeBytes = sizeBytes,
                publishedAt = publishedAt,
                notes = notes,
            )
        }

        private fun serializeReleaseJson(release: AppReleaseInfo): String {
            return buildString {
                append('{')
                append("\"versionCode\":").append(release.versionCode).append(',')
                append("\"versionName\":").append(TasteBackupCodec.quoteJson(release.versionName)).append(',')
                append("\"apkUrl\":").append(TasteBackupCodec.quoteJson(release.apkUrl)).append(',')
                append("\"releasePageUrl\":").append(TasteBackupCodec.quoteJson(release.releasePageUrl)).append(',')
                release.githubReleaseUrl?.let {
                    append("\"githubReleaseUrl\":").append(TasteBackupCodec.quoteJson(it)).append(',')
                }
                release.sha256?.let {
                    append("\"sha256\":").append(TasteBackupCodec.quoteJson(it)).append(',')
                }
                append("\"sizeBytes\":").append(release.sizeBytes).append(',')
                release.publishedAt?.let {
                    append("\"publishedAt\":").append(TasteBackupCodec.quoteJson(it)).append(',')
                }
                append("\"notes\":[")
                release.notes.forEachIndexed { idx, note ->
                    if (idx > 0) append(',')
                    append(TasteBackupCodec.quoteJson(note))
                }
                append("]}")
            }
        }
    }
}
