package com.v2ray.ang.ui.main

import com.v2ray.ang.dto.UrlContentRequest
import java.io.IOException
import kotlin.coroutines.resume
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Response
import okhttp3.ResponseBody

internal object NoraHttp {
    // Apply the bound to the decoded stream, including gzip or chunked transfers.
    fun readBounded(body: ResponseBody, limit: Long = 8L * 1024 * 1024): String {
        if (body.contentLength() > limit || body.source().request(limit + 1)) {
            throw IOException("Response too large")
        }
        return body.string()
    }

    /** Preserve proxy fallback only until the first HTTP response, including redirects. */
    fun subscription(request: UrlContentRequest, fetch: (UrlContentRequest, () -> Unit) -> String): String {
        var replied = false
        try {
            return fetch(request) { replied = true }
        } catch (error: IOException) {
            if (replied || request.httpPort == 0) throw error
        }
        return fetch(request.copy(httpPort = 0, proxyUsername = null, proxyPassword = null)) {}
    }

    /** The active tunnel runs in :daemon. Tie its optional exit request to that probe's job. */
    suspend fun exitBody(call: Call): String? = suspendCancellableCoroutine { continuation ->
        continuation.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) = continuation.resume(null)

            override fun onResponse(call: Call, response: Response) {
                val value = try {
                    response.use {
                        if (it.isSuccessful) readBounded(it.body, 64L * 1024) else null
                    }
                } catch (_: IOException) { null }
                continuation.resume(value)
            }
        })
    }
}
