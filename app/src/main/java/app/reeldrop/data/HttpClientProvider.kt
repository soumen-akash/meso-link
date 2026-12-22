package app.reeldrop.data

import app.reeldrop.domain.model.DownloadStatus
import app.reeldrop.domain.model.MediaFormatters
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.net.URI
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

data class HttpFetchResult(
    val finalUrl: String,
    val statusCode: Int,
    val body: String?,
    val contentType: String
) {
    val isSuccessful: Boolean get() = statusCode in 200..299
}

private class InMemoryCookieJar : CookieJar {
    private val store = ConcurrentHashMap<String, MutableList<Cookie>>()

    override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
        if (cookies.isEmpty()) return
        val existing = store.getOrPut(url.host) { mutableListOf() }
        synchronized(existing) {
            for (c in cookies) {
                existing.removeAll { it.name == c.name && it.domain == c.domain && it.path == c.path }
                existing.add(c)
            }
        }
    }

    override fun loadForRequest(url: HttpUrl): List<Cookie> {
        val now = System.currentTimeMillis()
        val matching = mutableListOf<Cookie>()
        store.values.forEach { list ->
            synchronized(list) {
                list.removeAll { it.expiresAt < now }
                list.filterTo(matching) { it.matches(url) }
            }
        }
        return matching
    }
}

object HttpClientProvider {

    const val CHROME_UA =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
    const val ANDROID_CHROME_UA =
        "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
    const val WHATSAPP_UA = "WhatsApp/2.24.10.0"
    const val FACEBOOK_BOT_UA =
        "facebookexternalhit/1.1 (+http://www.facebook.com/externalhit_uatext.php)"
    const val CURL_UA = "curl/8.7.1"

    val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .cookieJar(InMemoryCookieJar())
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(25, TimeUnit.SECONDS)
            .writeTimeout(20, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }

    private val noRedirectClient: OkHttpClient by lazy {
        client.newBuilder()
            .followRedirects(false)
            .followSslRedirects(false)
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(12, TimeUnit.SECONDS)
            .build()
    }

    fun getText(
        url: String,
        userAgent: String = CHROME_UA,
        extraHeaders: Map<String, String> = emptyMap(),
        maxBytes: Int = 2_800_000,
        allowErrorBody: Boolean = false
    ): HttpFetchResult {
        val reqBuilder = Request.Builder()
            .url(url)
            .get()
            .header("User-Agent", userAgent)
            .header("Accept", "text/html,application/xhtml+xml,application/json,application/xml;q=0.9,*/*;q=0.8")
            .header("Accept-Language", "en-US,en;q=0.9")

        extraHeaders.forEach { (k, v) -> reqBuilder.header(k, v) }

        return runCatching {
            client.newCall(reqBuilder.build()).execute().use { resp ->
                val finalUrl = resp.request.url.toString()
                val contentType = resp.header("Content-Type").orEmpty().lowercase(Locale.US)
                val shouldRead = (resp.isSuccessful || allowErrorBody) && isTextualContentType(contentType)
                val text = if (shouldRead) {
                    readBoundedText(resp.body?.byteStream(), maxBytes)
                } else null
                HttpFetchResult(
                    finalUrl = finalUrl,
                    statusCode = resp.code,
                    body = text,
                    contentType = contentType
                )
            }
        }.getOrElse {
            HttpFetchResult(finalUrl = url, statusCode = 0, body = null, contentType = "")
        }
    }

    fun resolveRedirectChain(
        startUrl: String,
        userAgent: String = CHROME_UA,
        maxHops: Int = 6,
        unwrapRedirect: (String) -> String = { it }
    ): HttpFetchResult {
        var current = startUrl
        for (hop in 0 until maxHops) {
            val stepResult = runCatching {
                val req = Request.Builder()
                    .url(current)
                    .get()
                    .header("User-Agent", userAgent)
                    .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                    .header("Accept-Language", "en-US,en;q=0.9")
                    .build()

                noRedirectClient.newCall(req).execute().use { resp ->
                    val code = resp.code
                    if (code in 300..399) {
                        val loc = resp.header("Location")
                        if (!loc.isNullOrBlank()) {
                            val nextAbs = runCatching { URI(current).resolve(loc).toString() }
                                .getOrDefault(loc)
                            val unwrapped = unwrapRedirect(nextAbs)
                            if (unwrapped.contains("/login", ignoreCase = true)) {
                                HttpFetchResult(current, code, null, "") to true
                            } else {
                                HttpFetchResult(unwrapped, code, null, "") to false
                            }
                        } else {
                            HttpFetchResult(current, code, null, "") to true
                        }
                    } else {
                        val ct = resp.header("Content-Type").orEmpty().lowercase(Locale.US)
                        val body = if (resp.isSuccessful && isTextualContentType(ct)) {
                            readBoundedText(resp.body?.byteStream(), 2_800_000)
                        } else null
                        HttpFetchResult(resp.request.url.toString(), code, body, ct) to true
                    }
                }
            }.getOrNull() ?: return HttpFetchResult(current, 0, null, "")

            if (stepResult.second) {
                return stepResult.first
            }
            current = stepResult.first.finalUrl
        }
        return HttpFetchResult(current, 0, null, "")
    }

    fun downloadFile(
        streamUrl: String,
        targetFile: File,
        userAgent: String = CHROME_UA,
        referer: String? = null,
        rangeStartPct: Float = 0f,
        rangeEndPct: Float = 99f,
        stageText: String = "Downloading...",
        onProgress: (DownloadProgressUpdate) -> Unit
    ) {
        val reqBuilder = Request.Builder()
            .url(streamUrl)
            .get()
            .header("User-Agent", userAgent)
            .header("Accept", "*/*")
        if (!referer.isNullOrBlank()) {
            reqBuilder.header("Referer", referer)
        }

        client.newCall(reqBuilder.build()).execute().use { resp ->
            if (!resp.isSuccessful) {
                throw MediaAnalysisException("Couldn't download this video (HTTP ${resp.code}).")
            }
            val body = resp.body ?: throw MediaAnalysisException("Empty response while downloading.")
            val totalBytes = body.contentLength()
            val startTime = System.currentTimeMillis()
            var downloaded = 0L
            var lastNotify = 0L

            body.byteStream().use { input ->
                FileOutputStream(targetFile).use { out ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val read = input.read(buf)
                        if (read <= 0) break
                        out.write(buf, 0, read)
                        downloaded += read

                        val now = System.currentTimeMillis()
                        if (now - lastNotify >= 250L) {
                            lastNotify = now
                            val elapsedSec = ((now - startTime) / 1000.0).coerceAtLeast(0.2)
                            val bytesPerSec = downloaded / elapsedSec
                            val speedMb = bytesPerSec / (1024.0 * 1024.0)
                            val speedStr = if (speedMb >= 1.0) {
                                String.format(Locale.US, "%.1f MB/s", speedMb)
                            } else {
                                String.format(Locale.US, "%.0f KB/s", bytesPerSec / 1024.0)
                            }
                            val rawFraction = if (totalBytes > 0L) (downloaded.toFloat() / totalBytes).coerceIn(0f, 1f) else 0f
                            val pct = (rangeStartPct + rawFraction * (rangeEndPct - rangeStartPct)).coerceIn(0f, 99f)
                            val eta = if (totalBytes > 0L && bytesPerSec > 100.0) {
                                ((totalBytes - downloaded) / bytesPerSec).toLong().coerceAtLeast(0L)
                            } else -1L
                            val sizeStr = if (totalBytes > 0L) {
                                MediaFormatters.formatBytes(totalBytes)
                            } else {
                                MediaFormatters.formatBytes(downloaded)
                            }
                            onProgress(
                                DownloadProgressUpdate(
                                    status = DownloadStatus.DOWNLOADING,
                                    progress = pct,
                                    etaSeconds = eta,
                                    speedText = speedStr,
                                    sizeText = sizeStr,
                                    stageText = stageText
                                )
                            )
                        }
                    }
                    out.flush()
                }
            }
        }
    }

    private fun isTextualContentType(ct: String): Boolean =
        ct.isBlank() ||
            "text/" in ct ||
            "json" in ct ||
            "html" in ct ||
            "xml" in ct ||
            "javascript" in ct

    private fun readBoundedText(stream: java.io.InputStream?, maxBytes: Int): String? {
        if (stream == null) return null
        return stream.bufferedReader(Charsets.UTF_8).use { reader ->
            val sb = StringBuilder()
            val buf = CharArray(16 * 1024)
            var total = 0
            while (true) {
                val n = reader.read(buf)
                if (n <= 0) break
                total += n
                sb.append(buf, 0, n)
                if (total >= maxBytes) break
            }
            sb.toString()
        }
    }
}
