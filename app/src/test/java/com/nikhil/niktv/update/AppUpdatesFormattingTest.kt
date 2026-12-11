package com.nikhil.niktv.update

import android.app.DownloadManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppUpdatesFormattingTest {
    @Test
    fun updateManifestVersionAcceptsThreeNumericComponents() {
        assertTrue(AppUpdates.isValidUpdateVersion("0.1.35"))
    }

    @Test
    fun downloadPercentHandlesKnownUnknownAndOversizedProgress() {
        assertNull(downloadPercent(50, null))
        assertNull(downloadPercent(50, 0))
        assertEquals(25, downloadPercent(25, 100))
        assertEquals(100, downloadPercent(150, 100))
    }

    @Test
    fun byteFormattingUsesReadableBinaryUnits() {
        assertEquals("0 B", formatDownloadBytes(-1))
        assertEquals("512 B", formatDownloadBytes(512))
        assertEquals("1.0 KB", formatDownloadBytes(1024))
        assertEquals("1.5 MB", formatDownloadBytes(1_572_864))
    }

    @Test fun downloadSizeShowsTotalRemainingAndUnknownLength() {
        val mb = 1024L * 1024
        assertEquals("30 MB / 90 MB · 60 MB remaining", updateDownloadSizeText(30 * mb, 90 * mb))
        assertEquals("90 MB / 90 MB · 0 B remaining", updateDownloadSizeText(100 * mb, 90 * mb))
        assertEquals("0 B / 90 MB · 90 MB remaining", updateDownloadSizeText(-10, 90 * mb))
        assertEquals("512 B downloaded · Total size unavailable", updateDownloadSizeText(512, null))
        assertEquals("0 B downloaded · Total size unavailable", updateDownloadSizeText(-1, -1))
    }

    @Test
    fun downloadManagerReasonsAreMeaningful() {
        assertTrue(
            downloadFailureMessage(DownloadManager.ERROR_INSUFFICIENT_SPACE)
                .contains("storage space")
        )
        assertTrue(
            pausedReasonMessage(DownloadManager.PAUSED_WAITING_FOR_NETWORK)
                .contains("network")
        )
        assertTrue(downloadFailureMessage(9876).contains("9876"))
    }

    @Test
    fun developmentSuffixDoesNotMakeSameReleaseAnUpdate() {
        assertEquals(0, AppUpdates.compareAppVersions("0.1.21", "0.1.21-dev"))
        assertEquals(0, AppUpdates.compareAppVersions("dev-v0.1.21", "0.1.21-dev"))
        assertTrue(AppUpdates.compareAppVersions("0.1.22", "0.1.21-dev") > 0)
    }

    @Test
    fun automaticPackageUsesAmazonAndDeviceAbi() {
        assertEquals(
            UpdatePackage.FIRE_TV,
            resolveUpdatePackage(UpdatePackage.AUTO, listOf("arm64-v8a"), "Amazon")
        )
        assertEquals(
            UpdatePackage.ARM64,
            resolveUpdatePackage(UpdatePackage.AUTO, listOf("arm64-v8a", "armeabi-v7a"), "Google")
        )
        assertEquals(
            UpdatePackage.ARM32,
            resolveUpdatePackage(UpdatePackage.AUTO, listOf("armeabi-v7a"), "Amlogic")
        )
        assertEquals(
            UpdatePackage.UNIVERSAL,
            resolveUpdatePackage(UpdatePackage.AUTO, listOf("x86_64"), "Google")
        )
    }

    @Test
    fun explicitPackageOverridesDetection() {
        assertEquals(
            UpdatePackage.UNIVERSAL,
            resolveUpdatePackage(UpdatePackage.UNIVERSAL, listOf("arm64-v8a"), "Amazon")
        )
    }
}
