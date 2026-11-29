package com.nikhil.niktv.data

import android.content.Context
import android.util.Log
import androidx.work.*
import com.nikhil.niktv.model.SeriesStartSeason
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.TimeUnit

internal object NewEpisodeNotificationScheduler {
    private const val WORK = "niktv-new-episodes"
    fun enabled(context: Context): Boolean = context.getSharedPreferences("episode_notifications", Context.MODE_PRIVATE)
        .getBoolean("background_enabled", false)
    fun setEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences("episode_notifications", Context.MODE_PRIVATE).edit().putBoolean("background_enabled", enabled).apply()
        initialize(context)
    }
    fun initialize(context: Context) {
        val manager = WorkManager.getInstance(context)
        if (!enabled(context) || !NewEpisodeNotifications.supported(context)) {
            manager.cancelUniqueWork(WORK)
            return
        }
        manager.enqueueUniquePeriodicWork(WORK, ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<NewEpisodeNotificationWorker>(15, TimeUnit.MINUTES)
                .setInitialDelay(15, TimeUnit.MINUTES)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build())
    }
}

class NewEpisodeNotificationWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        awaitSetupRecovery(applicationContext)
        if (!NewEpisodeNotificationScheduler.enabled(applicationContext) || !NewEpisodeNotifications.supported(applicationContext) || CatalogPlaybackActivity.playing) return Result.success()
        val users = UserSyncStore.get(applicationContext)
        val accountId = users.selectedAccount.value ?: return Result.success()
        val userProfiles = users.profiles.first()
        val portal = StalkerPortalClient(applicationContext)
        var failed = false
        NewEpisodeNotifications.refreshMutex.withLock {
            for (userProfile in userProfiles) {
            val owner = UserScope(accountId, userProfile.id)
            val store = ProfileStore(applicationContext).scoped(owner)
            val profiles = store.profiles.first()
            for (profile in profiles) {
                if (users.selectedAccount.value != accountId) return Result.success()
                val due = store.watchedSeries.first().filter {
                    it.profileKey == profile.cacheKey() &&
                        episodeCheckDue(it.checkedAtMillis, System.currentTimeMillis())
                }
                if (due.isEmpty()) continue
                try {
                    val session = withTimeoutOrNull(20_000L) { portal.authenticate(profile) }
                        ?: error("Profile check timed out")
                    for (watched in due) {
                        try {
                            val latest = withTimeoutOrNull(30_000L) { portal.episodeSeason(session, watched.series, SeriesStartSeason.LAST) }
                                ?: error("Episode check timed out")
                            if (users.selectedAccount.value != accountId) return Result.success()
                            store.recordEpisodeDiscovery(watched.key, latest.episodes, System.currentTimeMillis())?.let {
                                NewEpisodeNotifications.post(applicationContext, profile.name, it)
                            }
                        } catch (cancelled: CancellationException) { throw cancelled }
                        catch (_: Exception) {
                            failed = true
                            Log.w("NikTvNewEpisodes", "Episode check failed; subscription remains due for retry")
                        }
                        delay(1_200L)
                    }
                } catch (cancelled: CancellationException) { throw cancelled }
                catch (_: Exception) {
                    failed = true
                    Log.w("NikTvNewEpisodes", "Profile check failed; subscriptions remain due for retry")
                }
            }
            }
        }
        return if (failed) Result.retry() else Result.success()
    }
}
