package com.nikhil.niktv.torrent

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** A manual stop belongs to one next episode, not the viewer's global prefetch setting. */
internal class NextEpisodeDownloadPolicy {
    private var target: String? = null
    private var cancelledTarget: String? = null
    var freshDownload = false
        private set
    private val pause = MutableStateFlow(false)
    val paused: StateFlow<Boolean> = pause
    val cancelled get() = target != null && target == cancelledTarget
    fun select(key: String) {
        if (target != key) { target = key; cancelledTarget = null; pause.value = false; freshDownload = false }
    }
    fun pause() { if (target != null && !cancelled) pause.value = true }
    fun cancel() { cancelledTarget = target; pause.value = false }
    fun resume() { cancelledTarget = null; pause.value = false }
    fun redownload() { resume(); freshDownload = true }
    fun canStart(background: Boolean): Boolean = !background || !cancelled
}
