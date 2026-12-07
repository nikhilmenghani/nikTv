package com.nikhil.niktv.ui

import android.os.StatFs
import androidx.compose.runtime.*
import androidx.compose.material3.Text
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext

@Composable
internal fun LowStorageWarning() {
    val path = LocalContext.current.filesDir.absolutePath
    val free by produceState<Long?>(null, path) {
        while (isActive) {
            value = withContext(Dispatchers.IO) { runCatching { StatFs(path).availableBytes }.getOrNull() }
            delay(30_000)
        }
    }
    free?.takeIf { it < 256L * 1024 * 1024 }?.let {
        Text("Storage is low: ${it / 1048576} MB free. Downloads or torrent playback may stop. Free space in Settings → Library & backup.",
            color = Color(0xFFFFD79A), fontSize = 12.sp, lineHeight = 16.sp)
    }
}
