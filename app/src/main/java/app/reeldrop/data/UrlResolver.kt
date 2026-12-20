package app.reeldrop.data

import app.reeldrop.domain.model.AudioCodecOption
import app.reeldrop.domain.model.MediaAnalysis
import app.reeldrop.domain.model.SocialPlatform
import app.reeldrop.domain.model.VideoQualityOption
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.net.URLDecoder
import java.util.Locale

data class UrlResolutionResult(
    val resolvedUrl: String,
    val directAnalysis: MediaAnalysis?
)

object UrlResolver {

    private val trackingParams = setOf(
        "igsh", "igshid", "fbclid", "mibextid", "utm_source",
        "utm_medium", "utm_campaign", "utm_term", "utm_content", "si"
    )

    private const val CHROME_UA =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

    fun canonicalizeQuick(rawUrl: String): String {
        val unwrapped = unwrapRedirectParam(rawUrl.trim())
        val uri = runCatching { URI(unwrapped) }.getOrNull() ?: return unwrapped
        val rawHost = (uri.host ?: return unwrapped).lowercase(Locale.US)

        val normalizedHost = when {
            rawHost == "m.facebook.com" || rawHost == "touch.facebook.com" || rawHost == "mbasic.facebook.com" ->
                "www.facebook.com"
            rawHost == "threads.com" || rawHost == "www.threads.com" ->
                "www.threads.net"
            rawHost == "vxtwitter.com" || rawHost == "fxtwitter.com" || rawHost == "fixupx.com" || rawHost == "twittpr.com" ->
                "x.com"
            rawHost == "m.youtube.com" ->
                "www.youtube.com"
            else -> rawHost
        }

        val cleanedQuery = uri.rawQuery?.split('&')
            ?.filter { part ->
                val key = part.substringBefore('=').lowercase(Locale.US)
                val isXTracking = (normalizedHost == "x.com" || normalizedHost == "twitter.com") && key == "s"
                key.isNotBlank() && key !in trackingParams && !isXTracking
            }
            ?.takeIf { it.isNotEmpty() }
            ?.joinToString("&")

        return runCatching {
            URI(
                uri.scheme,
                uri.rawUserInfo,
                normalizedHost,
                uri.port,
                uri.rawPath,
                cleanedQuery,
                null
            ).toASCIIString()
        }.getOrDefault(unwrapped)
    }

    fun unwrapRedirectParam(url: String): String {
        val uri = runCatching { URI(url) }.getOrNull() ?: return url
        val host = (uri.host ?: "").lowercase(Locale.US)
        val path = (uri.rawPath ?: "").lowercase(Locale.US)
        if (host.endsWith("facebook.com") && (path.startsWith("/l.php") || path.startsWith("/login"))) {
            val targetKey = if (path.startsWith("/l.php")) "u" else "next"
            val param = uri.rawQuery?.split('&')
                ?.firstOrNull { it.startsWith("$targetKey=") }
                ?.substringAfter("$targetKey=")
            if (!param.isNullOrBlank()) {
                val decoded = runCatching { URLDecoder.decode(param, "UTF-8") }.getOrNull()
                if (!decoded.isNullOrBlank() && (decoded.startsWith("https://") || decoded.startsWith("http://"))) {
                    return decoded
                }
            }
        }
        return url
    }

    suspend fun resolveAndTryDirect(detected: DetectedLink): UrlResolutionResult = withContext(Dispatchers.IO) {
        val startUrl = canonicalizeQuick(detected.normalizedUrl)
        val fetchOutcome = fetchWithRedirectTrace(startUrl)

        val finalUrl = fetchOutcome.finalUrl
        val html = fetchOutcome.html

        val canonicalFromHtml = if (html != null) {
            extractCanonicalVideoUrl(html, detected.platform)
        } else null

        val bestUrl = canonicalFromHtml ?: finalUrl
        val detectedBest = PlatformDetector.detect(bestUrl) ?: detected.copy(normalizedUrl = bestUrl)

        var directAnalysis = if (html != null) {
            buildDirectAnalysisFromHtml(
                html = html,
                rawUrl = detected.normalizedUrl,
                resolvedUrl = bestUrl,
                platform = detectedBest.platform,
                contentTypeBadge = detectedBest.contentTypeBadge
            )
        } else null

        // Instagram public Reels/Posts often expose direct video_url in /embed/captioned/
        if (directAnalysis == null && detectedBest.platform == SocialPlatform.INSTAGRAM) {
            val embedUrl = buildInstagramEmbedUrl(bestUrl)
            if (embedUrl != null) {
                val embedHtml = fetchWithRedirectTrace(embedUrl).html
                if (embedHtml != null) {
                    directAnalysis = buildDirectAnalysisFromHtml(
                        html = embedHtml,
                        rawUrl = detected.normalizedUrl,
                        resolvedUrl = bestUrl,
                        platform = detectedBest.platform,
                        contentTypeBadge = detectedBest.contentTypeBadge
                    )
                }
            }
        }

        UrlResolutionResult(
            resolvedUrl = bestUrl,
            directAnalysis = directAnalysis
        )
    }

    private data class FetchOutcome(
        val finalUrl: String,
        val html: String?
    )

    private fun fetchWithRedirectTrace(startUrl: String): FetchOutcome {
        var current = startUrl
        for (hop in 0 until 6) {
            val result = runCatching {
                val conn = (URL(current).openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    instanceFollowRedirects = false
                    connectTimeout = 4500
                    readTimeout = 5000
                    setRequestProperty("User-Agent", CHROME_UA)
                    setRequestProperty("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                    setRequestProperty("Accept-Language", "en-US,en;q=0.9")
                    setRequestProperty("Sec-Fetch-Mode", "navigate")
                    setRequestProperty("Sec-Fetch-Site", "none")
                    setRequestProperty("Sec-Fetch-Dest", "document")
                    setRequestProperty("Upgrade-Insecure-Requests", "1")
                }
                try {
                    val code = conn.responseCode
                    if (code in 300..399) {
                        val loc = conn.getHeaderField("Location")
                        if (!loc.isNullOrBlank()) {
                            val nextAbs = URL(URL(current), loc).toString()
                            val unwrappedNext = unwrapRedirectParam(nextAbs)
                            if (unwrappedNext.contains("/login", ignoreCase = true)) {
                                // Stop redirect loop on login wall without discarding unwrapped target
                                FetchOutcome(canonicalizeQuick(current), null) to true
                            } else {
                                FetchOutcome(canonicalizeQuick(unwrappedNext), null) to false
                            }
                        } else {
                            FetchOutcome(canonicalizeQuick(current), null) to true
                        }
                    } else if (code in 200..299) {
                        val contentType = conn.contentType.orEmpty().lowercase(Locale.US)
                        val body = if ("text/html" in contentType || "application/xhtml" in contentType || contentType.isBlank()) {
                            readUpToBytes(conn, maxBytes = 2_600_000)
                        } else null
                        FetchOutcome(canonicalizeQuick(current), body) to true
                    } else {
                        FetchOutcome(canonicalizeQuick(current), null) to true
                    }
                } finally {
                    conn.disconnect()
                }
            }.getOrNull() ?: return FetchOutcome(canonicalizeQuick(current), null)

            if (result.second) {
                return result.first
            }
            current = result.first.finalUrl
        }
        return FetchOutcome(canonicalizeQuick(current), null)
    }

    private fun readUpToBytes(conn: HttpURLConnection, maxBytes: Int): String {
        val sb = StringBuilder()
        conn.inputStream.bufferedReader(Charsets.UTF_8).use { reader ->
            val buf = CharArray(16 * 1024)
            var total = 0
            while (true) {
                val n = reader.read(buf)
                if (n <= 0) break
                total += n
                sb.append(buf, 0, n)
                if (total >= maxBytes) break
            }
        }
        return sb.toString()
    }

    internal fun extractCanonicalVideoUrl(html: String, platform: SocialPlatform): String? {
        val ogUrl = extractMetaContent(html, "og:url")
            ?: extractLinkCanonical(html)

        if (!ogUrl.isNullOrBlank() && ogUrl.startsWith("http", ignoreCase = true)) {
            val clean = canonicalizeQuick(decodeHtmlEntities(ogUrl))
            if (!clean.contains("/share/", ignoreCase = true) && !clean.contains("/login", ignoreCase = true)) {
                return clean
            }
        }

        if (platform == SocialPlatform.FACEBOOK) {
            val fbPatterns = listOf(
                Regex("""(https?:\\?/\\?/(?:www\.)?facebook\.com\\?/reel\\?/\d+)"""),
                Regex("""(https?:\\?/\\?/(?:www\.)?facebook\.com\\?/watch/?\?v=\d+)"""),
                Regex("""(https?:\\?/\\?/(?:www\.)?facebook\.com\\?/[^"\\]+\\?/videos\\?/\d+)""")
            )
            for (pat in fbPatterns) {
                val raw = pat.find(html)?.groupValues?.getOrNull(1) ?: continue
                val clean = cleanExtractedUrl(raw)
                if (!clean.isNullOrBlank()) return canonicalizeQuick(clean)
            }
        }

        if (platform == SocialPlatform.INSTAGRAM) {
            val igPat = Regex("""(https?:\\?/\\?/(?:www\.)?instagram\.com\\?/(?:reel|p|tv)\\?/[A-Za-z0-9_-]+)""")
            val raw = igPat.find(html)?.groupValues?.getOrNull(1)
            val clean = cleanExtractedUrl(raw)
            if (!clean.isNullOrBlank()) return canonicalizeQuick(clean)
        }

        return null
    }

    internal fun buildDirectAnalysisFromHtml(
        html: String,
        rawUrl: String,
        resolvedUrl: String,
        platform: SocialPlatform,
        contentTypeBadge: String
    ): MediaAnalysis? {
        val hdUrl = firstValidUrlFromPatterns(
            html,
            listOf(
                Regex(""""browser_native_hd_url"\s*:\s*"(https?:\\?/\\?/[^"]+)""""),
                Regex(""""playable_url_quality_hd"\s*:\s*"(https?:\\?/\\?/[^"]+)""""),
                Regex(""""video_url"\s*:\s*"(https?:\\?/\\?/[^"]+)""""),
                Regex(""""og:video:secure_url"\s+content=["'](https?://[^"']+)["']""", RegexOption.IGNORE_CASE),
                Regex("""property=["']og:video:secure_url["'][^>]+content=["'](https?://[^"']+)["']""", RegexOption.IGNORE_CASE)
            )
        )

        val sdUrl = firstValidUrlFromPatterns(
            html,
            listOf(
                Regex(""""browser_native_sd_url"\s*:\s*"(https?:\\?/\\?/[^"]+)""""),
                Regex(""""playable_url"\s*:\s*"(https?:\\?/\\?/[^"]+)""""),
                Regex(""""contentUrl"\s*:\s*"(https?:\\?/\\?/[^"]+)""""),
                Regex(""""video_versions"\s*:\s*\[\s*\{[^}]*"url"\s*:\s*"(https?:\\?/\\?/[^"]+)""""),
                Regex("""<video[^>]+src=["'](https?://[^"']+)["']""", RegexOption.IGNORE_CASE),
                Regex("""<source[^>]+src=["'](https?://[^"']+)["']""", RegexOption.IGNORE_CASE)
            )
        )

        val ogVideo = extractMetaContent(html, "og:video:secure_url")
            ?: extractMetaContent(html, "og:video")
            ?: extractMetaContent(html, "og:video:url")
            ?: extractMetaContent(html, "twitter:player:stream")
        val cleanOgVideo = cleanExtractedUrl(ogVideo)?.takeIf { isPlayableVideoUrl(it) }

        val primaryUrl = hdUrl ?: sdUrl ?: cleanOgVideo ?: return null

        val qualityOptions = buildList {
            if (hdUrl != null) {
                add(
                    VideoQualityOption(
                        id = "direct_hd",
                        label = "HD Quality",
                        badge = "HD",
                        height = 1080,
                        fps = null,
                        estimatedBytes = null,
                        selector = "best",
                        directUrl = hdUrl
                    )
                )
            }
            if (sdUrl != null && sdUrl != hdUrl) {
                add(
                    VideoQualityOption(
                        id = "direct_sd",
                        label = if (hdUrl != null) "Standard Quality" else "Best Quality",
                        badge = if (hdUrl != null) "SD" else "MP4",
                        height = 720,
                        fps = null,
                        estimatedBytes = null,
                        selector = "best",
                        directUrl = sdUrl
                    )
                )
            }
            if (isEmpty() && cleanOgVideo != null) {
                add(
                    VideoQualityOption(
                        id = "direct_og",
                        label = "Best Quality",
                        badge = "MP4",
                        height = 720,
                        fps = null,
                        estimatedBytes = null,
                        selector = "best",
                        directUrl = cleanOgVideo
                    )
                )
            }
        }

        val rawTitle = extractMetaContent(html, "og:title")
            ?: extractMetaContent(html, "twitter:title")
            ?: extractHtmlTitle(html)
        val cleanTitle = rawTitle
            ?.let(::decodeHtmlEntities)
            ?.trim()
            ?.takeIf {
                it.isNotBlank() &&
                    !it.equals("Facebook", ignoreCase = true) &&
                    !it.equals("Instagram", ignoreCase = true) &&
                    !it.contains("Log in or sign up", ignoreCase = true)
            }
            ?: "${platform.displayName} $contentTypeBadge"

        val thumb = firstValidUrlFromPatterns(
            html,
            listOf(
                Regex(""""preferred_thumbnail"\s*:\s*\{\s*"image"\s*:\s*\{\s*"uri"\s*:\s*"(https?:\\?/\\?/[^"]+)"""")
            )
        ) ?: cleanExtractedUrl(extractMetaContent(html, "og:image"))
            ?: cleanExtractedUrl(extractMetaContent(html, "twitter:image"))

        val durationMs = Regex(""""playable_duration_in_ms"\s*:\s*(\d+)""")
            .find(html)?.groupValues?.getOrNull(1)?.toLongOrNull() ?: 0L

        return MediaAnalysis(
            rawUrl = rawUrl,
            resolvedUrl = resolvedUrl,
            directMediaUrl = primaryUrl,
            platform = platform,
            contentTypeBadge = contentTypeBadge,
            title = cleanTitle.take(120),
            uploader = platform.displayName,
            durationSeconds = (durationMs / 1000L).coerceAtLeast(0L),
            thumbnailUrl = thumb?.takeIf { it.startsWith("http", ignoreCase = true) },
            videoOptions = qualityOptions,
            audioOptions = AudioCodecOption.entries
        )
    }

    private fun buildInstagramEmbedUrl(url: String): String? {
        val m = Regex("""instagram\.com/(reel|reels|p|tv)/([A-Za-z0-9_-]+)""", RegexOption.IGNORE_CASE)
            .find(url) ?: return null
        val kind = if (m.groupValues[1].startsWith("reel", true)) "reel" else m.groupValues[1].lowercase(Locale.US)
        val code = m.groupValues[2]
        return "https://www.instagram.com/$kind/$code/embed/captioned/"
    }

    private fun firstValidUrlFromPatterns(html: String, patterns: List<Regex>): String? {
        for (regex in patterns) {
            val raw = regex.find(html)?.groupValues?.getOrNull(1) ?: continue
            val clean = cleanExtractedUrl(raw) ?: continue
            if (clean.startsWith("http")) return clean
        }
        return null
    }

    private fun extractMetaContent(html: String, propertyName: String): String? {
        val escaped = Regex.escape(propertyName)
        val p1 = Regex(
            """<meta[^>]+(?:property|name)=["']$escaped["'][^>]+content=["']([^"']+)["']""",
            RegexOption.IGNORE_CASE
        )
        val p2 = Regex(
            """<meta[^>]+content=["']([^"']+)["'][^>]+(?:property|name)=["']$escaped["']""",
            RegexOption.IGNORE_CASE
        )
        return p1.find(html)?.groupValues?.getOrNull(1)
            ?: p2.find(html)?.groupValues?.getOrNull(1)
    }

    private fun extractLinkCanonical(html: String): String? {
        val p1 = Regex("""<link[^>]+rel=["']canonical["'][^>]+href=["']([^"']+)["']""", RegexOption.IGNORE_CASE)
        val p2 = Regex("""<link[^>]+href=["']([^"']+)["'][^>]+rel=["']canonical["']""", RegexOption.IGNORE_CASE)
        return p1.find(html)?.groupValues?.getOrNull(1)
            ?: p2.find(html)?.groupValues?.getOrNull(1)
    }

    private fun extractHtmlTitle(html: String): String? =
        Regex("""<title[^>]*>([^<]+)</title>""", RegexOption.IGNORE_CASE)
            .find(html)?.groupValues?.getOrNull(1)

    private fun cleanExtractedUrl(raw: String?): String? {
        if (raw.isNullOrBlank()) return null
        val unescaped = raw
            .replace("\\u0026", "&")
            .replace("\\u002F", "/")
            .replace("\\/", "/")
            .let(::decodeHtmlEntities)
            .trim()
        return unescaped.takeIf { it.startsWith("https://") || it.startsWith("http://") }
    }

    private fun isPlayableVideoUrl(url: String): Boolean {
        val lower = url.lowercase(Locale.US)
        return ".mp4" in lower || ".m4v" in lower || ".mov" in lower || "video" in lower || "fbcdn" in lower || "cdninstagram" in lower
    }

    private fun decodeHtmlEntities(s: String): String {
        return s
            .replace("&amp;", "&")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace("&#x27;", "'")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
    }
}
