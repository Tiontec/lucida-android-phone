package com.littlekenzy.lumencam.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VersionComparatorTest {

    @Test fun checksumTracksChosenApk() {
        val hash="ab".repeat(32)
        val json="""{"tag_name":"v4.0.6","assets":[
            {"name":"tmp.apk","browser_download_url":"x","digest":"sha256:bad"},
            {"name":"Lucida-release.apk","browser_download_url":"y","digest":"sha256:$hash"}]}"""
        assertEquals(hash, GitHubUpdateChecker.parseReleaseJson(json)?.sha256)
        assertTrue(GitHubUpdateChecker.parseReleaseJson(json.replace(hash,"bad"))?.sha256 == null)
    }

    @Test fun manualCheckNeverUsesNotesFromAnOlderRelease() {
        val release = requireNotNull(GitHubUpdateChecker.parseReleaseJson(
            """{"tag_name":"android-v4.0.1","body":"## 双摄与相册"}"""
        ))
        assertEquals(ManualCheckResult.UpToDate("双摄与相册", false), ManualCheckResult.forRelease(release, "4.0.1"))
        assertEquals(ManualCheckResult.UpToDate("", true), ManualCheckResult.forRelease(release, "4.0.2"))
        assertEquals(ManualCheckResult.UpdateFound(release), ManualCheckResult.forRelease(release, "4.0.0"))
        assertEquals(ManualCheckResult.Unavailable, ManualCheckResult.forRelease(null, "4.0.1"))
        assertEquals(ManualCheckResult.UpToDate("", false), ManualCheckResult.forRelease(release.copy(releaseNotes = ""), "4.0.1"))
    }

    @Test fun lucidaReleaseSelectsApkAndChineseNotes() {
        assertEquals("https://api.github.com/repos/Tiontec/lucida-android-phone/releases/latest", GitHubUpdateChecker.LATEST_RELEASE_API)
        val url = "https://github.com/Tiontec/lucida-android-phone/releases/download/android-v4.0.1/Lucida.apk"
        val info = requireNotNull(GitHubUpdateChecker.parseReleaseJson("""
            {"tag_name":"android-v4.0.1","body":"## 优化开屏波浪","assets":[
              {"name":"Lucida.zip","browser_download_url":"$url.zip"},
              {"name":"Lucida.apk","browser_download_url":"$url","size":1234567}]}
        """.trimIndent()))
        assertEquals("4.0.1", info.versionName)
        assertEquals("优化开屏波浪", info.releaseNotes)
        assertEquals(url, info.apkDownloadUrl)
        assertEquals("澄影相机 Android 4.0.1", info.title)
        assertTrue(GitHubUpdateChecker.parseReleaseJson("""{"tag_name":"v5.0.0","prerelease":true}""") == null)
    }

    @org.junit.Test fun androidReleaseTags() {
        org.junit.Assert.assertEquals("4.0.1", VersionComparator.normalize("android-v4.0.1"))
        org.junit.Assert.assertTrue(VersionComparator.isNewer("android-v4.0.1", "4.0.0"))
        org.junit.Assert.assertFalse(VersionComparator.isNewer("android-v1.7.3-liquid-glass", "4.0.0"))
    }


    @Test
    fun newerPatchMinorAndMajorVersionsDetected() {
        assertTrue(VersionComparator.isNewer("v1.1.1", "1.0.0"))
        assertTrue(VersionComparator.isNewer("v1.1.2", "v1.1.1"))
        assertTrue(VersionComparator.isNewer("1.10.0", "1.2.9"))
        assertTrue(VersionComparator.isNewer("2.0.0", "1.99.99"))
    }

    @Test
    fun sameOrOlderVersionsNotNewer() {
        assertFalse(VersionComparator.isNewer("v1.1.1", "1.1.1"))
        assertFalse(VersionComparator.isNewer("1.0.0", "1.1.1"))
        assertFalse(VersionComparator.isNewer("v1.1", "1.1.0"))
    }

    @Test
    fun stableBeatsPrerelease() {
        assertTrue(VersionComparator.isNewer("1.2.0", "1.2.0-beta1"))
        assertFalse(VersionComparator.isNewer("1.2.0-beta1", "1.2.0"))
        assertEquals("1.1.1", VersionComparator.normalize("  V1.1.1 "))
    }
}
