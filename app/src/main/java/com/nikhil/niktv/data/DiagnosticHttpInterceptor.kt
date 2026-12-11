package com.nikhil.niktv.data

import android.content.Context
import okhttp3.Interceptor
import okhttp3.Response
import java.util.concurrent.atomic.AtomicLong

/** Observes the existing request after cookies are attached; never retries or consumes bodies. */
internal class DiagnosticHttpInterceptor(context: Context) : Interceptor {
    private val app = context.applicationContext
    override fun intercept(chain: Interceptor.Chain): Response {
        if (!AppDiagnosticCapture.enabled(app) || !AppDiagnosticCapture.sensitive(app)) return chain.proceed(chain.request())
        val id = sequence.incrementAndGet()
        val request = chain.request()
        fun record(text: String) { runCatching { AppDiagnosticCapture.recordSensitiveRequest(app, text) } }
        record("HTTP request id=$id method=${request.method} url=${request.url}\n${request.headers}")
        val start = System.nanoTime()
        try {
            val response = chain.proceed(request)
            record("HTTP response id=$id code=${response.code} elapsedMs=${(System.nanoTime()-start)/1_000_000}\n${response.headers}")
            return response
        } catch (failure: java.io.IOException) {
            record("HTTP failure id=$id elapsedMs=${(System.nanoTime()-start)/1_000_000} ${failure.javaClass.simpleName}: ${failure.message}")
            throw failure
        }
    }
    private companion object { val sequence = AtomicLong() }
}
