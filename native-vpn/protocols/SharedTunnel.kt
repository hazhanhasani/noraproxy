package com.v2ray.ang.ui.main

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.withContext

/** Hand off only in memory. A share must never grant consent to save or start a profile. */
internal object SharedTunnel {
    class Incoming(val text: String)
    val attachment = MutableStateFlow<OpenAttachment?>(null)
    val pending = MutableStateFlow<Incoming?>(null)

    suspend fun read(context: Context, uri: Uri): String? = withContext(Dispatchers.IO) {
        if (uri.scheme != "content") return@withContext null
        try { context.contentResolver.openInputStream(uri)?.use(TunnelProfiles::read) }
        catch (_: Exception) { null }
    }

    @Suppress("DEPRECATION")
    suspend fun accept(context: Context, intent: Intent): Boolean {
        val uri = when (intent.action) {
            Intent.ACTION_SEND -> intent.getParcelableExtra<Uri>(Intent.EXTRA_STREAM)
            Intent.ACTION_VIEW -> intent.data?.takeIf { it.scheme == "content" }
            else -> null
        }
        val text = when {
            uri != null -> read(context, uri)
            intent.action == Intent.ACTION_SEND -> intent.getStringExtra(Intent.EXTRA_TEXT)
            else -> return false
        }
        if (text == null || text.length > TunnelProfiles.LIMIT) {
            Toast.makeText(context, "فایل یا متن ورودی معتبر نیست", Toast.LENGTH_LONG).show()
            return true
        }
        // ACTION_SEND text follows the same confirmation and append path as a file.
        // Decoding an entire URI here would corrupt escaped delimiters and literal '+'.
        pending.value = Incoming(text)
        return true
    }
}
