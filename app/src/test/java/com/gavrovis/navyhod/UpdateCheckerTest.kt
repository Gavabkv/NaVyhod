package com.gavrovis.navyhod

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateCheckerTest {

    @Test
    fun `patch-only difference is not an update`() {
        assertFalse(UpdateChecker.isNewer("1.1.1", "1.1"))
        assertFalse(UpdateChecker.isNewer("v1.2.2", "1.2.1"))
        assertFalse(UpdateChecker.isNewer("1.2.9", "1.2.0"))
    }

    @Test
    fun `newer minor or major version is an update`() {
        assertTrue(UpdateChecker.isNewer("1.3.0", "1.2.9"))
        assertTrue(UpdateChecker.isNewer("1.3", "1.2.9"))
        assertTrue(UpdateChecker.isNewer("2.0.0", "1.9.9"))
    }

    @Test
    fun `same or older version is not an update`() {
        assertFalse(UpdateChecker.isNewer("1.1", "1.1"))
        assertFalse(UpdateChecker.isNewer("v1.1", "1.1.0"))
        assertFalse(UpdateChecker.isNewer("1.1", "1.1.1"))
        assertFalse(UpdateChecker.isNewer("1.2.9", "1.3.0"))
        assertFalse(UpdateChecker.isNewer("1.9.9", "2.0.0"))
    }

    @Test
    fun `segments compare numerically not lexicographically`() {
        assertTrue(UpdateChecker.isNewer("1.10", "1.9"))
        assertEquals(0, UpdateChecker.compareVersions("1.1", "1.1.0"))
        assertTrue(UpdateChecker.compareVersions("1.1.1", "1.1") > 0)
    }

    @Test
    fun `apk asset is picked among other release files`() {
        val picked = UpdateChecker.pickApkAsset(
            listOf(
                "NaVyhod-1.1.1-release.aab" to "https://example.invalid/app.aab",
                "checksums.txt" to "https://example.invalid/checksums.txt",
                "NaVyhod-1.1.1-release.apk" to "https://example.invalid/app.apk",
            ),
        )
        assertEquals("https://example.invalid/app.apk", picked?.second)
    }

    @Test
    fun `apk asset pick is case insensitive and null without apk`() {
        assertEquals(
            "https://example.invalid/APP.APK",
            UpdateChecker.pickApkAsset(listOf("APP.APK" to "https://example.invalid/APP.APK"))?.second,
        )
        assertNull(UpdateChecker.pickApkAsset(listOf("app.aab" to "https://example.invalid/app.aab")))
        assertNull(UpdateChecker.pickApkAsset(emptyList()))
    }
}
