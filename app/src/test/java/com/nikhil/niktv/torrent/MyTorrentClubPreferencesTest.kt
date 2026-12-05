package com.nikhil.niktv.torrent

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
class MyTorrentClubPreferencesTest {
    @Test fun savedAddressesLoadAndPersistExactlyWithoutFormatValidation() = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        val prefs = context.getSharedPreferences("mytorrentclub_urls", 0)
        val base = "http://primary.fixture:8080/search/path?token=one#section"
        val backup = "my custom backup value"
        prefs.edit().putString("base", base).putString("backup", backup).commit()
        MyTorrentClubPreferences.load(context)
        assertEquals(MyTorrentClubUrls(base, backup), MyTorrentClubPreferences.current)
        try {
            for ((main, alternate) in listOf(
                base to "http://backup.fixture:9090/path?token=two",
                "primary.fixture" to "",
                "" to "not a website address",
                "  keep this text  " to "  keep this too  ")) {
                MyTorrentClubPreferences.save(context, main, alternate)
                assertEquals(MyTorrentClubUrls(main, alternate), MyTorrentClubPreferences.current)
                assertEquals(main, prefs.getString("base", null))
                assertEquals(alternate, prefs.getString("backup", null))
            }
            // Detail lookup constructs each adapter. Unusable custom settings
            // must not throw while checking a different provider's URL.
            MyTorrentClubPreferences.save(context, "invalid", "")
            assertNull(TorrentSearchRepository().detailProvider("https://unconfigured.fixture/detail/42"))
        } finally {
            val defaults = MyTorrentClubUrls()
            MyTorrentClubPreferences.save(context, defaults.baseUrl, defaults.backupUrl)
        }
    }
}
