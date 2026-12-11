package com.nikhil.niktv.data

import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.media3.common.MediaItem
import androidx.media3.common.util.Clock
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSourceBitmapLoader
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.effect.Contrast
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.transformer.*
import kotlinx.coroutines.*
import java.io.File
import kotlin.coroutines.resume

/** Shared clean MP4 export; cancellation stops Transformer and never publishes a partial. */
@UnstableApi
internal object OfflineHlsExporter {
    suspend fun export(context: Context, sourceUrl: String, output: File, headers: Map<String, String>,
        mimeType: String?, onProgress: suspend (Int, Long) -> Unit = { _, _ -> }) {
        val closed = CompletableDeferred<Unit>()
        try { withContext(Dispatchers.Main) {
            try {
            suspendCancellableCoroutine<Unit> { continuation ->
            val transformer = Transformer.Builder(context)
                .setAssetLoaderFactory(DefaultAssetLoaderFactory(context,
                    DefaultDecoderFactory.Builder(context).build(), Clock.DEFAULT,
                    DefaultMediaSourceFactory(DefaultDataSource.Factory(context,
                        DefaultHttpDataSource.Factory().setAllowCrossProtocolRedirects(true)
                            .setDefaultRequestProperties(headers))), DataSourceBitmapLoader(context)))
                .addListener(object : Transformer.Listener {
                    override fun onCompleted(composition: androidx.media3.transformer.Composition, exportResult: ExportResult) {
                        closed.complete(Unit)
                        if (continuation.isActive) continuation.resume(Unit)
                    }

                    override fun onError(
                        composition: androidx.media3.transformer.Composition,
                        exportResult: ExportResult,
                        exportException: ExportException
                    ) {
                        closed.complete(Unit)
                        if (continuation.isActive) continuation.resumeWith(kotlin.Result.failure(exportException))
                    }
                })
                .build()
            continuation.invokeOnCancellation {
                val stop = Runnable { try { transformer.cancel() } finally { closed.complete(Unit) } }
                if (Looper.myLooper() == Looper.getMainLooper()) stop.run() else Handler(Looper.getMainLooper()).post(stop)
            }
            if (!continuation.isActive) { closed.complete(Unit); return@suspendCancellableCoroutine }
            transformer.start(
                EditedMediaItem.Builder(MediaItem.Builder().setUri(sourceUrl).setMimeType(mimeType).build())
                    // Directly transmuxing this provider's MPEG-TS H.264 samples into MP4
                    // produces malformed NAL/parameter-set data (green macroblocks). A
                    // effectively neutral GPU effect deliberately selects Transformer's
                    // decode/encode path, yielding a standards-compliant MP4.
                    .setEffects(
                        Effects(
                            emptyList(),
                            listOf(
                                // A mathematically exact no-op is optimized back into the
                                // broken transmux path. This imperceptible adjustment keeps
                                // the clean decode/encode path enabled.
                                Contrast(0.0001f)
                            )
                        )
                    )
                    .build(),
                output.absolutePath
            )
            val holder = ProgressHolder()
            CoroutineScope(continuation.context).launch {
                while (continuation.isActive) {
                    if (transformer.getProgress(holder) != Transformer.PROGRESS_STATE_NOT_STARTED) {
                        // 100% from Transformer means transcoding/remuxing is done, but the
                        // MP4 still has to be committed to MediaStore. Reserve 100% for the
                        // point at which the public file is actually openable.
                        val visibleProgress = holder.progress.coerceIn(0, 99)
                        onProgress(visibleProgress, output.length().coerceAtLeast(0L))
                    }
                    delay(750L)
                }
            }
            }
            } catch (failure: Throwable) { closed.complete(Unit); throw failure }
        } } finally { withContext(NonCancellable) { closed.await() } }
    }

}
