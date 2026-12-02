package com.nikhil.niktv.ui

import androidx.media3.common.C
import androidx.media3.common.Player

/** Do not silently play audio when a video source has no remaining usable decoder. */
internal class VideoDecoderAvailabilityGuard(private val onUnavailable: () -> Unit) : Player.Listener {
    private var reported = false

    override fun onEvents(player: Player, events: Player.Events) {
        if (reported || player.playbackState != Player.STATE_READY ||
            C.TRACK_TYPE_VIDEO in player.trackSelectionParameters.disabledTrackTypes ||
            !videoDecoderUnavailable(player.currentTracks)) return
        reported = true
        // Stop before presenting recovery: READY otherwise looks like successful
        // playback and continues saving progress against an invisible picture.
        player.stop()
        onUnavailable()
    }
}
