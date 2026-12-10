package com.nikhil.niktv.sports

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.nikhil.niktv.ui.*
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@Composable internal fun SportsLogo(url: String, label: String, modifier: Modifier) {
    var failed by remember(url) { mutableStateOf(url.isBlank()) }
    Box(modifier, contentAlignment = Alignment.Center) {
        if (failed) Icon(Icons.Default.LiveTv, null, Modifier.fillMaxSize(.65f), tint = SportsMuted)
        if (url.isNotBlank()) AsyncImage(url, label, Modifier.fillMaxSize(), contentScale = ContentScale.Fit,
            onError = { failed = true }, onSuccess = { failed = false })
    }
}

internal val SportsWarning = Color(0xFFF3BE62)

@Composable private fun SportsTile(modifier: Modifier, label: String, click: () -> Unit, menu: () -> Unit, flagged: Boolean = false,
    content: @Composable ColumnScope.() -> Unit) {
    var focused by remember { mutableStateOf(false) }
    Surface(modifier.onFocusChanged { focused = it.isFocused }.semantics { contentDescription = label }
        .remoteCombinedClickable(click, menu, showIndication = false), shape = SportsShape,
        color = if (focused) Color(0xFF292F3B) else SportsSurface, contentColor = Color.White,
        border = BorderStroke(if (focused) 2.dp else 1.dp, if (focused) Color.White else if (flagged) SportsWarning else Color(0xFF353C49))) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp), content = content)
    }
}

@Composable internal fun SportsChannelTile(channel: SportsChannel, favourite: Boolean, modifier: Modifier,
    click: () -> Unit, menu: () -> Unit, flag: SportsChannelFlag? = null, modern: Boolean = false) {
    if (modern) {
        SportsHomeTile(channel.title, listOfNotNull(channel.group.ifBlank { channel.category }.takeIf(String::isNotBlank), flag?.label).joinToString(" · "),
            sportsOrigin(channel).label(), modifier, click, menu, favourite = favourite, flag = flag) {
            SportsCardLogo(channel.image)
        }
        return
    }
    SportsTile(modifier, channel.title, click, menu, flagged = flag != null) {
        Row(Modifier.fillMaxWidth().heightIn(min = 64.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.size(52.dp).clip(SportsShape).background(Color(0xFFF1F3F6)), contentAlignment = Alignment.Center) {
                SportsLogo(channel.image, "", Modifier.fillMaxSize().padding(5.dp))
                if (favourite) Icon(Icons.Default.Favorite, "Favourite", Modifier.align(Alignment.TopEnd).padding(2.dp).size(14.dp), tint = MaterialTheme.colorScheme.primary)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(channel.title, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, minLines = 2, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (flag != null) SportsFlagLabel(flag) else Text(channel.group.ifBlank { channel.category }.ifBlank { "Channel" }, color = SportsMuted, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable internal fun SportsCategoryTile(category: SportsCategory, modifier: Modifier, click: () -> Unit, menu: () -> Unit, modern: Boolean = false) {
    if (modern) {
        SportsHomeTile(category.title, "Browse channels", sportsOrigin(category).label(), modifier, click, menu) {
            SportsCardLogo(category.image)
        }
        return
    }
    SportsTile(modifier, category.title, click, menu) {
        Row(Modifier.fillMaxWidth().heightIn(min = 64.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.size(48.dp).clip(SportsShape).background(Color(0xFFF1F3F6))) { SportsLogo(category.image, "", Modifier.fillMaxSize().padding(5.dp)) }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(category.title, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, minLines = 2, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(if (category.custom) "Your playlist" else if (category.isPlaylist) "Playlist" else "Channels", color = SportsMuted, style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}

@Composable internal fun SportsEventTile(event: SportsEvent, now: Instant, favourite: Boolean, modifier: Modifier,
    click: () -> Unit, menu: () -> Unit, flag: SportsChannelFlag? = null, modern: Boolean = false) {
    val configuration = LocalConfiguration.current
    val television = LocalContext.current.isTvLikeDevice(configuration)
    if (modern && !television && (configuration.smallestScreenWidthDp < 600 || configuration.screenWidthDp < 600)) {
        CompactSportsEventTile(event, now, favourite, modifier, click, menu, flag)
        return
    }
    if (modern) {
        val subtitle = listOfNotNull(event.sport, sportsEventTime(event), sportsEventClock(event, now), flag?.label).filter(String::isNotBlank).joinToString(" · ")
        SportsHomeTile(event.title, subtitle, sportsOrigin(event.catalogue, event.slug).label(), modifier, click, menu,
            live = event.status(now) == SportsStatus.LIVE, favourite = favourite, flag = flag) {
            if (event.teamA.isBlank() || event.teamB.isBlank() || event.teamA.equals(event.teamB, true)) {
                SportsCardLogo(event.image.ifBlank { event.teamAFlag.ifBlank { event.teamBFlag } })
            } else Row(Modifier.align(Alignment.TopCenter).fillMaxWidth().fillMaxHeight(.55f).padding(start = 12.dp, end = 12.dp, top = 28.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally)) {
                SportsLogo(event.teamAFlag.ifBlank { event.image }, "", Modifier.heightIn(max = 38.dp).fillMaxHeight().aspectRatio(1f))
                Text("vs", color = SportsMuted, style = MaterialTheme.typography.labelSmall)
                SportsLogo(event.teamBFlag.ifBlank { event.image }, "", Modifier.heightIn(max = 38.dp).fillMaxHeight().aspectRatio(1f))
            }
        }
        return
    }
    SportsTile(modifier, event.title, click, menu, flagged = flag != null) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            SportsLogo(event.image, "", Modifier.size(20.dp))
            Text(listOf(event.sport, event.competition).filter(String::isNotBlank).joinToString(" · "), Modifier.weight(1f),
                color = SportsMuted, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (event.isHot) Icon(Icons.Default.LocalFireDepartment, "Featured", Modifier.size(17.dp), tint = MaterialTheme.colorScheme.primary)
            if (favourite) Icon(Icons.Default.Favorite, "Favourite", Modifier.size(17.dp), tint = MaterialTheme.colorScheme.primary)
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TeamBadge(event.teamAFlag, event.teamA.ifBlank { event.title }, Modifier.weight(1f))
            Text("vs", color = SportsMuted, style = MaterialTheme.typography.labelSmall)
            TeamBadge(event.teamBFlag, event.teamB, Modifier.weight(1f))
        }
        Text(event.title, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, minLines = 2, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Text(sportsEventTime(event), color = SportsMuted, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(sportsEventClock(event, now), color = if (event.status(now) == SportsStatus.LIVE) MaterialTheme.colorScheme.primary else Color.White,
            style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (flag != null) SportsFlagLabel(flag)
    }
}

/** Phone events are horizontal summaries, rather than full-width poster cards. */
@Composable
private fun CompactSportsEventTile(event: SportsEvent, now: Instant, favourite: Boolean, modifier: Modifier,
    click: () -> Unit, menu: () -> Unit, flag: SportsChannelFlag?) {
    var focused by remember { mutableStateOf(false) }
    val directional = LocalInputModeManager.current.inputMode == InputMode.Keyboard
    val showFocus = focused && directional
    val fontScale = LocalDensity.current.fontScale.coerceAtLeast(1f)
    val live = event.status(now) == SportsStatus.LIVE
    Surface(modifier.heightIn(min = 112.dp * fontScale).onFocusChanged { focused = it.isFocused }
        .semantics { contentDescription = event.title }
        .remoteCombinedClickable(click, menu, showIndication = false), shape = SportsShape,
        color = if (showFocus) Color(0xFF292F3B) else SportsSurface, contentColor = Color.White,
        border = BorderStroke(2.dp, if (showFocus) Color.White else if (flag != null) SportsWarning else Color(0xFF353C49))) {
        Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Surface(shape = androidx.compose.foundation.shape.RoundedCornerShape(4.dp),
                    color = Color.Black.copy(alpha = .35f), contentColor = Color(0xFFB6E7DC)) {
                    Text(sportsOrigin(event.catalogue, event.slug).label(), Modifier.padding(horizontal = 5.dp, vertical = 2.dp),
                        fontSize = 10.sp, lineHeight = 12.sp, maxLines = 1)
                }
                if (favourite) Icon(Icons.Default.Favorite, "Favourite", Modifier.size(13.dp), tint = Color(0xFFFF6778))
                if (flag != null) Icon(Icons.Default.Flag, flag.label, Modifier.size(13.dp), tint = SportsWarning)
                Text(sportsEventClock(event, now).removePrefix("Live · "), Modifier.weight(1f), color = SportsMuted,
                    fontSize = 10.sp, lineHeight = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    textAlign = androidx.compose.ui.text.style.TextAlign.End)
                if (live) Surface(shape = androidx.compose.foundation.shape.RoundedCornerShape(4.dp),
                    color = Color(0xFFB10619), contentColor = Color.White) {
                    Text("LIVE", Modifier.padding(horizontal = 5.dp, vertical = 2.dp), fontSize = 10.sp, lineHeight = 12.sp)
                }
            }
            Row(Modifier.fillMaxWidth().heightIn(min = 64.dp * fontScale), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(Modifier.width(78.dp), contentAlignment = Alignment.Center) {
                    if (event.teamA.isBlank() || event.teamB.isBlank() || event.teamA.equals(event.teamB, true)) {
                        SportsLogo(event.image.ifBlank { event.teamAFlag.ifBlank { event.teamBFlag } }, "", Modifier.size(40.dp))
                    } else Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        SportsLogo(event.teamAFlag.ifBlank { event.image }, "", Modifier.size(28.dp))
                        Text("vs", color = SportsMuted, fontSize = 10.sp)
                        SportsLogo(event.teamBFlag.ifBlank { event.image }, "", Modifier.size(28.dp))
                    }
                }
                Box(Modifier.width(1.dp).height(46.dp).background(Color.White.copy(alpha = .14f)))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(event.title, fontSize = 14.sp, lineHeight = 17.sp, fontWeight = FontWeight.SemiBold,
                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(listOf(event.sport, sportsEventTime(event)).filter(String::isNotBlank).joinToString(" · "),
                        color = SportsMuted, fontSize = 11.sp, lineHeight = 13.sp,
                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

@Composable private fun SportsFlagLabel(flag: SportsChannelFlag) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Icon(Icons.Default.Flag, null, Modifier.size(14.dp), tint = SportsWarning)
        Text(flag.label, color = SportsWarning, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

internal fun sportsFlagDescription(flag: SportsChannelFlag): String {
    val time = DateTimeFormatter.ofPattern("d MMM · HH:mm").withZone(ZoneId.systemDefault()).format(Instant.ofEpochMilli(flag.updatedAt))
    return if (flag.reason == SportsFlagReason.MANUAL) "Flagged by you · $time. You can still try this channel."
        else "Playback failed · $time. Sources may recover; you can retry anytime."
}

@Composable internal fun SportsAvailabilityNotice(flag: SportsChannelFlag, clear: () -> Unit) {
    Surface(Modifier.fillMaxWidth(), color = SportsSurface, shape = SportsShape, border = BorderStroke(1.dp, SportsWarning)) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Icon(Icons.Default.Flag, null, tint = SportsWarning)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(flag.label, color = SportsWarning, fontWeight = FontWeight.SemiBold)
                Text(sportsFlagDescription(flag), color = SportsMuted, style = MaterialTheme.typography.bodySmall)
            }
            NikTvSecondaryActionButton(clear) { Text("Remove flag") }
        }
    }
}

@Composable private fun TeamBadge(url: String, name: String, modifier: Modifier) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        SportsLogo(url, "", Modifier.size(28.dp))
        Text(name, Modifier.weight(1f), style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable internal fun SportsSourceTile(stream: SportsStream, index: Int, resolving: Boolean, modifier: Modifier, enabled: Boolean, click: () -> Unit) {
    Surface(onClick = click, enabled = enabled, modifier = modifier.remoteFocusFrame(SportsShape), shape = SportsShape,
        color = SportsSurface, contentColor = Color.White, border = BorderStroke(1.dp, if (resolving) MaterialTheme.colorScheme.primary else Color(0xFF353C49))) {
        Row(Modifier.heightIn(min = 56.dp).padding(horizontal = 10.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            if (resolving) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
            else Icon(Icons.Default.PlayArrow, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(stream.title, style = MaterialTheme.typography.labelLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(if (resolving) "Preparing stream…" else "Source ${index + 1}", color = SportsMuted, style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}

@Composable internal fun SportsDetailHeader(channel: SportsChannel, event: SportsEvent?, now: Instant) {
    Surface(Modifier.fillMaxWidth(), color = SportsSurface, contentColor = Color.White, shape = SportsShape) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            SportsLogo(channel.image, "", Modifier.size(56.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Text(channel.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(event?.let { listOf(it.sport, it.competition).filter(String::isNotBlank).joinToString(" · ") } ?: channel.group.ifBlank { channel.category }, color = SportsMuted, style = MaterialTheme.typography.labelMedium)
                if (event != null) Text(sportsEventClock(event, now), color = SportsMuted, style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}

private fun sportsEventTime(event: SportsEvent): String = event.start?.let {
    DateTimeFormatter.ofPattern("EEE d MMM · HH:mm z").withZone(ZoneId.systemDefault()).format(it)
} ?: "Schedule unavailable"


/** Home's actual poster frame/fade/focus implementation, with event/channel artwork slots. */
@Composable
private fun SportsHomeTile(title: String, subtitle: String, source: String, modifier: Modifier,
    click: () -> Unit, menu: () -> Unit, live: Boolean = false, favourite: Boolean = false, flag: SportsChannelFlag? = null, art: @Composable BoxScope.() -> Unit) {
    BoxWithConstraints(modifier) {
        com.nikhil.niktv.discovery.DiscoveryPosterTile(title, null, subtitle, maxWidth,
            aspect = 16f / 11f, reduceMotion = true, titleMaxLines = 2, subtitleMaxLines = 2,
            onClick = click, onLongClick = menu, artworkContent = art, overlay = {
                Surface(Modifier.align(Alignment.TopStart).padding(8.dp), shape = androidx.compose.foundation.shape.RoundedCornerShape(5.dp),
                    color = Color.Black.copy(alpha = .55f), contentColor = Color(0xFFB6E7DC)) {
                    Text(source, Modifier.padding(horizontal = 5.dp, vertical = 3.dp), style = MaterialTheme.typography.labelSmall)
                }
                Row(Modifier.align(Alignment.TopEnd).padding(8.dp), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (favourite) Icon(Icons.Default.Favorite, "Favourite", Modifier.size(15.dp), tint = Color(0xFFFF6778))
                    if (flag != null) Icon(Icons.Default.Flag, flag.label, Modifier.size(15.dp), tint = SportsWarning)
                    if (live) Surface(shape = androidx.compose.foundation.shape.RoundedCornerShape(5.dp), color = Color(0xFFB10619), contentColor = Color.White) {
                        Text("LIVE", Modifier.padding(horizontal = 5.dp, vertical = 3.dp), style = MaterialTheme.typography.labelSmall)
                    }
                }
            })
    }
}

@Composable private fun BoxScope.SportsCardLogo(image: String) {
    Box(Modifier.align(Alignment.TopCenter).fillMaxWidth().fillMaxHeight(.55f).padding(top = 28.dp, bottom = 3.dp), contentAlignment = Alignment.Center) {
        SportsLogo(image, "", Modifier.fillMaxHeight(.9f).aspectRatio(1f))
    }
}
