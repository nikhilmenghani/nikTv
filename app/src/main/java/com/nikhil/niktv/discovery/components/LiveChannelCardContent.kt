package com.nikhil.niktv.discovery.components

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.nikhil.niktv.ui.IptvAvailabilityAmber

/** Fixed channel/programme hierarchy. EPG delivery cannot change the card height. */
@Composable
internal fun LiveChannelCardContent(channel: String, programme: String?, remaining: String?,
    context: String?, detail: String?, subcategory: String?, quality: String?, pinned: Boolean,
    flag: String?, feedback: String?, loading: Boolean, waitSeconds: Long?,
    titleStyle: TextStyle, metadataStyle: TextStyle, compact: Boolean, phone: Boolean) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        // Four TV columns are narrower in dp than four tablet columns. Keep the
        // lettering proportional to the card, without changing system font scaling.
        val textRatio = if (phone) 1f else (maxWidth.value / 280f).coerceIn(.85f, 1f)
        val programmeStyle = titleStyle.copy(fontSize = titleStyle.fontSize * textRatio,
            lineHeight = titleStyle.lineHeight * textRatio)
        val captionStyle = metadataStyle.copy(fontSize = metadataStyle.fontSize * textRatio,
            lineHeight = metadataStyle.lineHeight * textRatio)
        val channelStyle = programmeStyle.copy(fontSize = programmeStyle.fontSize * 1.1f,
            lineHeight = programmeStyle.lineHeight * 1.1f)
        val secondary = programme ?: subcategory ?: detail ?: context?.takeUnless { compact }
        Column(Modifier.fillMaxSize().padding(start = 10.dp, end = 10.dp,
            top = 10.dp,
            // The edge strip sits inside the reserved focus outline.
            bottom = 6.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(channel, Modifier.weight(1f), color = Color.White, style = channelStyle,
                    fontWeight = FontWeight.SemiBold, maxLines = 1,
                    overflow = TextOverflow.Ellipsis)
                quality?.let { Surface(color = Color(0xFF303641), shape = RoundedCornerShape(4.dp)) {
                    Text(it, Modifier.padding(horizontal = 4.dp, vertical = 1.dp), color = Color(0xFFD8DCE6),
                        style = captionStyle, maxLines = 1)
                } }
                if (flag != null) Icon(Icons.Default.Flag, flag, Modifier.size(12.dp), tint = IptvAvailabilityAmber)
                if (pinned) Icon(Icons.Default.PushPin, "Pinned channel", Modifier.size(12.dp), tint = Color(0xFFA7A1FF))
                if (feedback != null) Icon(Icons.Default.Check, feedback, Modifier.size(12.dp), tint = Color(0xFFA7A1FF))
                if (programme != null && remaining != null) Text(remaining, color = Color(0xFF9FA8B9),
                    style = captionStyle, maxLines = 1)
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (secondary != null) {
                    Text(secondary, Modifier.weight(1f), color = Color(0xFFB9C0CD), style = programmeStyle,
                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                } else if (loading) {
                    CircularProgressIndicator(Modifier.size(10.dp), strokeWidth = 1.5.dp, color = Color(0xFFB9C0CD))
                    Text(waitSeconds?.let { "Waiting for provider" } ?: "Loading programme", Modifier.weight(1f),
                        color = Color(0xFFAAB2C1), style = captionStyle, maxLines = 1, overflow = TextOverflow.Ellipsis)
                } else Spacer(Modifier.weight(1f))
            }
        }
    }
}
