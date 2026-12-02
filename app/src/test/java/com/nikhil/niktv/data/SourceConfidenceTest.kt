package com.nikhil.niktv.data
import android.app.Application
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29], application = Application::class, manifest = Config.NONE)
class SourceConfidenceTest {
    @Test fun recordsAreScopedPortableAndRankProvenServersFirst() = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        val users = UserSyncStore.get(context)
        users.selectAccount("99118821"); users.initializeDefaults("99118821")
        val profile = UserScope("99118821", UserSyncStore.defaultProfileId("99118821", UserProfileType.GENERAL))
        SourceConfidenceStore.record(context, profile, "good", true)
        SourceConfidenceStore.record(context, profile, "bad", false)
        assertEquals(listOf("good", "new", "bad"), SourceConfidenceStore.order(context, profile, listOf("bad", "new", "good")) { it })
        assertEquals(0L, SourceConfidenceStore.read(context, null, "good").samples)
        assertTrue(users.snapshot(profile.accountId).any { SourceConfidenceStore.DOMAIN in it.payload })
        assertEquals(1L, SourceConfidenceStore.read(context, profile, "good").successes)
    }
    @Test fun smoothingPreventsAnUntestedServerFromClaimingPerfectConfidence() {
        assertEquals(.5, SourceConfidence().score, .001)
        assertTrue(SourceConfidence(5, 0).score > SourceConfidence(1, 0).score)
        assertTrue(SourceConfidence(1, 5).score < SourceConfidence().score)
    }
}
