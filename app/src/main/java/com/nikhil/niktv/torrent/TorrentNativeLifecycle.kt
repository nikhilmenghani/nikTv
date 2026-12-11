package com.nikhil.niktv.torrent

/** Native session construction/destruction is serialized; active transfers remain independent. */
internal object TorrentNativeLifecycle {
    private val lock = Any()
    fun <T> serialized(action: () -> T): T = synchronized(lock) { action() }
}
