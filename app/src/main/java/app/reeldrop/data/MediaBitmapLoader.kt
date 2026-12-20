package app.reeldrop.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.util.LruCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL

object MediaBitmapLoader {

    private val cacheSizeKb: Int = minOf(
        (Runtime.getRuntime().maxMemory() / 1024L / 10L).toInt(),
        16 * 1024
    ).coerceAtLeast(4 * 1024)

    private val memoryCache = object : LruCache<String, Bitmap>(cacheSizeKb) {
        override fun sizeOf(key: String, value: Bitmap): Int {
            return (value.byteCount / 1024).coerceAtLeast(1)
        }
    }

    suspend fun loadRemoteThumbnail(url: String?, maxDimPx: Int = 512): Bitmap? {
        if (url.isNullOrBlank()) return null
        val key = "url:$url:$maxDimPx"
        memoryCache.get(key)?.let { return it }

        return withContext(Dispatchers.IO) {
            runCatching {
                val parsed = URL(url)
                if (parsed.protocol != "https" && parsed.protocol != "http") return@runCatching null
                val conn = (parsed.openConnection() as HttpURLConnection).apply {
                    connectTimeout = 9000
                    readTimeout = 10000
                    instanceFollowRedirects = true
                    setRequestProperty("User-Agent", "Mozilla/5.0 (Android) ReelDrop/2.0")
                }
                try {
                    if (conn.responseCode !in 200..299) return@runCatching null
                    val maxBytes = 4 * 1024 * 1024
                    val buffer = ByteArrayOutputStream()
                    conn.inputStream.use { input ->
                        val chunk = ByteArray(16 * 1024)
                        var total = 0
                        while (true) {
                            val read = input.read(chunk)
                            if (read <= 0) break
                            total += read
                            if (total > maxBytes) return@runCatching null
                            buffer.write(chunk, 0, read)
                        }
                    }
                    decodeSampledBytes(buffer.toByteArray(), maxDimPx)?.also { bmp ->
                        memoryCache.put(key, bmp)
                    }
                } finally {
                    conn.disconnect()
                }
            }.getOrNull()
        }
    }

    suspend fun loadLocalMediaPreview(
        context: Context,
        filePath: String?,
        contentUri: String?,
        isAudio: Boolean,
        fallbackRemoteUrl: String?,
        maxDimPx: Int = 420
    ): Bitmap? {
        val localKey = "local:${contentUri ?: filePath}:$isAudio:$maxDimPx"
        memoryCache.get(localKey)?.let { return it }

        val localBmp = withContext(Dispatchers.IO) {
            val retriever = MediaMetadataRetriever()
            try {
                var sourceSet = false
                if (!contentUri.isNullOrBlank()) {
                    sourceSet = runCatching {
                        retriever.setDataSource(context, Uri.parse(contentUri))
                        true
                    }.getOrDefault(false)
                }
                if (!sourceSet && !filePath.isNullOrBlank()) {
                    sourceSet = runCatching {
                        retriever.setDataSource(filePath)
                        true
                    }.getOrDefault(false)
                }
                if (!sourceSet) return@withContext null

                if (isAudio) {
                    val embedded = retriever.embeddedPicture
                    if (embedded != null) {
                        decodeSampledBytes(embedded, maxDimPx)
                    } else null
                } else {
                    val frame = retriever.getFrameAtTime(1_000_000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                        ?: retriever.frameAtTime
                    frame?.let { downscaleBitmap(it, maxDimPx) }
                }
            } catch (_: Throwable) {
                null
            } finally {
                runCatching { retriever.release() }
            }
        }

        if (localBmp != null) {
            memoryCache.put(localKey, localBmp)
            return localBmp
        }
        return loadRemoteThumbnail(fallbackRemoteUrl, maxDimPx)
    }

    private fun decodeSampledBytes(bytes: ByteArray, maxDimPx: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while ((bounds.outWidth / sample) > maxDimPx * 2 || (bounds.outHeight / sample) > maxDimPx * 2) {
            sample *= 2
        }
        val opts = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.RGB_565
        }
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)?.let { downscaleBitmap(it, maxDimPx) }
    }

    private fun downscaleBitmap(src: Bitmap, maxDimPx: Int): Bitmap {
        val maxSide = maxOf(src.width, src.height)
        if (maxSide <= maxDimPx) return src
        val ratio = maxDimPx.toFloat() / maxSide.toFloat()
        val w = (src.width * ratio).toInt().coerceAtLeast(1)
        val h = (src.height * ratio).toInt().coerceAtLeast(1)
        val scaled = Bitmap.createScaledBitmap(src, w, h, true)
        if (scaled !== src) src.recycle()
        return scaled
    }

    fun clearCache() {
        memoryCache.evictAll()
    }
}
