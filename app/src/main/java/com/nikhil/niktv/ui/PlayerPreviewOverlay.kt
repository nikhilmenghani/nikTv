package com.nikhil.niktv.ui

import android.view.Gravity
import android.view.WindowManager
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat

/** Live picture/size previews need an unobscured, undimmed video behind their controls. */
@Composable
internal fun PlayerPreviewOverlay(
    title: String,
    subtitle: String,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    actions: @Composable () -> Unit,
    content: @Composable () -> Unit
) {
    val config = LocalConfiguration.current
    val density = LocalDensity.current
    val owner = LocalView.current
    val hiddenBars = remember(owner) {
        val insets = ViewCompat.getRootWindowInsets(owner)
        listOf(WindowInsetsCompat.Type.statusBars(), WindowInsetsCompat.Type.navigationBars())
            .filter { insets != null && !insets.isVisible(it) }.fold(0) { mask, type -> mask or type }
    }
    val width = (config.screenWidthDp - 24).dp.coerceAtMost(440.dp)
    val height = (config.screenHeightDp * .75f).dp
    val margin = with(density) { 12.dp.roundToPx() }
    Dialog(onDismissRequest, DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        val view = LocalView.current
        DisposableEffect(view, hiddenBars, margin) {
            val window = (view.parent as? DialogWindowProvider)?.window
            window?.apply {
                setGravity(Gravity.BOTTOM or Gravity.END)
                setDimAmount(0f)
                clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
                attributes = attributes.apply { x = margin; y = margin }
                if (hiddenBars != 0) WindowCompat.getInsetsController(this, decorView).apply {
                    systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                    hide(hiddenBars)
                }
            }
            onDispose { /* Preserve the owning player's system-bar policy. */ }
        }
        val shape = RoundedCornerShape(14.dp)
        Surface(modifier.width(width).heightIn(max = height).semantics { contentDescription = "$title preview options" },
            shape = shape, color = Color(0xF21D222D), contentColor = Color.White,
            border = BorderStroke(1.dp, Color(0xFF454D5B))) {
            Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(title, style = MaterialTheme.typography.titleMedium)
                    Text(subtitle, style = MaterialTheme.typography.labelSmall, color = Color(0xFFC6CCD6))
                }
                Box(Modifier.fillMaxWidth().weight(1f, fill = false).verticalScroll(rememberScrollState())) { content() }
                actions()
            }
        }
    }
}
