package com.nikhil.niktv.data

import android.content.Context
import androidx.media3.common.MediaItem
import androidx.media3.common.util.Clock
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSourceBitmapLoader
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.effect.Contrast
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.transformer.*
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File

/** The transformer's application looper owns its entire lifetime, including cancellation. */
@UnstableApi
internal object OfflineHlsExporter {
    suspend fun export(context: Context, sourceUrl: String, output: File, headers: Map<String, String>,
        mimeType: String?, factory: androidx.media3.datasource.DataSource.Factory? = null,
        transcode: Boolean = true, onProgress: suspend (Int, Long) -> Unit = { _, _ -> }) = withContext(Dispatchers.Main.immediate) {
        val finished = CompletableDeferred<Unit>()
        val transformer = Transformer.Builder(context)
            .setAssetLoaderFactory(DefaultAssetLoaderFactory(context,
                DefaultDecoderFactory.Builder(context).build(), Clock.DEFAULT,
                DefaultMediaSourceFactory(factory ?: DefaultDataSource.Factory(context,
                    DefaultHttpDataSource.Factory().setAllowCrossProtocolRedirects(true)
                        .setDefaultRequestProperties(headers))), DataSourceBitmapLoader(context)))
            .addListener(object : Transformer.Listener {
                override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                    finished.complete(Unit)
                }

                override fun onError(composition: Composition, exportResult: ExportResult, exportException: ExportException) {
                    finished.completeExceptionally(exportException)
                }
            })
            .build()
        try {
            // Transmuxing this provider's MPEG-TS H.264 samples can produce malformed MP4
            // parameter sets. An imperceptible effect keeps the decode/encode path enabled.
            val item = EditedMediaItem.Builder(MediaItem.Builder().setUri(sourceUrl).setMimeType(mimeType).build())
                .apply { if (transcode) setEffects(Effects(emptyList(), listOf(Contrast(0.0001f)))) }
                .build()
            transformer.start(item, output.absolutePath)
            val holder = ProgressHolder()
            while (withTimeoutOrNull(750L) { finished.await() } == null) {
                if (transformer.getProgress(holder) != Transformer.PROGRESS_STATE_NOT_STARTED) {
                    // Reserve 100% for publication of the finished file.
                    val percent = holder.progress.coerceIn(0, 99)
                    withContext(Dispatchers.IO) { onProgress(percent, output.length()) }
                }
            }
        } finally {
            if (!finished.isCompleted) transformer.cancel()
        }
    }
}
