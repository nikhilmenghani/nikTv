package com.nikhil.niktv.sports

import android.content.Context
import android.content.Intent
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.LiveTv
import com.nikhil.niktv.data.*
import com.nikhil.niktv.discovery.DirectPortalAction
import com.nikhil.niktv.ui.findActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** Live channels share the native player shell, with their own catalogue and profile library. */
class FlixQuestLiveActivity : SportsActivity() {
    override val isFlixQuestLivePortal = true
}

internal fun openFlixQuestLive(context: Context, focusPortal: Boolean = false) {
    val intent = Intent(context, FlixQuestLiveActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NO_ANIMATION)
        .putExtra("niktv.focus_opened_portal", focusPortal)
    if (context.findActivity() == null) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    context.startActivity(intent, android.app.ActivityOptions.makeCustomAnimation(context, 0, 0).toBundle())
}

internal fun flixQuestLivePortalAction(context: Context, hidden: Set<String>, scope: CoroutineScope,
    selected: Boolean = false): DirectPortalAction? =
    if (ProfilePortalAccess.FLIXQUEST_LIVE in hidden) null else DirectPortalAction("FlixQuest Live", Icons.Default.LiveTv,
        selected = selected, id = "flixquest_live", opensNewWindow = true, open = {
            if (!selected) scope.launch {
                val users = UserSyncStore.get(context)
                val owner = users.selectedScope.value ?: return@launch
                if (ProfilePortalAccess.FLIXQUEST_LIVE in ProfilePortalAccess.hidden(context, owner)) return@launch
                users.rememberDestination(owner, ViewerDestination(ViewerDestinationKind.FLIXQUEST_LIVE))
                openFlixQuestLive(context)
            }
        })
