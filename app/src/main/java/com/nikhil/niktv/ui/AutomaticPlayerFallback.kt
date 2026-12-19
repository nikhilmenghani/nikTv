package com.nikhil.niktv.ui

import androidx.media3.common.PlaybackException
import com.nikhil.niktv.model.CatalogType
import com.nikhil.niktv.model.PlaybackEngine

/** One compatible-engine handoff per attempt. Never change a preference or resolve a link. */
internal class AutomaticPlayerFallback {
    private var claimed = false
    fun claimSwitch(preference: PlaybackEngine, compatible: Boolean): Boolean {
        if (claimed || preference != PlaybackEngine.AUTO || !compatible) return false
        claimed = true
        return true
    }

    fun onTimeout(preference: PlaybackEngine, current: PlaybackEngine, compatible: Boolean): PlaybackEngine? {
        val next = when (current) {
            PlaybackEngine.VLC -> PlaybackEngine.MEDIA3
            PlaybackEngine.MEDIA3, PlaybackEngine.EXOPLAYER -> PlaybackEngine.VLC
            else -> return null
        }
        return next.takeIf { claimSwitch(preference, compatible) }
    }

    fun claimContainer(preference: PlaybackEngine, compatibleVlc: Boolean, errorCode: Int, httpStatus: Int?): Boolean {
        if (httpStatus != null ||
            errorCode !in setOf(PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED,
                PlaybackException.ERROR_CODE_PARSING_MANIFEST_UNSUPPORTED)) return false
        return claimSwitch(preference, compatibleVlc)
    }
}

/** Before preparation finishes, the requested resume clock is more reliable than a zero timeline. */
internal fun containerFallbackPosition(type: CatalogType, position: Long, requestedResume: Long, hasPlayed: Boolean): Long =
    playbackRestartPosition(type, if (hasPlayed) position else maxOf(position, requestedResume))
