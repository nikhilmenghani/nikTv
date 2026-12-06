package com.nikhil.niktv.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import android.util.Log
import com.nikhil.niktv.BuildConfig
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.IOException
import java.net.URLEncoder
import java.security.KeyStore
import java.util.concurrent.TimeUnit
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Device-owned GitHub credentials; local debug builds may supply an initial token. */
object RemoteCredentials {
    private const val PREFS = "github_remote_credentials"
    private const val KEY_ALIAS = "niktv_github_remote_credentials_v1"
    private const val CREDENTIAL_SCHEMA = 7 // Refresh clients that cached schema 6 before MovieBox was provisioned.
    private const val REFRESH_MILLIS = 24 * 60 * 60 * 1000L
    private val mutex = Mutex()
    private val http = OkHttpClient.Builder().callTimeout(30, TimeUnit.SECONDS).build()

    private fun activeAccount(context: Context): String? = context.applicationContext
        .getSharedPreferences("github_configuration_accounts", Context.MODE_PRIVATE).getString("active", null)
    private fun preferences(context: Context, accountId: String? = activeAccount(context)): android.content.SharedPreferences =
        context.applicationContext.getSharedPreferences(if (accountId == null) PREFS else "${PREFS}_account_$accountId", Context.MODE_PRIVATE)

    /** Private configuration is device-owned, but its cached secrets and connection belong to
     * one GitHub account. A second account never sees the first account's portal credentials. */
    @Synchronized fun activateAccount(context: Context, accountId: String, login: String = "") {
        require(accountId.toLongOrNull() != null) { "A numeric GitHub account ID is required." }
        val selector = context.applicationContext.getSharedPreferences("github_configuration_accounts", Context.MODE_PRIVATE)
        if (selector.getString("legacy_adopted", null) == null) {
            val source = preferences(context, null)
            val destination = preferences(context, accountId)
            val legacyOwner = source.getString("owner", "nikhilmenghani").orEmpty()
            if (destination.all.isEmpty() && login.isNotBlank() && legacyOwner.equals(login, ignoreCase = true)) {
                val editor = destination.edit()
                source.all.forEach { (name, value) -> when (value) {
                    is String -> editor.putString(name, value)
                    is Long -> editor.putLong(name, value)
                    is Int -> editor.putInt(name, value)
                    is Boolean -> editor.putBoolean(name, value)
                } }
                editor.commit()
            }
            // A different account may be connected first. Keep the unassigned legacy namespace
            // available for its matching owner instead of making that owner's later return lose it.
            if (login.isNotBlank() && legacyOwner.equals(login, ignoreCase = true))
                selector.edit().putString("legacy_adopted", accountId).commit()
        }
        selector.edit().putString("active", accountId).commit()
        val selected = preferences(context, accountId)
        values = effectiveValues(context, parseKnownValues(decrypt(selected.getString("cached_values", null))))
        lastUpdatedAt = selected.getLong("updated_at", 0L)
    }

    @Synchronized fun disconnect(context: Context) {
        preferences(context).edit().remove("token").putBoolean("manually_configured", false).commit()
        context.applicationContext.getSharedPreferences("github_configuration_accounts", Context.MODE_PRIVATE)
            .edit().putString("active", "disconnected").commit()
        values = emptyMap()
        lastUpdatedAt = 0L
    }

    /** Rotate only an account token copy; an independently supplied configuration token stays
     * independent. Secrets are compared in memory and never leave Keystore-protected storage. */
    @Synchronized fun replaceAccountToken(context: Context, previousToken: String, replacementToken: String): Boolean {
        if (previousToken.isBlank() || replacementToken.isBlank()) return false
        val selected = preferences(context)
        if (decrypt(selected.getString("token", null)) != previousToken) return false
        selected.edit().putString("token", encrypt(replacementToken.trim())).putLong("attempted_at", 0L).commit()
        return true
    }

    var values by mutableStateOf<Map<String, String>>(emptyMap())
        private set
    var lastUpdatedAt by mutableStateOf(0L)
        private set

    fun initialize(context: Context) {
        val prefs = preferences(context)
        if (!prefs.contains("manually_configured") && !prefs.getString("token", null).isNullOrBlank()) {
            prefs.edit().putBoolean("manually_configured", true).apply()
        }
        importLocalDebugToken(context)
        importEmbeddedDebugToken(context)
        values = effectiveValues(context, parseKnownValues(decrypt(prefs.getString("cached_values", null))))
        importLocalDebugCricketConfiguration(context)
        importLocalDebugSportsConfiguration(context)
        lastUpdatedAt = prefs.getLong("updated_at", 0L)
    }

    /** Seeds a fresh local debug install; a saved token always takes precedence. */
    private fun importEmbeddedDebugToken(context: Context) {
        if (!BuildConfig.DEBUG || BuildConfig.LOCAL_GITHUB_TOKEN.isBlank() || token(context).isNotBlank()) return
        try {
            saveConnection(context, BuildConfig.LOCAL_GITHUB_TOKEN, owner(context), repository(context),
                filePath(context), manuallyEntered = false)
        } catch (error: Exception) {
            Log.w("NikTvLocalCredentials", "Could not initialize local debug credentials", error)
        }
    }

    /** Consumes a token delivered through `adb run-as` after a local debug install. */
    private fun importLocalDebugToken(context: Context) {
        if (!BuildConfig.DEBUG) return
        val file = context.applicationContext.filesDir.resolve("local_github_token_import")
        if (!file.isFile) return
        try {
            val token = file.readText(Charsets.UTF_8).trim()
            val prefs = preferences(context)
            if (token.isNotBlank() && !prefs.getBoolean("manually_configured", false)) {
                saveConnection(context, token, owner(context), repository(context), filePath(context),
                    manuallyEntered = false)
            }
        } catch (error: Exception) {
            Log.w("NikTvLocalCredentials", "Could not import locally provisioned token", error)
        } finally {
            file.delete()
        }
    }

    fun get(name: String): String = values[name].orEmpty().trim()

    /** Join the one upgrade refresh before authenticating an obsolete saved default.
     * GitHub unavailability never blocks the app indefinitely or removes local credentials. */
    internal suspend fun currentStalkerConnection(context: Context, profile: com.nikhil.niktv.model.PortalProfile): com.nikhil.niktv.model.PortalProfile {
        if (profile.portalType != com.nikhil.niktv.model.PortalType.STALKER) return profile
        val capturedAccount = activeAccount(context)
        if (configured(context) && preferences(context).getInt("credential_schema", 0) < CREDENTIAL_SCHEMA) {
            try { kotlinx.coroutines.withTimeoutOrNull(8_000L) { refresh(context) } }
            catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
            catch (_: Exception) { /* Use the last known private configuration when offline. */ }
        }
        if (activeAccount(context) != capturedAccount) throw kotlinx.coroutines.CancellationException("Configuration account changed")
        return configuredStalkerConnection(profile, values)
    }

    /** Explicitly imported API configuration stays device-local and encrypted. */
    fun saveLocalCricketConfiguration(context: Context, raw: String) {
        require(raw.toByteArray().size <= 65_536) { "The Cricbuzz configuration file is too large." }
        val local = parseKnownValues(raw).filterKeys { it in CRICKET_KEYS }
        require(local["NIKTV_CRICBUZZ_AUTH_KEY"].orEmpty().isNotBlank()) { "The file does not contain a Cricbuzz API configuration." }
        val prefs = preferences(context)
        prefs.edit().putString("local_cricket_values", encrypt(JSONObject(local).toString())).commit()
        values = effectiveValues(context, parseKnownValues(decrypt(prefs.getString("cached_values", null))))
    }

    private fun effectiveValues(context: Context, remote: Map<String, String>): Map<String, String> {
        val embedded = if (BuildConfig.DEBUG) mapOf(
            "NIKTV_CRICBUZZ_AUTH_KEY" to BuildConfig.NIKTV_CRICBUZZ_AUTH_KEY,
            "NIKTV_CRICBUZZ_AUTH_MODE" to BuildConfig.NIKTV_CRICBUZZ_AUTH_MODE,
            "NIKTV_CRICBUZZ_APP_VERSION" to BuildConfig.NIKTV_CRICBUZZ_APP_VERSION,
        ) else emptyMap()
        val sports = parseKnownValues(decrypt(preferences(context).getString("local_sports_values", null)))
            .filterKeys { it in SPORTS_KEYS }
        return mergeCredentialValues(embedded, localCricketValues(context) + sports, remote)
    }

    /** Local Sports decoder provisioning follows the same encrypted, account-scoped storage as remote values. */
    private fun importLocalDebugSportsConfiguration(context: Context) {
        if (!BuildConfig.DEBUG) return
        val file = context.applicationContext.filesDir.resolve("local_sports_configuration_import")
        if (!file.isFile) return
        try {
            require(file.length() <= 65_536)
            val local = parseKnownValues(file.readText(Charsets.UTF_8)).filterKeys { it in SPORTS_KEYS }
            require(local.isNotEmpty())
            val prefs = preferences(context)
            prefs.edit().putString("local_sports_values", encrypt(JSONObject(local).toString())).commit()
            values = effectiveValues(context, parseKnownValues(decrypt(prefs.getString("cached_values", null))))
        } catch (_: Exception) {
            Log.w("NikTvLocalCredentials", "Could not import Sports configuration")
        } finally { file.delete() }
    }

    /** Synced nonblank values replace legacy imports; local builds work before the first sync. */
    internal fun mergeCredentialValues(embedded: Map<String, String>, local: Map<String, String>,
                                       remote: Map<String, String>): Map<String, String> =
        embedded.filterValues { it.isNotBlank() } + local.filterValues { it.isNotBlank() } +
            remote.filterValues { it.isNotBlank() }

    private fun localCricketValues(context: Context): Map<String, String> = parseKnownValues(decrypt(
        preferences(context).getString("local_cricket_values", null)
    )).filterKeys { it in CRICKET_KEYS }

    private fun importLocalDebugCricketConfiguration(context: Context) {
        if (!BuildConfig.DEBUG) return
        val file = context.applicationContext.filesDir.resolve("local_cricket_configuration_import")
        if (!file.isFile) return
        try {
            require(file.length() <= 65_536)
            saveLocalCricketConfiguration(context, file.readText(Charsets.UTF_8))
        } catch (_: Exception) {
            Log.w("NikTvLocalCredentials", "Could not import Cricbuzz configuration")
        } finally { file.delete() }
    }

    fun configured(context: Context): Boolean =
        token(context).isNotBlank() && owner(context).isNotBlank() &&
            repository(context).isNotBlank() && filePath(context).isNotBlank()

    fun canPairDevices(context: Context): Boolean =
        preferences(context)
            .getBoolean("manually_configured", false) && configured(context)

    fun pairingConfiguration(context: Context): String {
        require(canPairDevices(context)) { "Only a device with a manually entered token can pair another device." }
        return JSONObject().put("token", token(context)).put("owner", owner(context))
            .put("repository", repository(context)).put("path", filePath(context)).toString()
    }

    fun savePairedConnection(context: Context, configuration: String) {
        val json = JSONObject(configuration)
        saveConnection(context, json.getString("token"), json.getString("owner"),
            json.getString("repository"), json.getString("path"), manuallyEntered = false)
    }

    fun owner(context: Context): String =
        preferences(context)
            .getString("owner", "nikhilmenghani").orEmpty()

    internal fun exportDeviceConfiguration(context: Context): RemoteConfigurationBackup? {
        val savedToken = token(context)
        if (savedToken.isBlank() && values.isEmpty()) return null
        return RemoteConfigurationBackup(savedToken, owner(context), repository(context), filePath(context),
            values.toSortedMap(), canPairDevices(context))
    }

    internal fun validateDeviceConfiguration(backup: RemoteConfigurationBackup?) {
        if (backup == null || backup.token.isBlank()) return
        require(REPOSITORY_PATTERN.matches(backup.owner.trim())) { "Invalid private configuration owner" }
        require(REPOSITORY_PATTERN.matches(backup.repository.trim())) { "Invalid private configuration repository" }
        require(backup.path.isNotBlank() && backup.path.split('/').none { it.isBlank() || it == "." || it == ".." }) {
            "Invalid private configuration file path"
        }
    }

    internal fun reloadAfterRestoreRollback(context: Context) {
        val prefs = preferences(context)
        values = effectiveValues(context, parseKnownValues(decrypt(prefs.getString("cached_values", null))))
        lastUpdatedAt = prefs.getLong("updated_at", 0L)
    }

    internal fun restoreDeviceConfiguration(context: Context, backup: RemoteConfigurationBackup?) {
        validateDeviceConfiguration(backup)
        val prefs = preferences(context)
        prefs.edit().clear().commit()
        if (backup != null) {
            if (backup.token.isNotBlank()) saveConnection(context, backup.token, backup.owner, backup.repository,
                backup.path, manuallyEntered = backup.administrator)
            val known = backup.values.filterKeys { it in KNOWN_KEYS }
            prefs.edit().putString("cached_values", encrypt(JSONObject(known).toString())).commit()
            values = effectiveValues(context, known)
        } else values = effectiveValues(context, emptyMap())
        lastUpdatedAt = 0L
    }

    fun repository(context: Context): String =
        preferences(context)
            .getString("repository", "myenv").orEmpty().substringAfterLast('/')

    fun filePath(context: Context): String =
        preferences(context)
            .getString("file_path", ".env").orEmpty()

    fun saveConnection(context: Context, token: String, owner: String, repository: String, path: String) {
        saveConnection(context, token, owner, repository, path, manuallyEntered = true)
    }

    private fun saveConnection(context: Context, token: String, owner: String, repository: String,
                               path: String, manuallyEntered: Boolean) {
        require(REPOSITORY_PATTERN.matches(owner.trim())) { "Enter a valid GitHub owner." }
        require(REPOSITORY_PATTERN.matches(repository.trim())) { "Enter the repository name only." }
        require(path.isNotBlank()) { "Enter the configuration file path." }
        require(path.split('/').none { it.isBlank() || it == "." || it == ".." }) { "Enter a valid file path." }
        val prefs = preferences(context)
        val effectiveToken = token.trim().ifBlank { token(context) }
        require(effectiveToken.isNotBlank()) { "Enter a GitHub token or configure one in GitHub backup settings." }
        prefs.edit()
            .putString("token", encrypt(effectiveToken))
            .putBoolean("manually_configured", manuallyEntered &&
                (token.isNotBlank() || prefs.getBoolean("manually_configured", false)))
            .putString("owner", owner.trim())
            .putString("repository", repository.trim())
            .putString("file_path", path.trim().trimStart('/'))
            .putLong("updated_at", 0L)
            .putLong("attempted_at", 0L)
            .apply()
        lastUpdatedAt = 0L
    }

    suspend fun refresh(context: Context, force: Boolean = false): Boolean = mutex.withLock {
        val app = context.applicationContext
        val capturedAccount = activeAccount(app)
        if (!configured(app)) return@withLock false
        val prefs = preferences(app, capturedAccount)
        if (!force && prefs.getInt("attempted_schema", prefs.getInt("credential_schema", 0)) == CREDENTIAL_SCHEMA && System.currentTimeMillis() - prefs.getLong("attempted_at", 0L) < REFRESH_MILLIS) {
            return@withLock false
        }
        prefs.edit().putLong("attempted_at", System.currentTimeMillis()).putInt("attempted_schema", CREDENTIAL_SCHEMA).apply()
        val token = decrypt(prefs.getString("token", null)).ifBlank {
            if (capturedAccount == null) GitHubBackupManager(app).deviceToken() else ""
        }
        val owner = prefs.getString("owner", "nikhilmenghani").orEmpty()
        val repo = prefs.getString("repository", "myenv").orEmpty().substringAfterLast('/')
        require(REPOSITORY_PATTERN.matches(owner) && REPOSITORY_PATTERN.matches(repo)) { "Invalid GitHub repository." }
        val encodedPath = prefs.getString("file_path", ".env").orEmpty().split('/').joinToString("/") { encode(it) }
        val url = "https://api.github.com/repos/$owner/$repo/contents/$encodedPath"
        val request = Request.Builder().url(url)
            .header("Authorization", "Bearer $token")
            .header("Accept", "application/vnd.github.raw+json")
            .header("X-GitHub-Api-Version", "2022-11-28")
            .build()
        val fetched = withContext(Dispatchers.IO) {
            http.newCall(request).readCancellable { response ->
                if (!response.isSuccessful) throw IOException("GitHub returned HTTP ${response.code}. Check repository access and file path.")
                response.body?.string() ?: throw IOException("GitHub returned an empty file.")
            }
        }
        val parsed = rememberStalkerDefaults(parseKnownValues(decrypt(prefs.getString("cached_values", null))), parseKnownValues(fetched))
        require(parsed.isNotEmpty()) { "The file does not contain NikTV credential keys." }
        val now = System.currentTimeMillis()
        prefs.edit()
            .putString("cached_values", encrypt(JSONObject(parsed).toString()))
            .putInt("credential_schema", CREDENTIAL_SCHEMA)
            .putLong("updated_at", now)
            .apply()
        // An account switch during the request can cache its own response, but must never
        // replace the newly selected account's in-memory portal configuration.
        if (activeAccount(app) == capturedAccount) {
            values = effectiveValues(app, parsed)
            lastUpdatedAt = now
        }
        true
    }

    fun schedule(context: Context) {
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            "github_remote_credentials_daily",
            ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<RemoteCredentialsWorker>(24, TimeUnit.HOURS).build(),
        )
    }

    private fun token(context: Context): String = decrypt(
        preferences(context).getString("token", null)
    ).ifBlank { if (activeAccount(context) == null) GitHubBackupManager(context).deviceToken() else "" }

    internal fun parseKnownValues(raw: String): Map<String, String> =
        decodeValues(raw).filterKeys { it in KNOWN_KEYS }

    private fun decodeValues(raw: String): Map<String, String> {
        if (raw.isBlank()) return emptyMap()
        if (raw.trimStart().startsWith('{')) {
            val json = JSONObject(raw)
            return json.keys().asSequence().associateWith { json.optString(it) }
        }
        return raw.lineSequence().mapNotNull { source ->
            val line = source.trim().removePrefix("export ").trim()
            if (line.isBlank() || line.startsWith('#') || '=' !in line) return@mapNotNull null
            val key = line.substringBefore('=').trim()
            if (!KEY_PATTERN.matches(key)) return@mapNotNull null
            val value = line.substringAfter('=').trim()
            key to when {
                value.length >= 2 && value.first() == '"' && value.last() == '"' -> value.drop(1).dropLast(1)
                value.length >= 2 && value.first() == '\'' && value.last() == '\'' -> value.drop(1).dropLast(1)
                else -> value
            }
        }.toMap()
    }

    private fun encode(value: String): String = URLEncoder.encode(value, "UTF-8").replace("+", "%20")

    private fun encrypt(value: String): String {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key())
        return Base64.encodeToString(cipher.iv + cipher.doFinal(value.toByteArray()), Base64.NO_WRAP)
    }

    private fun decrypt(encoded: String?): String = runCatching {
        if (encoded.isNullOrBlank()) return@runCatching ""
        val bytes = Base64.decode(encoded, Base64.NO_WRAP)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, bytes.copyOfRange(0, 12)))
        String(cipher.doFinal(bytes.copyOfRange(12, bytes.size)), Charsets.UTF_8)
    }.getOrDefault("")

    private fun key(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(KeyGenParameterSpec.Builder(KEY_ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .build())
        }.generateKey()
    }

    private val SPORTS_KEYS = setOf("NIKTV_PLAYFY_AES_KEY", "NIKTV_PLAYFY_AES_IV", "NIKTV_PLAYFY_API_URL")
    private val KNOWN_KEYS = SPORTS_KEYS + setOf(
        "NIKTV_DEFAULT_PROFILE_NAME", "NIKTV_DEFAULT_PORTAL_URL", "NIKTV_DEFAULT_MAC_ADDRESS",
        "NIKTV_DEFAULT_SERIAL_NUMBER", STALKER_PREVIOUS_IDENTITIES, "NIKTV_XTREAM_PROFILE_NAME", "NIKTV_XTREAM_PORTAL_URL",
        "NIKTV_XTREAM_USERNAME", "NIKTV_XTREAM_PASSWORD", "NIKTV_TMDB_API_KEY",
        "NIKTV_TMDB_READ_ACCESS_TOKEN", "OPEN_SUBTITLES_KEY", "G_TOKEN",
        "NIKTV_MOVIEBOX_SIGNING_KEY",
        "NIKTV_CRICKET_HIGHLIGHTS_URL", "NIKTV_CRICKET_HIGHLIGHTS_TOKEN",
        "NIKTV_CRICBUZZ_AUTH_KEY", "NIKTV_CRICBUZZ_AUTH_MODE", "NIKTV_CRICBUZZ_APP_VERSION",
        "NIKTV_CRICFY_AES_KEY_1", "NIKTV_CRICFY_AES_IV_1",
        "NIKTV_CRICFY_AES_KEY_2", "NIKTV_CRICFY_AES_IV_2",
    )
    private val CRICKET_KEYS = KNOWN_KEYS.filter { it.startsWith("NIKTV_CRICBUZZ_") }.toSet()
    private val KEY_PATTERN = Regex("[A-Za-z_][A-Za-z0-9_]*")
    private val REPOSITORY_PATTERN = Regex("[A-Za-z0-9_.-]+")
}

class RemoteCredentialsWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = try {
        awaitSetupRecovery(applicationContext)
        RemoteCredentials.refresh(applicationContext)
        Result.success()
    } catch (_: Exception) {
        // A bad token or missing file should wait for the next daily attempt,
        // rather than repeatedly querying the private repository.
        Result.success()
    }
}
