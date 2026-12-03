package com.nikhil.niktv.sports

import android.content.Context
import com.nikhil.niktv.discovery.DirectPortalAction
import kotlinx.coroutines.CoroutineScope

/** Live channels share the native player shell, with their own catalogue and profile library. */
class FlixQuestLiveActivity : SportsActivity() {
    override val isFlixQuestLivePortal = true
}

/** Compatibility entry for saved destinations from older app versions. */
internal fun openFlixQuestLive(context: Context, focusPortal: Boolean = false) = context.openSports(focusPortal)

/** FlixQuest is now a source within Sports, so it has no separate portal button. */
internal fun flixQuestLivePortalAction(context: Context, hidden: Set<String>, scope: CoroutineScope,
    selected: Boolean = false): DirectPortalAction? = null
