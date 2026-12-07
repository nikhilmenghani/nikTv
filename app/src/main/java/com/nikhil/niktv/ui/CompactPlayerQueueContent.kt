package com.nikhil.niktv.ui

import com.nikhil.niktv.discovery.components.*

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nikhil.niktv.model.MediaItem
import com.nikhil.niktv.model.currentLiveProgramme
import com.nikhil.niktv.model.isMissingLiveProgrammeTitle

@Composable
internal fun CompactPlayerQueueContent(
    item: MediaItem, current: Boolean, live: Boolean, category: String, xtream: Boolean,
    now: Long, favorite: Boolean, pinned: Boolean, availabilityFlag: IptvChannelFlag? = null, compactList: Boolean = false
) {
    val title = remember(item.title, category, xtream) { liveTvTilePresentation(item.title, category, xtream) }
    val programme = if (live) item.currentLiveProgramme(now)?.takeUnless { isMissingLiveProgrammeTitle(it.title) } else null
    val start = programme?.startTimeMillis
    val end = programme?.endTimeMillis
    val progress = if (start != null && end != null && end > start) ((now - start).toFloat() / (end - start)).coerceIn(0f, 1f) else null
    Column(Modifier.fillMaxSize().padding(horizontal = if (compactList) 10.dp else 12.dp, vertical = if (compactList) 4.dp else 8.dp), verticalArrangement = Arrangement.Center) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(if (live) title.title else item.title, Modifier.weight(1f),
                style = if (programme == null) MaterialTheme.typography.bodyMedium.copy(fontSize = if (compactList) 12.sp else 14.sp, lineHeight = if (compactList) 15.sp else 20.sp) else MaterialTheme.typography.labelMedium.copy(fontSize = 11.sp, lineHeight = 14.sp),
                color = if (programme == null) Color.White else Color(0xFFB9BDCA),
                fontWeight = FontWeight.SemiBold, maxLines = if (programme == null) 2 else 1, overflow = TextOverflow.Ellipsis)
            if (current) Surface(color = Color(0x995D1825), shape = androidx.compose.foundation.shape.RoundedCornerShape(4.dp)) {
                Text("Playing", Modifier.padding(horizontal = 4.dp, vertical = 1.dp),
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp, lineHeight = 11.sp), color = Color(0xFFFFB3B9))
            }
            if (!live) MediaDownloadBadge(item)
            if (pinned) Icon(Icons.Default.PushPin, "Pinned", Modifier.size(14.dp), tint = Color.LightGray)
            if (favorite) Icon(Icons.Default.Favorite, "Favorite", Modifier.size(14.dp), tint = Color(0xFFFF727A))
            availabilityFlag?.let { Icon(Icons.Default.Flag, it.label, Modifier.size(14.dp), tint = IptvAvailabilityAmber) }
            title.quality?.let { Text(it, style = MaterialTheme.typography.labelSmall, color = Color.LightGray) }
        }
        programme?.let {
            Spacer(Modifier.height(if (compactList) 1.dp else 3.dp))
            Text(liveProgrammeDisplayTitle(it.title), style = MaterialTheme.typography.bodyMedium.copy(fontSize = if (compactList) 11.sp else 12.sp, lineHeight = if (compactList) 13.sp else 16.sp),
                color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
            liveTileScheduleText(start, end)?.let { schedule ->
                Text(schedule, style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, lineHeight = 12.sp), color = Color.LightGray, maxLines = 1)
            }
        }
        if (progress != null) {
            Spacer(Modifier.height(if (compactList) 2.dp else 4.dp))
            Box(Modifier.fillMaxWidth().height(3.dp).background(Color(0xFF363B47))) {
                Box(Modifier.fillMaxWidth(progress).fillMaxHeight().background(Color(0xFF8A86E8)))
            }
        }
    }
}
