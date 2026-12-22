package app.reeldrop.data

import app.reeldrop.domain.model.MediaAnalysis
import app.reeldrop.domain.model.SocialPlatform
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jsoup.Jsoup
import java.net.URI
import java.net.URLDecoder
import java.util.Locale

data class UrlResolutionResult(
    val resolvedUrl: String,
    val directAnalysis: MediaAnalysis?
)

object UrlResolver {

    private val trackingParams = setOf(
        "igsh", "igshid", "fbclid", "mibextid", "utm_source",
        "utm_medium", "utm_campaign", "utm_term", "utm_content", "si",
        "share_id", "sender_web_id"
    )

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
        val resolvedUrl = resolveShortLinkIfNeeded(startUrl, detected.platform)
        val detectedBest = PlatformDetector.detect(resolvedUrl) ?: detected.copy(normalizedUrl = resolvedUrl)

        val directAnalysis = PlatformExtractors.extractForPlatform(
            rawUrl = detected.normalizedUrl,
            resolvedUrl = resolvedUrl,
            detected = detectedBest
        )

        UrlResolutionResult(
            resolvedUrl = directAnalysis?.resolvedUrl ?: resolvedUrl,
            directAnalysis = directAnalysis
        )
    }

    private fun resolveShortLinkIfNeeded(url: String, platform: SocialPlatform): String {
        val lower = url.lowercase(Locale.US)
        val isShortOrRedirect = when (platform) {
            SocialPlatform.SNAPCHAT -> "t.snapchat.com" in lower || "story.snapchat.com/s/" in lower
            SocialPlatform.X_TWITTER -> "t.co/" in lower
            SocialPlatform.FACEBOOK -> "fb.watch" in lower || "/share/" in lower || "fb.gg" in lower || "fb.com" in lower
            SocialPlatform.INSTAGRAM -> "/share/" in lower || "instagr.am" in lower
            SocialPlatform.PINTEREST -> "pin.it" in lower
            SocialPlatform.REDDIT -> "redd.it" in lower || "/s/" in lower
            SocialPlatform.TIKTOK -> false // TikWM resolves vm/vt short links directly in parallel
            else -> false
        }
        if (!isShortOrRedirect) return url

        val ua = if (platform == SocialPlatform.SNAPCHAT) {
            HttpClientProvider.WHATSAPP_UA
        } else {
            HttpClientProvider.CHROME_UA
        }
        val traced = HttpClientProvider.resolveLocationOnly(
            startUrl = url,
            userAgent = ua,
            unwrapRedirect = ::unwrapRedirectParam
        )
        return canonicalizeQuick(traced)
    }

    internal fun extractCanonicalVideoUrl(html: String, platform: SocialPlatform): String? {
        val doc = Jsoup.parse(html)
        val ogUrl = doc.selectFirst("meta[property='og:url']")?.attr("content")?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?: doc.selectFirst("link[rel='canonical']")?.attr("href")?.trim()?.takeIf { it.isNotEmpty() }

        if (!ogUrl.isNullOrBlank() && ogUrl.startsWith("http", ignoreCase = true)) {
            val clean = canonicalizeQuick(PlatformExtractors.decodeHtmlEntities(ogUrl))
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
                val clean = PlatformExtractors.cleanExtractedUrl(raw)
                if (!clean.isNullOrBlank()) return canonicalizeQuick(clean)
            }
        }

        if (platform == SocialPlatform.INSTAGRAM) {
            val igPat = Regex("""(https?:\\?/\\?/(?:www\.)?instagram\.com\\?/(?:reel|p|tv)\\?/[A-Za-z0-9_-]+)""")
            val raw = igPat.find(html)?.groupValues?.getOrNull(1)
            val clean = PlatformExtractors.cleanExtractedUrl(raw)
            if (!clean.isNullOrBlank()) return canonicalizeQuick(clean)
        }

        if (platform == SocialPlatform.SNAPCHAT) {
            val snapPat = Regex("""(https?:\\?/\\?/(?:www\.)?snapchat\.com\\?/(?:@[A-Za-z0-9._-]+\\?/)?spotlight\\?/[A-Za-z0-9_-]+)""")
            val raw = snapPat.find(html)?.groupValues?.getOrNull(1)
            val clean = PlatformExtractors.cleanExtractedUrl(raw)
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
    ): MediaAnalysis? = PlatformExtractors.buildDirectAnalysisFromHtml(
        html = html,
        rawUrl = rawUrl,
        resolvedUrl = resolvedUrl,
        platform = platform,
        contentTypeBadge = contentTypeBadge
    )
}
