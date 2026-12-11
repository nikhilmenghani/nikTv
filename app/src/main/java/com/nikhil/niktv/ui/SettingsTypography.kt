package com.nikhil.niktv.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/** Update and Settings share the app font family and one size hierarchy. */
internal object SettingsTypography {
    val heading @Composable get() = MaterialTheme.typography.titleLarge.copy(
        fontSize = 22.sp, lineHeight = 27.sp, fontWeight = FontWeight.SemiBold)
    val title @Composable get() = MaterialTheme.typography.titleSmall
    val body @Composable get() = MaterialTheme.typography.bodyMedium
    val caption @Composable get() = MaterialTheme.typography.bodySmall
}
