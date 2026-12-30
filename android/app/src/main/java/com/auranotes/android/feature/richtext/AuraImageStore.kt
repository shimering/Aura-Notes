package com.auranotes.android.feature.richtext

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Base64
import android.util.LruCache
import com.auranotes.android.feature.sync.AuraNetworkClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * In-memory bitmap cache & image compressor supporting both inline base64 image data
 * URIs and authenticated `/api/media/:id` Cloudflare Worker endpoints.
 */
class AuraImageStore(private val networkClient: AuraNetworkClient) {

    // 32 MB LRU cache in KiB
    private val cache = object : LruCache<String, Bitmap>(32 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = max(1, value.byteCount / 1024)
    }

    fun getCached(src: String): Bitmap? = cache.get(src)

    suspend fun loadBitmap(src: String): Bitmap? {
        cache.get(src)?.let { return it }
        return withContext(Dispatchers.IO) {
            val bmp = when {
                src.startsWith("data:image/", ignoreCase = true) -> decodeDataUri(src)
                src.startsWith("/api/media/") -> fetchAuthenticatedMedia(src)
                else -> null
            }
            if (bmp != null) {
                cache.put(src, bmp)
            }
            bmp
        }
    }

    private fun decodeDataUri(uri: String): Bitmap? = runCatching {
        val comma = uri.indexOf(',')
        if (comma < 0) return null
        val bytes = Base64.decode(uri.substring(comma + 1), Base64.DEFAULT)
        decodeBoundedBitmap(bytes)
    }.getOrNull()

    private suspend fun fetchAuthenticatedMedia(path: String): Bitmap? = runCatching {
        val req = networkClient.buildRequest(path).get().build()
        networkClient.httpClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return null
            val bytes = resp.body?.bytes() ?: return null
            decodeBoundedBitmap(bytes)
        }
    }.getOrNull()

    private fun decodeBoundedBitmap(bytes: ByteArray, maxEdgePx: Int = MAX_DISPLAY_EDGE_PX): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        val w = bounds.outWidth
        val h = bounds.outHeight
        if (w <= 0 || h <= 0) return null
        var sample = 1
        while (w / sample > maxEdgePx || h / sample > maxEdgePx) {
            sample *= 2
        }
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
    }

    companion object {
        private const val MAX_EDGE_PX = 1600
        private const val MAX_DISPLAY_EDGE_PX = 2048
        private const val JPEG_QUALITY = 84

        /**
         * Reads a picked gallery image, scales it down to <= 1600px on its longest edge,
         * and returns `(dataUri, naturalWidth, naturalHeight)` matching Aura Notes web limits.
         */
        suspend fun encodePickedImageToDataUri(
            context: Context,
            uri: Uri
        ): Result<Triple<String, Int, Int>> = withContext(Dispatchers.IO) {
            runCatching {
                val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                context.contentResolver.openInputStream(uri)?.use { stream ->
                    BitmapFactory.decodeStream(stream, null, boundsOpts)
                }
                val origW = boundsOpts.outWidth.coerceAtLeast(1)
                val origH = boundsOpts.outHeight.coerceAtLeast(1)
                var sample = 1
                while (origW / sample > MAX_EDGE_PX * 2 || origH / sample > MAX_EDGE_PX * 2) {
                    sample *= 2
                }
                val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sample }
                val raw = context.contentResolver.openInputStream(uri)?.use { stream ->
                    BitmapFactory.decodeStream(stream, null, decodeOpts)
                } ?: error("Could not decode image")

                val maxSide = max(raw.width, raw.height)
                val scaled = if (maxSide > MAX_EDGE_PX) {
                    val ratio = MAX_EDGE_PX.toFloat() / maxSide.toFloat()
                    Bitmap.createScaledBitmap(
                        raw,
                        (raw.width * ratio).roundToInt().coerceAtLeast(1),
                        (raw.height * ratio).roundToInt().coerceAtLeast(1),
                        true
                    ).also { if (it !== raw) raw.recycle() }
                } else {
                    raw
                }

                val out = ByteArrayOutputStream()
                val hasAlpha = scaled.hasAlpha()
                val mime = if (hasAlpha) {
                    scaled.compress(Bitmap.CompressFormat.PNG, 100, out)
                    "image/png"
                } else {
                    scaled.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, out)
                    "image/jpeg"
                }
                val w = scaled.width
                val h = scaled.height
                scaled.recycle()

                val b64 = Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
                Triple("data:$mime;base64,$b64", w, h)
            }
        }
    }
}
