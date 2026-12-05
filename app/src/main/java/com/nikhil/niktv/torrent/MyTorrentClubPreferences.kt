package com.nikhil.niktv.torrent

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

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

    fun normalize(baseUrl: String, backupUrl: String) = MyTorrentClubUrls(
        origin(baseUrl, "Base URL"), origin(backupUrl, "Backup URL"))

    private fun origin(value: String, label: String): String {
        val address = value.trim().let { if ("://" in it) it else "https://$it" }.toHttpUrlOrNull()
        require(address != null && address.scheme == "https" && address.port == 443 &&
            address.username.isEmpty() && address.password.isEmpty() && address.encodedPath == "/" &&
            address.query == null && address.fragment == null) {
            "$label must be an HTTPS website address without a path, query, or fragment."
        }
        return address.toString()
    }

    suspend fun load(context: Context) = withContext(Dispatchers.IO) {
        mutex.withLock {
            if (!loaded) {
                val prefs = context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)
                val defaults = MyTorrentClubUrls()
                mutable.value = runCatching { normalize(
                    prefs.getString("base", defaults.baseUrl).orEmpty(),
                    prefs.getString("backup", defaults.backupUrl).orEmpty()) }.getOrDefault(defaults)
                loaded = true
            }
        }
    }

    suspend fun save(context: Context, baseUrl: String, backupUrl: String) = withContext(Dispatchers.IO) {
        val normalized = normalize(baseUrl, backupUrl)
        mutex.withLock {
            check(context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit()
                .putString("base", normalized.baseUrl).putString("backup", normalized.backupUrl).commit()) {
                "Could not save MyTorrentClub URLs. Please try again."
            }
            mutable.value = normalized
            loaded = true
        }
    }
}
