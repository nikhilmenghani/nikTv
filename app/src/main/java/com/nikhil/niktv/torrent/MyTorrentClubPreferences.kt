package com.nikhil.niktv.torrent

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

internal data class MyTorrentClubUrls(
    val baseUrl: String = "https://mytorrentclub.com/",
    val backupUrl: String = "https://torrentclub.com/"
)

/** Device-wide source endpoints, loaded off the UI thread and read from memory during requests. */
internal object MyTorrentClubPreferences {
    private const val FILE = "mytorrentclub_urls"
    private val mutex = Mutex()
    private var loaded = false
    private val mutable = MutableStateFlow(MyTorrentClubUrls())
    val urls = mutable.asStateFlow()
    val current: MyTorrentClubUrls get() = mutable.value

    suspend fun load(context: Context) = withContext(Dispatchers.IO) {
        mutex.withLock {
            if (!loaded) {
                val prefs = context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)
                val defaults = MyTorrentClubUrls()
                // These are user-entered values. Loading must not validate or
                // silently replace one address because the other is unusable.
                mutable.value = MyTorrentClubUrls(
                    prefs.getString("base", null) ?: defaults.baseUrl,
                    prefs.getString("backup", null) ?: defaults.backupUrl)
                loaded = true
            }
        }
    }

    suspend fun save(context: Context, baseUrl: String, backupUrl: String) = withContext(Dispatchers.IO) {
        val submitted = MyTorrentClubUrls(baseUrl, backupUrl)
        mutex.withLock {
            check(context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit()
                .putString("base", submitted.baseUrl).putString("backup", submitted.backupUrl).commit()) {
                "Could not save MyTorrentClub URLs. Please try again."
            }
            mutable.value = submitted
            loaded = true
        }
    }
}
