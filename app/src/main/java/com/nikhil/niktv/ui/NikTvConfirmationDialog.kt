package com.nikhil.niktv.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

@Composable
internal fun NikTvConfirmationDialog(
    title: String,
    message: String,
    onDismiss: () -> Unit,
    detail: String? = null,
    icon: ImageVector = Icons.Default.DeleteOutline,
    cancelLabel: String = "Cancel",
    confirmLabel: String = "Delete",
    focusConfirm: Boolean = false,
    busy: Boolean = false,
    onConfirm: () -> Unit
) {
    val initial = remember { FocusRequester() }
    AlertDialog(
        modifier = Modifier.initialFocusEntry(initial),
        onDismissRequest = { if (!busy) onDismiss() },
        icon = { Icon(icon, null, tint = Color(0xFFE50914)) },
        title = { Text(title) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(message)
                if (detail != null) Text(detail, style = MaterialTheme.typography.bodySmall, color = Color(0xFFBFC5D0))
            }
        },
        confirmButton = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                NikTvSecondaryActionButton(
                    onClick = { if (!busy) onDismiss() },
                    modifier = Modifier.weight(1f).then(if (!focusConfirm) Modifier.focusRequester(initial) else Modifier)
                ) {
                    Text(cancelLabel, style = MaterialTheme.typography.labelLarge)
                }
                NikTvPrimaryActionButton(
                    onClick = { if (!busy) onConfirm() },
                    modifier = Modifier.weight(1f).then(if (focusConfirm) Modifier.focusRequester(initial) else Modifier)
                ) {
                    Text(confirmLabel, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                }
            }
        },
        shape = RoundedCornerShape(24.dp),
        containerColor = Color(0xFF181818),
        titleContentColor = Color.White,
        textContentColor = Color.LightGray
    )
}

@Composable
internal fun DeleteDownloadDialog(
    name: String,
    fileName: String? = null,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
) {
    NikTvConfirmationDialog(
        title = "Delete download?",
        message = "Delete “$name” from this device?",
        detail = fileName?.takeIf { it.isNotBlank() && it != name },
        onDismiss = onDismiss,
        onConfirm = onConfirm
    )
}
