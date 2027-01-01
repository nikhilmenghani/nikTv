package com.nikhil.niktv.ui

import android.app.Application
import com.nikhil.niktv.data.UserScope
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], application = Application::class, manifest = Config.NONE)
class OfflineAudioChoiceTest {
    private val viewer = UserScope("account", "one")
    private fun choice(owner: UserScope = viewer, file: String = "file:///one.mkv") =
        OfflineAudioChoice(RuntimeEnvironment.getApplication(), owner, file)
    private val english = PlayerAudioTrackOption("1", "English", true)
    private val hindi = PlayerAudioTrackOption("2", "Hindi", false)

    private fun selected(choice: OfflineAudioChoice, vararg tracks: PlayerAudioTrackOption): String? = runBlocking {
        var result: String? = null
        choice.restore(tracks.toList()) { result = it }
        result
    }

    @Test fun selectionIsPerFileAndViewerAndRestoresOnce() {
        choice().save("2", "Hindi")
        assertNull(selected(choice(file = "file:///two.mkv"), english, hindi))
        assertNull(selected(choice(viewer.copy(profileId = "two")), english, hindi))
        assertNull(selected(choice(viewer.copy(accountId = "other")), english, hindi))
        val reopened = choice()
        assertNull(selected(reopened, english))
        assertEquals("2", selected(reopened, english, hindi))
        assertNull(selected(reopened, english, hindi))
    }

    @Test fun reorderedTracksNeedAnUnambiguousMatch() {
        choice().save("2", "Hindi")
        val other = PlayerAudioTrackOption("2", "French", false)
        assertNull(selected(choice(), english, other))
        assertNull(selected(choice(), english, hindi.copy(id = "3"), hindi.copy(id = "4")))
        assertEquals("3", selected(choice(), english, other, hindi.copy(id = "3")))
        assertNull(selected(choice(), english, hindi.copy(selected = true)))
    }
}
