package com.nikhil.niktv.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/** Baseline: Settings → App updates rows, using the app font family. */
internal object SettingsTypography {
    val heading @Composable get() = MaterialTheme.typography.titleLarge.copy(
        fontSize = 23.sp, lineHeight = 29.sp, fontWeight = FontWeight.SemiBold)
    val title @Composable get() = MaterialTheme.typography.bodyMedium.copy(
        fontSize = 15.sp, lineHeight = 21.sp, fontWeight = FontWeight.Medium)
    val body @Composable get() = MaterialTheme.typography.bodyMedium
    val caption @Composable get() = MaterialTheme.typography.bodySmall
}
