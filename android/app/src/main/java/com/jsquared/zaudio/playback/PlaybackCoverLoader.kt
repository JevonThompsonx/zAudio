package com.jsquared.zaudio.playback

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import java.io.ByteArrayOutputStream
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request

class PlaybackCoverLoader(private val context: Context) {
    suspend fun loadBytes(url: String?): ByteArray? = withContext(Dispatchers.IO) {
        if (url.isNullOrBlank()) return@withContext null
        runCatching {
            when {
                url.startsWith("content:") -> context.contentResolver.openInputStream(Uri.parse(url))?.use { it.readBytes() }
                url.startsWith("file:") -> Uri.parse(url).path?.let { File(it).takeIf(File::exists)?.readBytes() }
                url.startsWith("http://") || url.startsWith("https://") -> loadHttp(url)
                File(url).exists() -> File(url).readBytes()
                else -> null
            }
        }.getOrNull()
    }

    suspend fun loadArtworkBytes(url: String?, maxSizePx: Int = 512): ByteArray? {
        val raw = loadBytes(url) ?: return null
        return withContext(Dispatchers.IO) {
            runCatching {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeByteArray(raw, 0, raw.size, bounds)
                var sampleSize = 1
                val largest = maxOf(bounds.outWidth, bounds.outHeight)
                while (largest / sampleSize > maxSizePx * 2) sampleSize *= 2
                val options = BitmapFactory.Options().apply { inSampleSize = sampleSize }
                val bitmap: Bitmap = BitmapFactory.decodeByteArray(raw, 0, raw.size, options)
                    ?: return@runCatching raw
                val output = ByteArrayOutputStream()
                bitmap.compress(Bitmap.CompressFormat.JPEG, 88, output)
                bitmap.recycle()
                output.toByteArray()
            }.getOrDefault(raw)
        }
    }

    private fun loadHttp(url: String): ByteArray? {
        val request = Request.Builder().url(url).build()
        return PlaybackHttp.client().newCall(request).execute().use { response ->
            if (!response.isSuccessful) null else response.body?.bytes()
        }
    }
}
