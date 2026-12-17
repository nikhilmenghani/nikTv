package com.nikhil.niktv.discovery

import com.nikhil.niktv.ui.NikMenuSheet

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.BorderStroke
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.nikhil.niktv.ui.actionFocusVisible
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import com.nikhil.niktv.R
import com.nikhil.niktv.ui.isTvLikeDevice
import com.nikhil.niktv.ui.usesShortWideLayout

internal val LocalUnifiedPortalMenu = staticCompositionLocalOf { false }

@Composable
internal fun PortalWideHeader(profile: String, openProfile: () -> Unit, modifier: Modifier = Modifier,
    unified: Boolean = false, attachedSearch: Boolean = false, connectedResults: Boolean = false,
    content: @Composable RowScope.() -> Unit) {
    val connectSearch = attachedSearch && connectedResults
    val configuration = LocalConfiguration.current
    val television = LocalContext.current.isTvLikeDevice(configuration)
    val short = configuration.usesShortWideLayout(television)
    val fontScale = LocalDensity.current.fontScale
    val density = LocalDensity.current
    val sharedHeader = LocalSharedDiscoveryHeader.current
    val height = if (short) maxOf(46.dp, (20f * fontScale + 22f).dp)
        else maxOf(56.dp, (24f * fontScale + 24f).dp)
    val profileWithoutClock = discoveryProfileHeaderWidth(clock = false)
    val profileWithClock = if (short) profileWithoutClock else discoveryProfileHeaderWidth(clock = true)
    val gap = 12.dp
    // Keep the artwork visible through the header, including between the tabs and clock.
    val fade = if (unified) Modifier.background(Brush.verticalGradient(
        0f to Color(0xC0080B10), .48f to Color(0x94080B10), 1f to Color.Transparent
    )) else Modifier
    BoxWithConstraints(Modifier.fillMaxWidth().then(fade).padding(start = if (short) 12.dp else 24.dp,
        end = if (short) 12.dp else 24.dp, top = if (short) 6.dp else 12.dp,
        bottom = if (attachedSearch) 0.dp else if (short) 6.dp else 12.dp).then(modifier)) {
        val profileWidth = profileWithClock.coerceAtMost((maxWidth * .4f).coerceAtLeast(profileWithoutClock))
        val menuWidth = (maxWidth - profileWidth - gap).coerceAtLeast(0.dp)
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            if (unified) {
                Image(painterResource(R.drawable.niktv_logo_foreground), "NikTV", Modifier.size(height)
                    .graphicsLayer { scaleX = 1.32f; scaleY = 1.32f })
                Spacer(Modifier.width(8.dp))
            }
            val maximumMenuWidth = if (unified) (menuWidth - height - 8.dp).coerceAtLeast(0.dp).coerceAtMost(720.dp) else menuWidth
            val searchWidth = (sharedHeader?.menuWidth ?: maximumMenuWidth).coerceAtMost(maximumMenuWidth)
            DiscoveryGlassPanel(Modifier.then(if (connectSearch) Modifier.portalSearchOutline(top = true) else Modifier).then(if (unified && attachedSearch) Modifier.width(searchWidth)
                else Modifier.widthIn(max = maximumMenuWidth)).height(height).onSizeChanged { size ->
                    if (unified && !attachedSearch) sharedHeader?.menuWidth = with(density) { size.width.toDp() }
                }, null, Rect.Zero,
                shape = if (connectSearch) RoundedCornerShape(topStart = 10.dp, topEnd = 10.dp) else RoundedCornerShape(10.dp),
                plain = unified && !attachedSearch,
                drawBorder = !connectSearch,
                baseColor = if (attachedSearch) Color(0xF2171B24) else Color(0xD9171B24)) {
                CompositionLocalProvider(LocalDiscoveryGlassButtons provides true, LocalDiscoveryHeaderActionSizing provides true,
                    LocalUnifiedPortalMenu provides unified) {
                    Row(Modifier.fillMaxHeight().padding(5.dp), horizontalArrangement = Arrangement.spacedBy(if (unified) 3.dp else 4.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        if (!unified) Box(Modifier.size(discoveryHeaderActionSize()), contentAlignment = Alignment.Center) {
                            Image(painterResource(R.drawable.niktv_logo_foreground), "NikTV", Modifier.fillMaxSize()
                                .graphicsLayer { scaleX = 1.8f; scaleY = 1.8f })
                        }
                        content()
                    }
                }
            }
            Spacer(Modifier.weight(1f).widthIn(min = gap))
            DiscoveryClockProfile(profile, Modifier.width(profileWidth).height(height), null, Rect.Zero, openProfile)
        }
    }
}

/** Selection belongs to the destination. Remote focus can move without resizing a tab. */
@Composable
internal fun PortalWideTab(label: String, selected: Boolean, modifier: Modifier = Modifier,
    secondary: Boolean = false, onFocus: () -> Unit = {}, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val showFocus = actionFocusVisible(focused)
    val height = discoveryHeaderActionSize()
    val compact = height == 36.dp
    val inset = if (compact) 10.dp else 15.dp
    Surface(onClick = onClick, modifier = modifier.height(if (secondary) 38.dp else height)
        .onFocusChanged {
            focused = it.isFocused
            if (focused) onFocus()
        },
        shape = RoundedCornerShape(10.dp),
        color = when {
            secondary && selected -> Color(0xE0333C4C)
            showFocus -> Color(0x80303946)
            else -> Color.Transparent
        },
        border = if (showFocus) BorderStroke(2.dp, Color.White) else null
    ) {
        Box(Modifier.padding(horizontal = inset).drawBehind {
            if (selected && !secondary) {
                val thickness = 2.5.dp.toPx()
                drawRect(Color(0xFFFF304B), Offset(0f, size.height - 8.dp.toPx()), Size(size.width, thickness))
            }
        }, contentAlignment = Alignment.Center) {
            Text(label, color = if (selected || showFocus) Color.White else Color(0xFFE1E5ED),
                fontSize = if (compact) 13.sp else if (secondary) 15.sp else 16.sp,
                fontWeight = FontWeight.Medium, maxLines = 1, softWrap = false)
        }
    }
}

@Composable
internal fun PortalPhoneHeader(content: @Composable RowScope.() -> Unit) {
    CompositionLocalProvider(LocalMobileGlassEnabled provides true, LocalStableHeroGlass provides true) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically,
            content = content)
    }
}

@Composable
internal fun PortalPhoneDock(modifier: Modifier, content: @Composable RowScope.() -> Unit) {
    Box(Modifier.fillMaxWidth().drawBehind {
        // Start the fade above the controls, keeping artwork visible without bright
        // patches behind individual tabs. Clamp to black below the label band.
        val fade = 24.dp.toPx()
        drawRect(Brush.verticalGradient(
            0f to Color.Transparent, (1f / 3f) to Color.Black.copy(alpha = .75f),
            (2f / 3f) to Color.Black.copy(alpha = .9f), 1f to Color.Black,
            startY = -fade, endY = 48.dp.toPx()),
            topLeft = Offset(0f, -fade), size = Size(size.width, size.height + fade))
    }.then(modifier)) {
        Row(Modifier.fillMaxWidth().selectableGroup(), content = content)
    }
}

@Composable
internal fun PortalOptionsButton(label: String, modifier: Modifier = Modifier, selected: Boolean = false, onFocus: () -> Unit = {}, open: () -> Unit) {
    DiscoveryAction(label, if (LocalUnifiedPortalMenu.current) Icons.Default.MoreVert else Icons.Default.MoreHoriz, iconOnly = true, selected = selected,
        modifier = modifier, focusHint = false, onFocus = onFocus, onClick = open)
}

@Composable
internal fun PortalOptionsMenu(expanded: Boolean, close: () -> Unit, modifier: Modifier = Modifier,
    initialFocus: androidx.compose.ui.focus.FocusRequester? = null,
    content: @Composable ColumnScope.() -> Unit) {
    NikMenuSheet(expanded,
        close,
        modifier = modifier,
        title = "Menu",
        initialFocus = initialFocus,
        sheetWidth = com.nikhil.niktv.ui.actionOptionsSheetWidth(),
        content = content)
}

/** Fade the incoming editor over the outgoing menu without moving either layer. */
internal fun Modifier.portalSearchReveal(progress: Float): Modifier = graphicsLayer {
    alpha = progress.coerceIn(0f, 1f)
}

/** Shared open-edge outline: query top and results bottom form one connected box. */
internal fun Modifier.portalSearchOutline(top: Boolean, progress: Float = 1f): Modifier = drawWithContent {
    drawContent()
    val half = .5.dp.toPx()
    val bottom = if (top) size.height else size.height * progress.coerceIn(0f, 1f)
    if (bottom <= half) return@drawWithContent
    val r = minOf(10.dp.toPx(), bottom / 2, size.width / 2)
    val edge = size.width - half
    val path = Path().apply {
        if (top) {
            moveTo(half, bottom); lineTo(half, r)
            quadraticBezierTo(half, half, r, half)
            lineTo(edge - r, half); quadraticBezierTo(edge, half, edge, r)
            lineTo(edge, bottom)
        } else {
            moveTo(half, 0f); lineTo(half, bottom - r)
            quadraticBezierTo(half, bottom - half, r, bottom - half)
            lineTo(edge - r, bottom - half); quadraticBezierTo(edge, bottom - half, edge, bottom - r)
            lineTo(edge, 0f)
        }
    }
    drawPath(path, Color(0x777F899B), style = Stroke(1.dp.toPx()))
}

internal fun Modifier.portalSearchDropReveal(progress: Float): Modifier = drawWithContent {
    clipRect(bottom = size.height * progress.coerceIn(0f, 1f)) {
        this@drawWithContent.drawContent()
    }
}
