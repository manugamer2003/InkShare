package com.manuelperez.inkshare

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class AppReleaseTest {
    private fun manifest() = JSONObject().put("schemaVersion", 1).put("applicationId", "com.manuelperez.inkshare")
        .put("versionCode", 3).put("versionName", "1.2.0")
        .put("apkUrl", "https://github.com/manugamer2003/InkShare/releases/download/v1.2.0/InkShare-1.2.0.apk")
        .put("size", 1000).put("sha256", "ab".repeat(32)).put("notes", "Novedades")
    @Test fun acceptsOwnReleaseAndKeepsVersionAndIntegrityMetadata() {
        val release = AppRelease.parse(manifest().toString())
        assertEquals(3L, release.code)
        assertEquals(1000L, release.size)
        assertEquals("Novedades", release.notes)
    }
    @Test fun rejectsForeignRepositoriesUnsafeUrlsAndBadMetadata() {
        for (url in listOf("http://github.com/manugamer2003/InkShare/releases/download/v1/a.apk",
            "https://github.com/attacker/InkShare/releases/download/v1/a.apk",
            "https://github.com.evil.test/manugamer2003/InkShare/releases/download/v1/a.apk",
            "https://github.com/manugamer2003/InkShare/releases/download/v1/../a.apk")) {
            assertThrows(IllegalArgumentException::class.java) { AppRelease.parse(manifest().put("apkUrl", url).toString()) }
        }
        for ((key,value) in listOf("versionCode" to 0, "size" to 300_000_001, "sha256" to "bad", "applicationId" to "other", "schemaVersion" to 2)) {
            assertThrows(IllegalArgumentException::class.java) { AppRelease.parse(manifest().put(key,value).toString()) }
        }
    }
    @Test fun redirectsAreRestrictedToHttpsGithubDownloadHosts() {
        assertTrue(AppRelease.trustedDownload("https://release-assets.githubusercontent.com/asset?token=example"))
        assertFalse(AppRelease.trustedDownload("http://release-assets.githubusercontent.com/asset"))
        assertFalse(AppRelease.trustedDownload("https://github.com.evil.test/asset"))
        assertFalse(AppRelease.trustedDownload("https://user@github.com/asset"))
    }
}
