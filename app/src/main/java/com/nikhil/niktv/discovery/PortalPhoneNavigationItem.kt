package com.nikhil.niktv.discovery

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nikhil.niktv.ui.playerUsesDirectionalInput
import com.nikhil.niktv.ui.NikColors

/** Shared phone dock styling: artwork-backed fade, red active icon and quiet inactive tabs. */
@Composable
internal fun PortalPhoneNavigationItem(label: String, icon: ImageVector, active: Boolean,
    modifier: Modifier = Modifier, tab: Boolean = true, click: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val directionalInput = playerUsesDirectionalInput()
    val showFocus = focused && directionalInput
    val shape = RoundedCornerShape(8.dp)
    val muted = Color(0xFF9B95A3)
    Surface(modifier = modifier.heightIn(min = 72.dp)
        .onFocusChanged { focused = it.isFocused }
        .clip(shape).selectable(selected = active, role = if (tab) Role.Tab else Role.Button, onClick = click)
        .semantics { contentDescription = label },
        shape = shape, color = Color.Transparent,
        border = BorderStroke(2.dp, if (showFocus) Color.White else Color.Transparent)) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 2.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(7.dp)) {
            Icon(icon, null, Modifier.size(24.dp), tint = if (active) NikColors.primary else muted)
            BasicText(label, Modifier.fillMaxWidth(),
                style = LocalTextStyle.current.copy(color = if (active) Color(0xFFF7F5FA) else muted,
                    fontSize = 12.sp, lineHeight = 16.sp, textAlign = TextAlign.Center,
                    fontWeight = FontWeight.SemiBold), maxLines = 1, softWrap = false,
                autoSize = TextAutoSize.StepBased(minFontSize = 9.sp, maxFontSize = 12.sp, stepSize = .5.sp))
        }
    }
}
