package com.armin.music.data.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class AppUpdateCheckerTest {
    @Test
    fun `parseManifestJson parses valid manifest with sha256 and notes`() {
        val json = """
            {
              "versionCode": 2,
              "versionName": "0.2.0",
              "apkUrl": "https://github.com/Prashantispacific/armin-music-engine/releases/download/v0.2.0/Armin-v0.2.0-release.apk",
              "releasePageUrl": "https://armin-music.netlify.app/download",
              "githubReleaseUrl": "https://github.com/Prashantispacific/armin-music-engine/releases/tag/v0.2.0",
              "sha256": "4BDAED7EF4F52363D9A279FBBA78AED28A4C598430298AB136CA6A56782927ED",
              "sizeBytes": 6491777,
              "publishedAt": "2026-12-30",
              "notes": ["Added self-updater", "   ", "Faster library rescan"]
            }
        """.trimIndent()

        val release = AppUpdateChecker.parseManifestJson(json)
        assertEquals(2, release.versionCode)
        assertEquals("0.2.0", release.versionName)
        assertEquals(
            "4bdaed7ef4f52363d9a279fbba78aed28a4c598430298ab136ca6a56782927ed",
            release.sha256,
        )
        assertEquals(6491777L, release.sizeBytes)
        assertEquals(listOf("Added self-updater", "Faster library rescan"), release.notes)
        assertTrue(AppUpdateChecker.isUpdateAvailable(release, currentVersionCode = 1))
        assertFalse(AppUpdateChecker.isUpdateAvailable(release, currentVersionCode = 2))
    }

    @Test
    fun `parseManifestJson ignores malformed sha256 and falls back to default download page`() {
        val json = """
            {
              "versionCode": 3,
              "versionName": "0.3.0",
              "apkUrl": "https://github.com/Prashantispacific/armin-music-engine/releases/download/v0.3.0/Armin-v0.3.0-release.apk",
              "releasePageUrl": "http://insecure.example.com/download",
              "sha256": "not-a-valid-hash"
            }
        """.trimIndent()

        val release = AppUpdateChecker.parseManifestJson(json)
        assertNull(release.sha256)
        assertEquals(AppUpdateChecker.DEFAULT_DOWNLOAD_PAGE_URL, release.releasePageUrl)
    }

    @Test(expected = IllegalArgumentException::class)
    fun `parseManifestJson rejects non-https apkUrl`() {
        val json = """
            {
              "versionCode": 2,
              "versionName": "0.2.0",
              "apkUrl": "http://example.com/Armin.apk"
            }
        """.trimIndent()
        AppUpdateChecker.parseManifestJson(json)
    }

    @Test
    fun `isSafeHttpsUrl enforces https with host`() {
        assertTrue(AppUpdateChecker.isSafeHttpsUrl("https://armin-music.netlify.app/version.json"))
        assertFalse(AppUpdateChecker.isSafeHttpsUrl("http://armin-music.netlify.app/version.json"))
        assertFalse(AppUpdateChecker.isSafeHttpsUrl("javascript:alert(1)"))
        assertFalse(AppUpdateChecker.isSafeHttpsUrl(""))
    }

    @Test
    fun `installer helpers compute sha256 hex and sanitize version segments`() {
        val tmp = File.createTempFile("armin-sha-test", ".bin")
        try {
            tmp.writeText("armin-music")
            val sha = AppUpdateInstaller.computeSha256Hex(tmp)
            assertEquals(64, sha.length)
            assertEquals(
                "0.2.0-beta_1",
                AppUpdateInstaller.sanitizeVersionSegment(" 0.2.0-beta/1 "),
            )
        } finally {
            tmp.delete()
        }
    }
}
