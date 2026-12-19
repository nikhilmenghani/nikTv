package com.nikhil.niktv.data

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.work.NetworkType
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Device preferences. Never store a portal URL or username as a preference key. */
internal class DownloadPolicy(private val context: Context) {
    private val prefs = context.getSharedPreferences("download_policy", Context.MODE_PRIVATE)
    fun enabled(name: String, default: Boolean = true) = prefs.getBoolean(name, default)
    fun number(name: String, default: Int) = prefs.getInt(name, default)
    fun set(name: String, value: Boolean) = prefs.edit().putBoolean(name, value).apply()
    fun set(name: String, value: Int) = prefs.edit().putInt(name, value).apply()
    val network get() = if (enabled("wifi", false)) NetworkType.UNMETERED else NetworkType.CONNECTED
    val torrentJobs get() = number("jobs", 2).coerceIn(1, 2)
    val torrentRate: Int get() {
        val configured = number("rate", 0).coerceIn(0, 32768) * 1024
        return if (enabled("priority") && playing.get() > 0)
            minOf(configured.takeIf { it > 0 } ?: Int.MAX_VALUE, 512 * 1024) else configured
    }
    fun lanes(portal: String?, highlight: Boolean = false): Int {
        val active = playing.get() > 0 && enabled("priority")
        if (portal == null) return if (!enabled("accelerate") || active) 1
            else minOf(number("lanes", 4).coerceIn(1, 4), if (highlight) 2 else 4)
        val limit = number(portalSetting(portal), 1).coerceIn(1, 2)
        val available = (limit - (sessions[portal]?.get() ?: 0)).coerceAtLeast(0)
        return if (active) minOf(available, 1) else available
    }
    fun wifiAllowed(): Boolean {
        if (!enabled("wifi", false)) return true
        val cm = context.getSystemService(ConnectivityManager::class.java)
        return cm.getNetworkCapabilities(cm.activeNetwork)?.let {
            it.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) && it.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
        } == true
    }
    suspend fun awaitNetwork() {
        while (!wifiAllowed()) delay(2000)
    }
    fun retryAt(portal: String) = prefs.getLong("wait_" + portalSetting(portal), 0)
    fun cooldown(portal: String, seconds: Long) {
        val until = System.currentTimeMillis() + seconds.coerceIn(1, 86400) * 1000
        prefs.edit().putLong("wait_" + portalSetting(portal), maxOf(retryAt(portal), until)).apply()
    }
    fun checkPortal(portal: String) {
        val ms = retryAt(portal) - System.currentTimeMillis()
        if (ms > 0) throw PortalHttpException(429, (ms + 999) / 1000, "Wait for the provider retry delay")
    }
    suspend fun <T> withPortal(portal: String, operation: suspend () -> T): T = iptv.withLock {
        checkPortal(portal)
        try { operation() }
        catch (failure: Exception) {
            downloadDelay(failure)?.let { cooldown(portal, it) }
            throw failure
        }
    }
    companion object {
        val iptv = Mutex()
        private val playing = AtomicInteger()
        private val sessions = ConcurrentHashMap<String, AtomicInteger>()
        fun playback(portal: String?, delta: Int) {
            playing.addAndGet(delta)
            if (portal != null) sessions.computeIfAbsent(portal) { AtomicInteger() }.addAndGet(delta)
        }
        fun portalSetting(portal: String) = "connections_" + MessageDigest.getInstance("SHA-256")
            .digest(portal.toByteArray()).take(12).joinToString("") { "%02x".format(it) }
    }
}
