package app.reeldrop.data

import app.reeldrop.domain.model.SocialPlatform
import java.net.URI
import java.util.Locale

data class DetectedLink(
    val normalizedUrl: String,
    val platform: SocialPlatform,
    val contentTypeBadge: String
)

object PlatformDetector {

    private val urlRegex = Regex(
        """\b((?:https?://)?(?:[a-zA-Z0-9-]+\.)+[a-zA-Z]{2,}(?::\d{2,5})?(?:/[^\s<>"'\)\]]*)?)""",
        RegexOption.IGNORE_CASE
    )

    private val fileExtensionWhitelistGuard = setOf(
        "mp4", "mp3", "m4a", "mkv", "webm", "opus", "ogg", "wav", "flac",
        "jpg", "jpeg", "png", "webp", "gif", "apk", "zip", "txt", "json", "pdf"
    )

    fun extractFirstValidUrl(rawText: String?): String? {
        if (rawText.isNullOrBlank()) return null
        val trimmed = rawText.trim()

        for (match in urlRegex.findAll(trimmed)) {
            val idx = match.range.first
            val candidate = match.value.trim().trimEnd('.', ',', ')', ']', '"', '\'', '!', '?')
            val hasExplicitHttp = candidate.startsWith("http://", true) || candidate.startsWith("https://", true)

            if (!hasExplicitHttp && idx > 0) {
                val prevChar = trimmed[idx - 1]
                if (prevChar == '/' || prevChar == ':' || prevChar == '@') continue
            }

            val normalized = if (hasExplicitHttp) candidate else "https://$candidate"
            val parsed = runCatching { URI(normalized) }.getOrNull() ?: continue
            val scheme = parsed.scheme?.lowercase(Locale.US)
            val host = parsed.host?.lowercase(Locale.US)
            if ((scheme == "https" || scheme == "http") && !host.isNullOrBlank() && host.contains('.')) {
                val tld = host.substringAfterLast('.')
                if (!hasExplicitHttp && tld in fileExtensionWhitelistGuard) continue
                return normalized
            }
        }
        return null
    }

    fun detect(rawInput: String): DetectedLink? {
        val url = extractFirstValidUrl(rawInput) ?: return null
        val uri = runCatching { URI(url) }.getOrNull() ?: return null
        val rawHost = (uri.host ?: "").lowercase(Locale.US)
        val host = rawHost.removePrefix("www.").removePrefix("m.")
        val path = (uri.rawPath ?: "").lowercase(Locale.US)

        val platform = when {
            host == "youtu.be" || host == "youtube.com" || host.endsWith(".youtube.com") || host.endsWith(".youtube-nocookie.com") ->
                SocialPlatform.YOUTUBE
            host == "instagram.com" || host.endsWith(".instagram.com") || host == "instagr.am" ->
                SocialPlatform.INSTAGRAM
            host == "facebook.com" || host.endsWith(".facebook.com") || host == "fb.watch" || host == "fb.gg" || host == "fb.com" || host.endsWith(".fb.com") ->
                SocialPlatform.FACEBOOK
            host == "tiktok.com" || host.endsWith(".tiktok.com") ->
                SocialPlatform.TIKTOK
            host == "threads.net" || host.endsWith(".threads.net") || host == "threads.com" || host.endsWith(".threads.com") ->
                SocialPlatform.THREADS
            host == "x.com" || host.endsWith(".x.com") || host == "twitter.com" || host.endsWith(".twitter.com") ||
                host == "t.co" || host.endsWith("fxtwitter.com") || host.endsWith("vxtwitter.com") ||
                host.endsWith("fixupx.com") ->
                SocialPlatform.X_TWITTER
            host == "snapchat.com" || host.endsWith(".snapchat.com") ->
                SocialPlatform.SNAPCHAT
            host == "reddit.com" || host.endsWith(".reddit.com") || host == "redd.it" ||
                host == "v.redd.it" || host == "rxddit.com" || host == "vxreddit.com" ->
                SocialPlatform.REDDIT
            host == "pinterest.com" || host.endsWith(".pinterest.com") || host == "pin.it" ->
                SocialPlatform.PINTEREST
            host == "vimeo.com" || host.endsWith(".vimeo.com") ->
                SocialPlatform.VIMEO
            host == "twitch.tv" || host.endsWith(".twitch.tv") ->
                SocialPlatform.TWITCH
            host == "soundcloud.com" || host.endsWith(".soundcloud.com") || host == "on.soundcloud.com" ->
                SocialPlatform.SOUNDCLOUD
            else -> SocialPlatform.WEB
        }

        val contentType = when (platform) {
            SocialPlatform.YOUTUBE -> when {
                "/shorts/" in path -> "Short"
                host.startsWith("music.") -> "Music"
                "/live/" in path -> "Live / Stream"
                else -> "Video"
            }
            SocialPlatform.INSTAGRAM -> when {
                "/reel/" in path || "/reels/" in path -> "Reel"
                "/stories/" in path -> "Story"
                "/tv/" in path -> "IGTV"
                else -> "Post / Video"
            }
            SocialPlatform.FACEBOOK -> when {
                "/reel/" in path || "/reel" in path -> "Reel"
                "/stories/" in path -> "Story"
                "/watch" in path || host == "fb.watch" -> "Watch Video"
                else -> "Video"
            }
            SocialPlatform.TIKTOK -> when {
                "/photo/" in path -> "Slideshow"
                else -> "TikTok Video"
            }
            SocialPlatform.THREADS -> "Threads Clip"
            SocialPlatform.X_TWITTER -> "X Video"
            SocialPlatform.SNAPCHAT -> when {
                "/spotlight/" in path -> "Spotlight"
                "/stories/" in path || "/s/" in path || host.startsWith("story.") -> "Story"
                else -> "Snap Video"
            }
            SocialPlatform.TWITCH -> if ("/clip/" in path || host.startsWith("clips.")) "Clip" else "Video"
            SocialPlatform.SOUNDCLOUD -> "Audio"
            else -> "Video"
        }

        return DetectedLink(
            normalizedUrl = url,
            platform = platform,
            contentTypeBadge = contentType
        )
    }

    fun looksLikeAuthError(message: String?): Boolean {
        if (message.isNullOrBlank()) return false
        val lower = message.lowercase(Locale.US)
        return listOf(
            "login", "logged in", "sign in", "cookies", "private", "403", "401",
            "restricted", "authentication", "authorization", "members-only",
            "age-restricted", "confirm your age", "not available on this app",
            "unable to extract", "requested content is not available"
        ).any { it in lower }
    }
}
