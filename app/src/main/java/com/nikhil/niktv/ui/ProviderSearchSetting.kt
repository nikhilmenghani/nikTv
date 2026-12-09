package com.nikhil.niktv.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

@Composable
internal fun ProviderSearchSetting(automatic: Boolean, change: (Boolean) -> Unit, modifier: Modifier = Modifier) {
    SettingsControlRow("Automatic provider search", modifier = modifier, checked = automatic,
        onToggle = change,
        description = "Finish typing before searching. Off: press Search to check IPTV. On: also check IPTV automatically after closing the keyboard.")
}
