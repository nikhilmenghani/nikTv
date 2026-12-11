package com.nikhil.niktv.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/** Shared visual roles; layout and focus ownership stay with the calling screen. */
internal object NikDesign {
    val fieldShape = RoundedCornerShape(12.dp)
    val popupShape = RoundedCornerShape(12.dp)
    val popupColor = Color(0xFF24252B)
    val popupBorder = BorderStroke(1.dp, Color.White.copy(alpha = .08f))
    val popupPadding = 16.dp
    val settingsRowShape = RoundedCornerShape(12.dp)
    val samsungSettingsGroupShape = RoundedCornerShape(28.dp)
    val settingsBackground = Color(0xFF090D14)
    val samsungSettingsSurface = Color(0xFF1D222D)
    val samsungSettingsDivider = Color(0xFF343E4C)
    val samsungSettingsSwitch = Color(0xFFE50914)
    val samsungSettingsHighlight = Color(0xFF303A49)
    val settingsContentWidth = 840.dp
    val settingsTabletRailWidth = 208.dp
    val settingsTvRailWidth = 188.dp
    val episodeShape = RoundedCornerShape(12.dp)
    val episodeSurface = Color.White.copy(alpha = .055f)
    val episodeFocusedSurface = Color(0xFF303A49).copy(alpha = .85f)
    val episodeStatusHeight = 20.dp
}

/** A passive surface: callers retain their existing focus, dismissal and scroll behavior. */
@Composable
internal fun NikPopupSurface(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val inSheet = LocalNikBottomSheet.current
    Surface(modifier, shape = if (inSheet) androidx.compose.ui.graphics.RectangleShape else NikDesign.popupShape,
        color = if (inSheet) Color.Transparent else NikDesign.popupColor,
        border = if (inSheet) null else NikDesign.popupBorder,
        shadowElevation = if (inSheet) 0.dp else 6.dp, content = content)
}
