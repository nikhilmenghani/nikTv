package com.nikhil.niktv.torrent

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

internal data class StremioAddon(val id: String, val name: String, val manifestUrl: String, val enabled: Boolean = true) {
    override fun toString() = "StremioAddon($id, $name, enabled=$enabled)"
    val label: String get() = "$name [Stremio ${id.take(8)}]"
}

internal val defaultTorrentioAddon = StremioAddon("torrentio", "Torrentio", "https://torrentio.strem.fun/manifest.json")

/** Preserve a configured Torrentio URL and toggle while retiring other addon entries. */
internal fun torrentioAddonOnly(entries: List<StremioAddon>): List<StremioAddon> {
    val selected = entries.firstOrNull { it.id == "torrentio" }
        ?: entries.firstOrNull { it.name.equals("Torrentio", ignoreCase = true) ||
            it.manifestUrl.toHttpUrlOrNull()?.host == "torrentio.strem.fun" }
    return selected?.copy(id = "torrentio", name = "Torrentio")?.let(::listOf).orEmpty()
}

/** Configured URLs may contain debrid credentials. Never sync, log or display them in source rows. */
internal object StremioAddonPreferences {
    private const val KEY = "niktv_stremio_addons_v1"
    private val mutex = Mutex()
    private var loaded = false
    private val mutable = MutableStateFlow(listOf(defaultTorrentioAddon))
    val addons = mutable.asStateFlow()
    val current get() = mutable.value

    fun manifestUrl(input: String): String {
        val trimmed = input.trim()
        val address = if (trimmed.startsWith("stremio://", ignoreCase = true)) "https://" + trimmed.substring(10) else trimmed
        val url = address.toHttpUrlOrNull()
        require(url != null && url.scheme == "https" && url.username.isEmpty() && url.password.isEmpty() &&
            url.fragment == null && url.encodedPath.endsWith("/manifest.json")) {
            "Enter the full HTTPS manifest.json URL from the add-on's installation page."
        }
        return url.toString()
    }

    suspend fun load(context: Context) = withContext(Dispatchers.IO) { mutex.withLock {
        if (!loaded) {
            val encoded = context.getSharedPreferences(KEY, Context.MODE_PRIVATE).getString("config", null)
            if (encoded != null) {
                // Do not silently replace a configured private endpoint when its key cannot be read.
                val decoded = runCatching {
                    val bytes = Base64.decode(encoded, Base64.NO_WRAP)
                    val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                    cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, bytes.copyOfRange(0, 12)))
                    val array = JSONArray(String(cipher.doFinal(bytes.copyOfRange(12, bytes.size)), Charsets.UTF_8))
                    (0 until array.length()).map { i -> array.getJSONObject(i).let {
                        StremioAddon(it.getString("id"), it.getString("name"), it.getString("url"), it.getBoolean("enabled"))
                    } }
                }.getOrNull()
                val retained = decoded?.let { entries -> runCatching {
                    torrentioAddonOnly(entries).map { it.copy(manifestUrl = manifestUrl(it.manifestUrl)) }
                }.getOrNull() }
                mutable.value = retained.orEmpty()
                if (retained != null && retained != decoded) runCatching { write(context, retained) }
            }
            loaded = true
        }
    } }

    suspend fun save(context: Context, entries: List<StremioAddon>) = withContext(Dispatchers.IO) { mutex.withLock {
        require(entries.size <= 1 && entries.all { it.id == "torrentio" }) { "Only Torrentio can be configured." }
        val normalized = entries.map { it.copy(name = "Torrentio", manifestUrl = manifestUrl(it.manifestUrl)) }
        write(context, normalized)
        mutable.value = normalized
        loaded = true
    } }

    private fun write(context: Context, entries: List<StremioAddon>) {
        val json = JSONArray().apply { entries.forEach { put(JSONObject().put("id", it.id).put("name", it.name)
            .put("url", it.manifestUrl).put("enabled", it.enabled)) } }.toString()
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key())
        val encoded = Base64.encodeToString(cipher.iv + cipher.doFinal(json.toByteArray(Charsets.UTF_8)), Base64.NO_WRAP)
        check(context.getSharedPreferences(KEY, Context.MODE_PRIVATE).edit().putString("config", encoded).commit()) { "Could not save add-ons." }
    }

    private fun key(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(KEY, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(KeyGenParameterSpec.Builder(KEY, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
        }.generateKey()
    }
}
