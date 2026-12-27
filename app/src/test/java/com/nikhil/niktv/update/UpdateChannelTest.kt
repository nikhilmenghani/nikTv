package com.nikhil.niktv.update

import com.nikhil.niktv.BuildConfig
import org.junit.Assert.*
import org.junit.Test

class UpdateChannelTest {
    @Suppress("DEPRECATION")
    @Test fun archiveFlagsRequestBothCertificateCollectionAndSigningInfoOnPieAndAbove() {
        val legacy = android.content.pm.PackageManager.GET_SIGNATURES
        val modern = android.content.pm.PackageManager.GET_SIGNING_CERTIFICATES
        assertEquals(legacy, updateArchiveSignatureFlags(27))
        for (api in listOf(28, 29, 30, 36)) {
            assertEquals(legacy or modern, updateArchiveSignatureFlags(api))
        }
    }

    @Test fun unreadableAndDifferentSignersFailClosedWithDistinctDiagnostics() {
        val installed = setOf("one", "two")
        verifyUpdateSigners(installed, setOf("two", "one"))
        fun failure(a: Set<String>, b: Set<String>) =
            assertThrows(IllegalStateException::class.java) { verifyUpdateSigners(a, b) }.message.orEmpty()
        assertTrue(failure(emptySet(), emptySet()).contains("installed NikTV signing certificate"))
        assertTrue(failure(installed, emptySet()).contains("update signing certificate"))
        assertTrue(failure(installed, setOf("two")).contains("signature mismatch"))
        assertTrue(failure(installed, setOf("other")).contains("signature mismatch"))
    }

    @Test fun packageDeterminesDistribution() {
        assertEquals(UpdateChannel.STABLE, UpdateChannel.forPackage("com.nikhil.niktv"))
        assertEquals(UpdateChannel.DEVELOPMENT, UpdateChannel.forPackage("com.nikhil.niktv.debug"))
    }

    @Test(expected = IllegalStateException::class)
    fun unknownPackageFailsClosed() { UpdateChannel.forPackage("com.nikhil.other") }

    @Test fun regressionUpdateIsolationFollowsTheVariantEvenInPerformanceMode() {
        val regression = "com.nikhil.niktv.regression"
        assertEquals(BuildConfig.BUILD_TYPE == "debug", isIsolatedUpdateRegression(regression))
        if (BuildConfig.BUILD_TYPE == "debug") assertEquals(UpdateChannel.DEVELOPMENT, UpdateChannel.forPackage(regression))
        assertFalse(isIsolatedUpdateRegression(UpdateChannel.STABLE.applicationId))
        assertFalse(isIsolatedUpdateRegression(UpdateChannel.DEVELOPMENT.applicationId))
    }

    @Test fun allApkVariantsStayInTheirChannel() {
        for (channel in UpdateChannel.entries) {
            for (asset in UpdatePackage.entries.filterNot { it == UpdatePackage.AUTO }) {
                val tag = channel.releaseTag("1.2.3")
                val url = "https://github.com/nikhilmenghani/nikTv/releases/download/$tag/NikTV-$tag-${asset.assetSuffix}.apk"
                assertTrue(channel.accepts("1.2.3", url))
                assertFalse(UpdateChannel.entries.single { it != channel }.accepts("1.2.3", url))
                assertFalse(channel.accepts("1.2.4", url))
                assertFalse(channel.accepts("1.2.3", "$url?redirect=stable"))
                assertFalse(channel.accepts("1.2.3", url.replace("github.com", "example.com")))
            }
        }
    }
}
