package app.reeldrop.data

import app.reeldrop.domain.model.DownloadStatus
import app.reeldrop.domain.model.MediaFormatters
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.Dispatcher
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.URI
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume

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

    private val sharedCookieJar = InMemoryCookieJar()

    private fun createDispatcher(): Dispatcher = Dispatcher().apply {
        maxRequests = 32
        maxRequestsPerHost = 10
    }

    val fastMetadataClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .dispatcher(createDispatcher())
            .cookieJar(sharedCookieJar)
            .connectTimeout(4, TimeUnit.SECONDS)
            .readTimeout(6, TimeUnit.SECONDS)
            .writeTimeout(5, TimeUnit.SECONDS)
            .callTimeout(8, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }

    val downloadClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .dispatcher(createDispatcher())
            .cookieJar(sharedCookieJar)
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(25, TimeUnit.SECONDS)
            .writeTimeout(20, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }

    private val noRedirectClient: OkHttpClient by lazy {
        fastMetadataClient.newBuilder()
            .followRedirects(false)
            .followSslRedirects(false)
            .build()
    }

    fun warmUp() {
        fastMetadataClient
        downloadClient
    }

    suspend fun <T : Any> raceFirstNonNull(tasks: List<suspend () -> T?>): T? {
        if (tasks.isEmpty()) return null
        if (tasks.size == 1) return tasks[0]()
        return coroutineScope {
            val channel = Channel<T?>(tasks.size)
            for (task in tasks) {
                async(Dispatchers.IO) {
                    val res = runCatching { task() }.getOrElse { err ->
                        if (err is CancellationException) throw err
                        null
                    }
                    channel.trySend(res)
                }
            }
            var remaining = tasks.size
            var winner: T? = null
            while (remaining > 0) {
                val next = channel.receive()
                remaining--
                if (next != null) {
                    winner = next
                    break
                }
            }
            coroutineContext.cancelChildren()
            channel.close()
            winner
        }
    }

    fun getText(
        url: String,
        userAgent: String = CHROME_UA,
        extraHeaders: Map<String, String> = emptyMap(),
        maxBytes: Int = 950_000,
        allowErrorBody: Boolean = false
    ): HttpFetchResult {
        val req = buildTextRequest(url, userAgent, extraHeaders)
        return runCatching {
            fastMetadataClient.newCall(req).execute().use { resp ->
                readHttpFetchResult(resp, maxBytes, allowErrorBody)
            }
        }.getOrElse {
            HttpFetchResult(finalUrl = url, statusCode = 0, body = null, contentType = "")
        }
    }

    suspend fun getTextAsync(
        url: String,
        userAgent: String = CHROME_UA,
        extraHeaders: Map<String, String> = emptyMap(),
        maxBytes: Int = 950_000,
        allowErrorBody: Boolean = false
    ): HttpFetchResult = suspendCancellableCoroutine { cont ->
        val call = fastMetadataClient.newCall(buildTextRequest(url, userAgent, extraHeaders))
        cont.invokeOnCancellation { runCatching { call.cancel() } }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                if (cont.isActive) {
                    cont.resume(HttpFetchResult(finalUrl = url, statusCode = 0, body = null, contentType = ""))
                }
            }

            override fun onResponse(call: Call, response: Response) {
                response.use { resp ->
                    val parsed = runCatching {
                        readHttpFetchResult(resp, maxBytes, allowErrorBody)
                    }.getOrElse {
                        HttpFetchResult(finalUrl = url, statusCode = 0, body = null, contentType = "")
                    }
                    if (cont.isActive) {
                        cont.resume(parsed)
                    }
                }
            }
        })
    }

    private fun buildTextRequest(
        url: String,
        userAgent: String,
        extraHeaders: Map<String, String>
    ): Request {
        val reqBuilder = Request.Builder()
            .url(url)
            .get()
            .header("User-Agent", userAgent)
            .header("Accept", "text/html,application/xhtml+xml,application/json,application/xml;q=0.9,*/*;q=0.8")
            .header("Accept-Language", "en-US,en;q=0.9")
        extraHeaders.forEach { (k, v) -> reqBuilder.header(k, v) }
        return reqBuilder.build()
    }

    private fun readHttpFetchResult(
        resp: Response,
        maxBytes: Int,
        allowErrorBody: Boolean
    ): HttpFetchResult {
        val finalUrl = resp.request.url.toString()
        val contentType = resp.header("Content-Type").orEmpty().lowercase(Locale.US)
        val shouldRead = (resp.isSuccessful || allowErrorBody) && isTextualContentType(contentType)
        val text = if (shouldRead) {
            readBoundedText(resp.body?.byteStream(), maxBytes)
        } else null
        return HttpFetchResult(
            finalUrl = finalUrl,
            statusCode = resp.code,
            body = text,
            contentType = contentType
        )
    }

    fun resolveLocationOnly(
        startUrl: String,
        userAgent: String = CHROME_UA,
        maxHops: Int = 5,
        unwrapRedirect: (String) -> String = { it }
    ): String {
        var current = startUrl
        for (hop in 0 until maxHops) {
            val nextUrl = runCatching {
                val req = Request.Builder()
                    .url(current)
                    .get()
                    .header("User-Agent", userAgent)
                    .header("Range", "bytes=0-0")
                    .header("Accept", "text/html,*/*;q=0.8")
                    .build()

                noRedirectClient.newCall(req).execute().use { resp ->
                    val code = resp.code
                    if (code in 300..399) {
                        val loc = resp.header("Location") ?: return@use null
                        val nextAbs = runCatching { URI(current).resolve(loc).toString() }.getOrDefault(loc)
                        val unwrapped = unwrapRedirect(nextAbs)
                        if (unwrapped.contains("/login", ignoreCase = true)) null else unwrapped
                    } else null
                }
            }.getOrNull() ?: break
            current = nextUrl
        }
        return current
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
        downloadFileInternal(
            streamUrl = streamUrl,
            targetFile = targetFile,
            userAgent = userAgent,
            referer = referer
        ) { downloaded, totalBytes, speedStr, eta ->
            val rawFraction = if (totalBytes > 0L) (downloaded.toFloat() / totalBytes).coerceIn(0f, 1f) else 0f
            val pct = (rangeStartPct + rawFraction * (rangeEndPct - rangeStartPct)).coerceIn(0f, 99f)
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

    fun downloadFileWithByteProgress(
        streamUrl: String,
        targetFile: File,
        userAgent: String = CHROME_UA,
        referer: String? = null,
        onBytes: (downloadedBytes: Long, totalBytes: Long) -> Unit
    ) {
        downloadFileInternal(
            streamUrl = streamUrl,
            targetFile = targetFile,
            userAgent = userAgent,
            referer = referer
        ) { downloaded, totalBytes, _, _ ->
            onBytes(downloaded, totalBytes)
        }
    }

    private fun downloadFileInternal(
        streamUrl: String,
        targetFile: File,
        userAgent: String,
        referer: String?,
        onTick: (downloaded: Long, totalBytes: Long, speedStr: String, etaSec: Long) -> Unit
    ) {
        val reqBuilder = Request.Builder()
            .url(streamUrl)
            .get()
            .header("User-Agent", userAgent)
            .header("Accept", "*/*")
        if (!referer.isNullOrBlank()) {
            reqBuilder.header("Referer", referer)
        }

        downloadClient.newCall(reqBuilder.build()).execute().use { resp ->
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
                    val buf = ByteArray(128 * 1024)
                    while (true) {
                        val read = input.read(buf)
                        if (read <= 0) break
                        out.write(buf, 0, read)
                        downloaded += read

                        val now = System.currentTimeMillis()
                        if (now - lastNotify >= 220L) {
                            lastNotify = now
                            val elapsedSec = ((now - startTime) / 1000.0).coerceAtLeast(0.2)
                            val bytesPerSec = downloaded / elapsedSec
                            val speedMb = bytesPerSec / (1024.0 * 1024.0)
                            val speedStr = if (speedMb >= 1.0) {
                                String.format(Locale.US, "%.1f MB/s", speedMb)
                            } else {
                                String.format(Locale.US, "%.0f KB/s", bytesPerSec / 1024.0)
                            }
                            val eta = if (totalBytes > 0L && bytesPerSec > 100.0) {
                                ((totalBytes - downloaded) / bytesPerSec).toLong().coerceAtLeast(0L)
                            } else -1L
                            onTick(downloaded, totalBytes, speedStr, eta)
                        }
                    }
                    out.flush()
                }
            }
            onTick(downloaded, totalBytes, "", 0L)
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
            val buf = CharArray(32 * 1024)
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
