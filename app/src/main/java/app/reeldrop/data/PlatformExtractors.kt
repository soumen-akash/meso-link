package app.reeldrop.data

import app.reeldrop.domain.model.AudioCodecOption
import app.reeldrop.domain.model.MediaAnalysis
import app.reeldrop.domain.model.SocialPlatform
import app.reeldrop.domain.model.VideoQualityOption
import com.google.gson.JsonElement
import com.google.gson.JsonParser
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import java.net.URLEncoder
import java.util.Locale

internal data class VideoObjectMeta(
    val contentUrl: String,
    val title: String?,
    val description: String?,
    val thumbnailUrl: String?,
    val uploader: String?,
    val durationSeconds: Long,
    val width: Int,
    val height: Int,
    val pageUrl: String?
)

internal object PlatformExtractors {

    private val isoDurationRegex = Regex(
        """^P(?:\d+Y)?(?:\d+M)?(?:\d+D)?(?:T(?:(\d+(?:[.,]\d+)?)H)?(?:(\d+(?:[.,]\d+)?)M)?(?:(\d+(?:[.,]\d+)?)S)?)?$""",
        RegexOption.IGNORE_CASE
    )

    suspend fun extractForPlatform(
        rawUrl: String,
        resolvedUrl: String,
        detected: DetectedLink
    ): MediaAnalysis? {
        return when (detected.platform) {
            SocialPlatform.SNAPCHAT -> extractSnapchatParallel(rawUrl, resolvedUrl, detected)
            SocialPlatform.TIKTOK -> extractTikTokParallel(rawUrl, resolvedUrl, detected)
            SocialPlatform.X_TWITTER -> extractXTwitterParallel(rawUrl, resolvedUrl, detected)
            SocialPlatform.INSTAGRAM -> extractInstagramParallel(rawUrl, resolvedUrl, detected)
            SocialPlatform.THREADS -> extractThreadsParallel(rawUrl, resolvedUrl, detected)
            SocialPlatform.FACEBOOK -> extractFacebookParallel(rawUrl, resolvedUrl, detected)
            SocialPlatform.PINTEREST -> extractPinterest(rawUrl, resolvedUrl, detected)
            SocialPlatform.REDDIT -> extractReddit(rawUrl, resolvedUrl, detected)
            SocialPlatform.YOUTUBE -> null
            else -> extractGenericFast(rawUrl, resolvedUrl, detected)
        }
    }

    private suspend fun extractSnapchatParallel(
        rawUrl: String,
        resolvedUrl: String,
        detected: DetectedLink
    ): MediaAnalysis? {
        val racers = listOf(
            HttpClientProvider.WHATSAPP_UA,
            HttpClientProvider.CURL_UA
        ).map<String, suspend () -> MediaAnalysis?> { ua ->
            {
                val res = HttpClientProvider.getTextAsync(
                    url = resolvedUrl,
                    userAgent = ua,
                    allowErrorBody = true
                )
                val body = res.body?.takeIf { hasSnapchatVideoMarkup(it) }
                if (body != null) {
                    val finalUrl = UrlResolver.canonicalizeQuick(res.finalUrl.ifBlank { resolvedUrl })
                    parseSnapchatHtml(body, rawUrl, finalUrl, detected)
                } else null
            }
        }
        return HttpClientProvider.raceFirstNonNull(racers)
    }

    private suspend fun extractTikTokParallel(
        rawUrl: String,
        resolvedUrl: String,
        detected: DetectedLink
    ): MediaAnalysis? {
        val encoded = URLEncoder.encode(resolvedUrl, "UTF-8")
        return HttpClientProvider.raceFirstNonNull(
            listOf(
                {
                    val apiRes = HttpClientProvider.getTextAsync(
                        url = "https://www.tikwm.com/api/?url=$encoded&hd=1",
                        userAgent = HttpClientProvider.CHROME_UA
                    )
                    apiRes.body?.let { parseTikWmResponse(it, rawUrl, resolvedUrl, detected) }
                },
                {
                    val htmlRes = HttpClientProvider.getTextAsync(
                        url = resolvedUrl,
                        userAgent = HttpClientProvider.CHROME_UA
                    )
                    htmlRes.body?.let { parseTikTokHtml(it, rawUrl, htmlRes.finalUrl, detected) }
                }
            )
        )
    }

    private suspend fun extractXTwitterParallel(
        rawUrl: String,
        resolvedUrl: String,
        detected: DetectedLink
    ): MediaAnalysis? {
        val tweetId = Regex("""/(?:status|statuses)/(\d+)""", RegexOption.IGNORE_CASE)
            .find(resolvedUrl)?.groupValues?.getOrNull(1)
            ?: Regex("""/(?:status|statuses)/(\d+)""", RegexOption.IGNORE_CASE)
                .find(rawUrl)?.groupValues?.getOrNull(1)

        if (tweetId != null) {
            return HttpClientProvider.raceFirstNonNull(
                listOf(
                    {
                        val fxRes = HttpClientProvider.getTextAsync(
                            url = "https://api.fxtwitter.com/i/status/$tweetId",
                            userAgent = "MesoLink/2.3"
                        )
                        fxRes.body?.let { parseFxTwitterJson(it, rawUrl, resolvedUrl, detected) }
                    },
                    {
                        val vxRes = HttpClientProvider.getTextAsync(
                            url = "https://api.vxtwitter.com/Twitter/status/$tweetId",
                            userAgent = "MesoLink/2.3"
                        )
                        vxRes.body?.let { parseVxTwitterJson(it, rawUrl, resolvedUrl, detected) }
                    }
                )
            )
        }

        val html = HttpClientProvider.getTextAsync(resolvedUrl, userAgent = HttpClientProvider.CHROME_UA).body
        return html?.let { buildDirectAnalysisFromHtml(it, rawUrl, resolvedUrl, detected.platform, detected.contentTypeBadge) }
    }

    private suspend fun extractInstagramParallel(
        rawUrl: String,
        resolvedUrl: String,
        detected: DetectedLink
    ): MediaAnalysis? {
        val embedUrl = buildInstagramEmbedUrl(resolvedUrl)
        val racers = buildList<suspend () -> MediaAnalysis?> {
            if (embedUrl != null) {
                add {
                    val body = HttpClientProvider.getTextAsync(embedUrl, userAgent = HttpClientProvider.CHROME_UA).body
                    body?.let { buildDirectAnalysisFromHtml(it, rawUrl, resolvedUrl, detected.platform, detected.contentTypeBadge) }
                }
            }
            add {
                val body = HttpClientProvider.getTextAsync(resolvedUrl, userAgent = HttpClientProvider.CHROME_UA).body
                body?.let { buildDirectAnalysisFromHtml(it, rawUrl, resolvedUrl, detected.platform, detected.contentTypeBadge) }
            }
            add {
                val body = HttpClientProvider.getTextAsync(resolvedUrl, userAgent = HttpClientProvider.ANDROID_CHROME_UA).body
                body?.let { buildDirectAnalysisFromHtml(it, rawUrl, resolvedUrl, detected.platform, detected.contentTypeBadge) }
            }
        }
        return HttpClientProvider.raceFirstNonNull(racers)
    }

    private suspend fun extractThreadsParallel(
        rawUrl: String,
        resolvedUrl: String,
        detected: DetectedLink
    ): MediaAnalysis? {
        val uas = listOf(
            HttpClientProvider.WHATSAPP_UA,
            HttpClientProvider.ANDROID_CHROME_UA,
            HttpClientProvider.CHROME_UA
        )
        val racers = uas.map<String, suspend () -> MediaAnalysis?> { ua ->
            {
                val body = HttpClientProvider.getTextAsync(resolvedUrl, userAgent = ua).body
                body?.let { buildDirectAnalysisFromHtml(it, rawUrl, resolvedUrl, SocialPlatform.THREADS, detected.contentTypeBadge) }
            }
        }
        return HttpClientProvider.raceFirstNonNull(racers)
    }

    private suspend fun extractFacebookParallel(
        rawUrl: String,
        resolvedUrl: String,
        detected: DetectedLink
    ): MediaAnalysis? {
        val uas = listOf(
            HttpClientProvider.CHROME_UA,
            HttpClientProvider.ANDROID_CHROME_UA,
            HttpClientProvider.WHATSAPP_UA
        )
        val racers = uas.map<String, suspend () -> MediaAnalysis?> { ua ->
            {
                val res = HttpClientProvider.getTextAsync(resolvedUrl, userAgent = ua)
                res.body?.let { body ->
                    val canonical = UrlResolver.extractCanonicalVideoUrl(body, SocialPlatform.FACEBOOK) ?: res.finalUrl
                    buildDirectAnalysisFromHtml(body, rawUrl, canonical, SocialPlatform.FACEBOOK, detected.contentTypeBadge)
                }
            }
        }
        return HttpClientProvider.raceFirstNonNull(racers)
    }

    private fun extractPinterest(
        rawUrl: String,
        resolvedUrl: String,
        detected: DetectedLink
    ): MediaAnalysis? {
        val html = HttpClientProvider.getText(resolvedUrl, userAgent = HttpClientProvider.CHROME_UA).body
            ?: return null

        val mp4Url = firstValidUrlFromPatterns(
            html,
            listOf(
                Regex(""""url"\s*:\s*"(https?:\\?/\\?/v\d*\.pinimg\.com\\?/videos\\?/mc\\?/720p\\?/[^"]+\.mp4[^"]*)""""),
                Regex(""""url"\s*:\s*"(https?:\\?/\\?/v\d*\.pinimg\.com\\?/videos\\?/[^"]+\.mp4[^"]*)""""),
                Regex("""(https?://v\d*\.pinimg\.com/videos/[^\s"'\\<>]+\.mp4)""")
            )
        )
        if (mp4Url != null) {
            val doc = Jsoup.parse(html, resolvedUrl)
            val title = cleanTitleText(
                extractMeta(doc, "og:title") ?: doc.title(),
                SocialPlatform.PINTEREST,
                detected.contentTypeBadge
            )
            return MediaAnalysis(
                rawUrl = rawUrl,
                resolvedUrl = resolvedUrl,
                directMediaUrl = mp4Url,
                platform = SocialPlatform.PINTEREST,
                contentTypeBadge = detected.contentTypeBadge,
                title = title,
                uploader = "Pinterest",
                durationSeconds = 0L,
                thumbnailUrl = extractMeta(doc, "og:image"),
                videoOptions = listOf(
                    VideoQualityOption(
                        id = "pin_best",
                        label = "HD Quality",
                        badge = "720p",
                        height = 720,
                        fps = null,
                        estimatedBytes = null,
                        selector = "best",
                        directUrl = mp4Url
                    )
                ),
                audioOptions = AudioCodecOption.entries
            )
        }
        return buildDirectAnalysisFromHtml(html, rawUrl, resolvedUrl, SocialPlatform.PINTEREST, detected.contentTypeBadge)
    }

    private fun extractReddit(
        rawUrl: String,
        resolvedUrl: String,
        detected: DetectedLink
    ): MediaAnalysis? {
        val html = HttpClientProvider.getText(resolvedUrl, userAgent = HttpClientProvider.CHROME_UA).body
            ?: return null
        val doc = Jsoup.parse(html, resolvedUrl)
        val player = doc.selectFirst("shreddit-player")
        val packagedJson = player?.attr("packaged-media-json")
        if (!packagedJson.isNullOrBlank()) {
            val mp4 = firstValidUrlFromPatterns(
                packagedJson,
                listOf(Regex(""""url"\s*:\s*"(https?:\\?/\\?/[^"]+\.mp4[^"]*)""""))
            )
            if (mp4 != null && !mp4.contains("CMAF_", ignoreCase = true)) {
                val title = cleanTitleText(extractMeta(doc, "og:title") ?: doc.title(), SocialPlatform.REDDIT, detected.contentTypeBadge)
                return MediaAnalysis(
                    rawUrl = rawUrl,
                    resolvedUrl = resolvedUrl,
                    directMediaUrl = mp4,
                    platform = SocialPlatform.REDDIT,
                    contentTypeBadge = detected.contentTypeBadge,
                    title = title,
                    uploader = "Reddit",
                    durationSeconds = 0L,
                    thumbnailUrl = extractMeta(doc, "og:image"),
                    videoOptions = listOf(
                        VideoQualityOption(
                            id = "reddit_best",
                            label = "Best Quality",
                            badge = "720p",
                            height = 720,
                            fps = null,
                            estimatedBytes = null,
                            selector = "best",
                            directUrl = mp4
                        )
                    ),
                    audioOptions = AudioCodecOption.entries
                )
            }
        }
        return null
    }

    private fun extractGenericFast(
        rawUrl: String,
        resolvedUrl: String,
        detected: DetectedLink
    ): MediaAnalysis? {
        val res = HttpClientProvider.getText(resolvedUrl, userAgent = HttpClientProvider.CHROME_UA)
        val html = res.body ?: return null
        val canonical = UrlResolver.extractCanonicalVideoUrl(html, detected.platform) ?: res.finalUrl
        return buildDirectAnalysisFromHtml(html, rawUrl, canonical, detected.platform, detected.contentTypeBadge)
    }

    internal fun parseSnapchatHtml(
        html: String,
        rawUrl: String,
        resolvedUrl: String,
        detected: DetectedLink
    ): MediaAnalysis? {
        val doc = Jsoup.parse(html, resolvedUrl)
        val targetIds = extractSnapchatIds(rawUrl, resolvedUrl)
        val videoObjects = extractJsonLdVideoObjects(doc)

        val chosen = if (videoObjects.isNotEmpty()) {
            videoObjects.firstOrNull { vo ->
                targetIds.any { id ->
                    vo.pageUrl?.contains(id) == true || vo.contentUrl.contains(id)
                }
            } ?: videoObjects.firstOrNull { isValidMediaUrl(it.contentUrl) }
        } else null

        if (chosen != null && isValidMediaUrl(chosen.contentUrl)) {
            val height = chosen.height.takeIf { it in 144..4320 } ?: 720
            val qualityBadge = when {
                height >= 1080 -> "1080p"
                height >= 720 -> "720p"
                else -> "${height}p"
            }
            val title = chosen.title
                ?.takeUnless {
                    it.equals("Snapchat", ignoreCase = true) ||
                        (it.startsWith("Spotlight", ignoreCase = true) && chosen.description != null)
                }
                ?: chosen.description?.take(96)
                ?: doc.selectFirst("meta[property=og:title]")?.attr("content")?.trim()
                ?: "Snapchat ${detected.contentTypeBadge}"

            val cleanTitle = cleanTitleText(title, SocialPlatform.SNAPCHAT, detected.contentTypeBadge)
            val option = VideoQualityOption(
                id = "snap_best",
                label = "Original Quality",
                badge = qualityBadge,
                height = height,
                fps = null,
                estimatedBytes = null,
                selector = "best",
                directUrl = chosen.contentUrl
            )
            val thumb = chosen.thumbnailUrl?.takeIf { it.startsWith("http") }
                ?: extractMeta(doc, "og:image")

            return MediaAnalysis(
                rawUrl = rawUrl,
                resolvedUrl = chosen.pageUrl?.takeIf { it.startsWith("http") } ?: resolvedUrl,
                directMediaUrl = chosen.contentUrl,
                platform = SocialPlatform.SNAPCHAT,
                contentTypeBadge = detected.contentTypeBadge,
                title = cleanTitle,
                uploader = chosen.uploader?.takeIf { it.isNotBlank() } ?: "Snapchat",
                durationSeconds = chosen.durationSeconds,
                thumbnailUrl = thumb,
                videoOptions = listOf(option),
                audioOptions = AudioCodecOption.entries
            )
        }

        val scCdnVideo = firstValidUrlFromPatterns(
            html,
            listOf(
                Regex(""""contentUrl"\s*:\s*"(https?:\\?/\\?/(?:bolt-gcdn|cf-st|s)\.sc-cdn\.net[^"]+)""""),
                Regex(""""mediaUrl"\s*:\s*"(https?:\\?/\\?/(?:bolt-gcdn|cf-st|s)\.sc-cdn\.net[^"]+)""""),
                Regex("""(https?://(?:bolt-gcdn|cf-st)\.sc-cdn\.net/[^"'\s\\<>]+\.27\.[^"'\s\\<>]+)"""),
                Regex("""(https?://(?:bolt-gcdn|cf-st)\.sc-cdn\.net/[^"'\s\\<>]+\.mp4[^"'\s\\<>]*)""")
            )
        )
        if (scCdnVideo != null && !isLikelyImageUrl(scCdnVideo)) {
            val title = cleanTitleText(
                extractMeta(doc, "og:title") ?: doc.title(),
                SocialPlatform.SNAPCHAT,
                detected.contentTypeBadge
            )
            return MediaAnalysis(
                rawUrl = rawUrl,
                resolvedUrl = resolvedUrl,
                directMediaUrl = scCdnVideo,
                platform = SocialPlatform.SNAPCHAT,
                contentTypeBadge = detected.contentTypeBadge,
                title = title,
                uploader = "Snapchat",
                durationSeconds = 0L,
                thumbnailUrl = extractMeta(doc, "og:image"),
                videoOptions = listOf(
                    VideoQualityOption(
                        id = "snap_hd",
                        label = "Original Quality",
                        badge = "MP4",
                        height = 720,
                        fps = null,
                        estimatedBytes = null,
                        selector = "best",
                        directUrl = scCdnVideo
                    )
                ),
                audioOptions = AudioCodecOption.entries
            )
        }

        return buildDirectAnalysisFromHtml(html, rawUrl, resolvedUrl, SocialPlatform.SNAPCHAT, detected.contentTypeBadge)
    }

    internal fun parseTikTokHtml(
        html: String,
        rawUrl: String,
        resolvedUrl: String,
        detected: DetectedLink
    ): MediaAnalysis? {
        val doc = Jsoup.parse(html, resolvedUrl)
        val rehydrationScript = doc.selectFirst("script#__UNIVERSAL_DATA_FOR_REHYDRATION__")?.data()
            ?: return null

        return runCatching {
            val root = JsonParser.parseString(rehydrationScript).asJsonObject
            val defaultScope = root.getAsJsonObject("__DEFAULT_SCOPE__") ?: return@runCatching null
            val videoDetail = defaultScope.getAsJsonObject("webapp.video-detail") ?: return@runCatching null
            val itemStruct = videoDetail.getAsJsonObject("itemInfo")?.getAsJsonObject("itemStruct")
                ?: return@runCatching null

            val videoObj = itemStruct.getAsJsonObject("video") ?: return@runCatching null
            val playAddr = videoObj.get("playAddr")?.asString?.takeIf { it.startsWith("http") }
                ?: videoObj.get("downloadAddr")?.asString?.takeIf { it.startsWith("http") }
                ?: return@runCatching null

            val durationSec = videoObj.get("duration")?.asLong ?: 0L
            val height = videoObj.get("height")?.asInt ?: 1080
            val title = itemStruct.get("desc")?.asString
                ?.takeIf { it.isNotBlank() }
                ?.take(120)
                ?: "TikTok Video"
            val author = itemStruct.getAsJsonObject("author")?.get("nickname")?.asString
                ?.takeIf { it.isNotBlank() } ?: "TikTok"
            val cover = videoObj.get("cover")?.asString?.takeIf { it.startsWith("http") }
                ?: videoObj.get("originCover")?.asString?.takeIf { it.startsWith("http") }
            val musicUrl = itemStruct.getAsJsonObject("music")?.get("playUrl")?.asString
                ?.takeIf { it.startsWith("http") }

            MediaAnalysis(
                rawUrl = rawUrl,
                resolvedUrl = resolvedUrl,
                directMediaUrl = playAddr,
                directAudioUrl = musicUrl,
                platform = SocialPlatform.TIKTOK,
                contentTypeBadge = detected.contentTypeBadge,
                title = title,
                uploader = author,
                durationSeconds = durationSec,
                thumbnailUrl = cover,
                videoOptions = listOf(
                    VideoQualityOption(
                        id = "tt_best",
                        label = "HD Quality",
                        badge = "${height}p",
                        height = height,
                        fps = null,
                        estimatedBytes = null,
                        selector = "best",
                        directUrl = playAddr
                    )
                ),
                audioOptions = AudioCodecOption.entries
            )
        }.getOrNull()
    }

    internal fun parseTikWmResponse(
        jsonText: String,
        rawUrl: String,
        resolvedUrl: String,
        detected: DetectedLink
    ): MediaAnalysis? {
        return runCatching {
            val root = JsonParser.parseString(jsonText).asJsonObject
            if (root.get("code")?.asInt != 0) return@runCatching null
            val data = root.getAsJsonObject("data") ?: return@runCatching null

            val hdPlay = data.get("hdplay")?.asString?.takeIf { it.startsWith("http") }
            val play = data.get("play")?.asString?.takeIf { it.startsWith("http") }
            val primary = hdPlay ?: play ?: return@runCatching null

            val hdSize = data.get("hd_size")?.asLong?.takeIf { it > 0L }
            val stdSize = data.get("size")?.asLong?.takeIf { it > 0L }
            val duration = data.get("duration")?.asLong?.coerceAtLeast(0L) ?: 0L
            val title = data.get("title")?.asString?.trim()?.takeIf { it.isNotBlank() }?.take(120)
                ?: "TikTok Video"
            val author = data.getAsJsonObject("author")?.get("nickname")?.asString
                ?.trim()?.takeIf { it.isNotBlank() } ?: "TikTok"
            val cover = data.get("cover")?.asString?.takeIf { it.startsWith("http") }
                ?: data.get("origin_cover")?.asString?.takeIf { it.startsWith("http") }
            val musicUrl = data.get("music")?.asString?.takeIf { it.startsWith("http") }

            val options = buildList {
                if (hdPlay != null) {
                    add(
                        VideoQualityOption(
                            id = "tt_hd",
                            label = "Full HD (No Watermark)",
                            badge = "HD",
                            height = 1080,
                            fps = null,
                            estimatedBytes = hdSize ?: stdSize,
                            selector = "best",
                            directUrl = hdPlay
                        )
                    )
                }
                if (play != null && play != hdPlay) {
                    add(
                        VideoQualityOption(
                            id = "tt_sd",
                            label = if (hdPlay != null) "Standard (No Watermark)" else "Best Quality",
                            badge = "MP4",
                            height = 720,
                            fps = null,
                            estimatedBytes = stdSize,
                            selector = "best",
                            directUrl = play
                        )
                    )
                }
            }

            MediaAnalysis(
                rawUrl = rawUrl,
                resolvedUrl = resolvedUrl,
                directMediaUrl = primary,
                directAudioUrl = musicUrl,
                platform = SocialPlatform.TIKTOK,
                contentTypeBadge = detected.contentTypeBadge,
                title = title,
                uploader = author,
                durationSeconds = duration,
                thumbnailUrl = cover,
                videoOptions = options,
                audioOptions = AudioCodecOption.entries
            )
        }.getOrNull()
    }

    internal fun parseFxTwitterJson(
        jsonText: String,
        rawUrl: String,
        resolvedUrl: String,
        detected: DetectedLink
    ): MediaAnalysis? {
        return runCatching {
            val root = JsonParser.parseString(jsonText).asJsonObject
            if (root.get("code")?.asInt != 200) return@runCatching null
            val tweet = root.getAsJsonObject("tweet") ?: return@runCatching null
            val mediaObj = tweet.getAsJsonObject("media") ?: return@runCatching null
            val mediaArray = mediaObj.getAsJsonArray("videos") ?: mediaObj.getAsJsonArray("all") ?: return@runCatching null
            val firstVideo = mediaArray.firstOrNull { el ->
                el.isJsonObject && el.asJsonObject.get("type")?.asString in listOf("video", "gif", null)
            }?.asJsonObject ?: return@runCatching null

            val mp4Variants = mutableListOf<Triple<Int, Long, String>>()
            firstVideo.getAsJsonArray("variants")?.forEach { vEl ->
                val v = vEl.asJsonObject
                val vUrl = v.get("url")?.asString ?: return@forEach
                val ctype = v.get("content_type")?.asString.orEmpty()
                if ("mp4" in ctype || ".mp4" in vUrl) {
                    val height = extractResolutionHeightFromUrl(vUrl) ?: (firstVideo.get("height")?.asInt ?: 720)
                    val bitrate = v.get("bitrate")?.asLong ?: 0L
                    mp4Variants += Triple(height, bitrate, vUrl)
                }
            }

            if (mp4Variants.isEmpty()) {
                val topUrl = firstVideo.get("url")?.asString?.takeIf { it.startsWith("http") } ?: return@runCatching null
                val h = firstVideo.get("height")?.asInt ?: 720
                mp4Variants += Triple(h, 0L, topUrl)
            }

            val deduped = mp4Variants
                .sortedWith(compareByDescending<Triple<Int, Long, String>> { it.first }.thenByDescending { it.second })
                .distinctBy { it.first }

            val durationSec = firstVideo.get("duration")?.asDouble?.toLong()?.coerceAtLeast(0L) ?: 0L
            val options = deduped.mapIndexed { idx, (height, bitrate, url) ->
                val estBytes = if (bitrate > 0L && durationSec > 0L) ((bitrate / 8.0) * durationSec).toLong() else null
                VideoQualityOption(
                    id = if (idx == 0) "best" else "x_$height",
                    label = if (idx == 0) "Best Quality · ${height}p" else "${height}p MP4",
                    badge = "${height}p",
                    height = height,
                    fps = null,
                    estimatedBytes = estBytes,
                    selector = "best",
                    directUrl = url
                )
            }

            val authorName = tweet.getAsJsonObject("author")?.get("name")?.asString?.takeIf { it.isNotBlank() } ?: "X"
            val titleText = tweet.get("text")?.asString?.trim()?.takeIf { it.isNotBlank() }?.take(120) ?: "X Video"
            val thumb = firstVideo.get("thumbnail_url")?.asString?.takeIf { it.startsWith("http") }

            MediaAnalysis(
                rawUrl = rawUrl,
                resolvedUrl = tweet.get("url")?.asString ?: resolvedUrl,
                directMediaUrl = options.first().directUrl,
                platform = SocialPlatform.X_TWITTER,
                contentTypeBadge = detected.contentTypeBadge,
                title = titleText,
                uploader = authorName,
                durationSeconds = durationSec,
                thumbnailUrl = thumb,
                videoOptions = options,
                audioOptions = AudioCodecOption.entries
            )
        }.getOrNull()
    }

    internal fun parseVxTwitterJson(
        jsonText: String,
        rawUrl: String,
        resolvedUrl: String,
        detected: DetectedLink
    ): MediaAnalysis? {
        return runCatching {
            val root = JsonParser.parseString(jsonText).asJsonObject
            val mediaArr = root.getAsJsonArray("media_extended") ?: return@runCatching null
            val vid = mediaArr.firstOrNull { el ->
                el.isJsonObject && el.asJsonObject.get("type")?.asString in listOf("video", "gif")
            }?.asJsonObject ?: return@runCatching null

            val url = vid.get("url")?.asString?.takeIf { it.startsWith("http") } ?: return@runCatching null
            val height = extractResolutionHeightFromUrl(url)
                ?: vid.getAsJsonObject("size")?.get("height")?.asInt
                ?: 720
            val durationSec = vid.get("duration_millis")?.asLong?.div(1000L)?.coerceAtLeast(0L) ?: 0L
            val title = root.get("text")?.asString?.trim()?.takeIf { it.isNotBlank() }?.take(120) ?: "X Video"
            val author = root.get("user_name")?.asString?.takeIf { it.isNotBlank() } ?: "X"
            val thumb = vid.get("thumbnail_url")?.asString?.takeIf { it.startsWith("http") }

            MediaAnalysis(
                rawUrl = rawUrl,
                resolvedUrl = root.get("tweetURL")?.asString ?: resolvedUrl,
                directMediaUrl = url,
                platform = SocialPlatform.X_TWITTER,
                contentTypeBadge = detected.contentTypeBadge,
                title = title,
                uploader = author,
                durationSeconds = durationSec,
                thumbnailUrl = thumb,
                videoOptions = listOf(
                    VideoQualityOption(
                        id = "best",
                        label = "Best Quality · ${height}p",
                        badge = "${height}p",
                        height = height,
                        fps = null,
                        estimatedBytes = null,
                        selector = "best",
                        directUrl = url
                    )
                ),
                audioOptions = AudioCodecOption.entries
            )
        }.getOrNull()
    }

    fun buildDirectAnalysisFromHtml(
        html: String,
        rawUrl: String,
        resolvedUrl: String,
        platform: SocialPlatform,
        contentTypeBadge: String
    ): MediaAnalysis? {
        val doc = Jsoup.parse(html, resolvedUrl)

        val videoObjects = extractJsonLdVideoObjects(doc)
        val ldVideo = videoObjects.firstOrNull { isValidMediaUrl(it.contentUrl) && !isStreamManifestUrl(it.contentUrl) }

        val hdUrl = firstValidUrlFromPatterns(
            html,
            listOf(
                Regex(""""browser_native_hd_url"\s*:\s*"(https?:\\?/\\?/[^"]+)""""),
                Regex(""""playable_url_quality_hd"\s*:\s*"(https?:\\?/\\?/[^"]+)""""),
                Regex(""""hd_src_no_ratelimit"\s*:\s*"(https?:\\?/\\?/[^"]+)""""),
                Regex(""""hd_src"\s*:\s*"(https?:\\?/\\?/[^"]+)""""),
                Regex(""""video_url"\s*:\s*"(https?:\\?/\\?/[^"]+)"""")
            )
        ) ?: ldVideo?.contentUrl

        val sdUrl = firstValidUrlFromPatterns(
            html,
            listOf(
                Regex(""""browser_native_sd_url"\s*:\s*"(https?:\\?/\\?/[^"]+)""""),
                Regex(""""playable_url"\s*:\s*"(https?:\\?/\\?/[^"]+)""""),
                Regex(""""sd_src"\s*:\s*"(https?:\\?/\\?/[^"]+)""""),
                Regex(""""video_versions"\s*:\s*\[\s*\{[^}]*"url"\s*:\s*"(https?:\\?/\\?/[^"]+)""""),
                Regex(""""contentUrl"\s*:\s*"(https?:\\?/\\?/[^"]+)"""")
            )
        ) ?: extractVideoElementUrl(doc)

        val ogVideo = extractMeta(doc, "og:video:secure_url")
            ?: extractMeta(doc, "og:video")
            ?: extractMeta(doc, "og:video:url")
            ?: extractMeta(doc, "twitter:player:stream")
        val cleanOgVideo = cleanExtractedUrl(ogVideo)?.takeIf { isPlayableVideoUrl(it) }

        val filteredHd = hdUrl?.takeUnless { isLikelyImageUrl(it) || isStreamManifestUrl(it) }
        val filteredSd = sdUrl?.takeUnless { isLikelyImageUrl(it) || isStreamManifestUrl(it) }
        val filteredOg = cleanOgVideo?.takeUnless { isLikelyImageUrl(it) || isStreamManifestUrl(it) }

        val primaryUrl = filteredHd ?: filteredSd ?: filteredOg ?: return null

        val qualityOptions = buildList {
            if (filteredHd != null) {
                val h = ldVideo?.height?.takeIf { it in 144..4320 } ?: 1080
                add(
                    VideoQualityOption(
                        id = "direct_hd",
                        label = "HD Quality",
                        badge = "HD",
                        height = h,
                        fps = null,
                        estimatedBytes = null,
                        selector = "best",
                        directUrl = filteredHd
                    )
                )
            }
            if (filteredSd != null && filteredSd != filteredHd) {
                add(
                    VideoQualityOption(
                        id = "direct_sd",
                        label = if (filteredHd != null) "Standard Quality" else "Best Quality",
                        badge = if (filteredHd != null) "SD" else "MP4",
                        height = 720,
                        fps = null,
                        estimatedBytes = null,
                        selector = "best",
                        directUrl = filteredSd
                    )
                )
            }
            if (isEmpty() && filteredOg != null) {
                add(
                    VideoQualityOption(
                        id = "direct_og",
                        label = "Best Quality",
                        badge = "MP4",
                        height = 720,
                        fps = null,
                        estimatedBytes = null,
                        selector = "best",
                        directUrl = filteredOg
                    )
                )
            }
        }

        val rawTitle = ldVideo?.title
            ?: extractMeta(doc, "og:title")
            ?: extractMeta(doc, "twitter:title")
            ?: doc.title()
        val cleanTitle = cleanTitleText(rawTitle, platform, contentTypeBadge)

        val thumb = firstValidUrlFromPatterns(
            html,
            listOf(
                Regex(""""preferred_thumbnail"\s*:\s*\{\s*"image"\s*:\s*\{\s*"uri"\s*:\s*"(https?:\\?/\\?/[^"]+)"""")
            )
        ) ?: ldVideo?.thumbnailUrl
            ?: cleanExtractedUrl(extractMeta(doc, "og:image"))
            ?: cleanExtractedUrl(extractMeta(doc, "twitter:image"))

        val durationMs = Regex(""""playable_duration_in_ms"\s*:\s*(\d+)""")
            .find(html)?.groupValues?.getOrNull(1)?.toLongOrNull()
        val durationSec = durationMs?.div(1000L)
            ?: ldVideo?.durationSeconds
            ?: 0L

        return MediaAnalysis(
            rawUrl = rawUrl,
            resolvedUrl = resolvedUrl,
            directMediaUrl = primaryUrl,
            platform = platform,
            contentTypeBadge = contentTypeBadge,
            title = cleanTitle,
            uploader = ldVideo?.uploader?.takeIf { it.isNotBlank() } ?: platform.displayName,
            durationSeconds = durationSec.coerceAtLeast(0L),
            thumbnailUrl = thumb?.takeIf { it.startsWith("http", ignoreCase = true) },
            videoOptions = qualityOptions,
            audioOptions = AudioCodecOption.entries
        )
    }

    internal fun extractJsonLdVideoObjects(doc: Document): List<VideoObjectMeta> {
        val result = mutableListOf<VideoObjectMeta>()
        for (script in doc.select("script[type=application/ld+json]")) {
            val raw = script.data().trim()
            if (raw.isEmpty()) continue
            runCatching {
                val parsed = JsonParser.parseString(raw)
                collectVideoObjects(parsed, result)
            }
        }
        return result
    }

    private fun collectVideoObjects(el: JsonElement, out: MutableList<VideoObjectMeta>) {
        if (el.isJsonArray) {
            el.asJsonArray.forEach { collectVideoObjects(it, out) }
            return
        }
        if (!el.isJsonObject) return
        val obj = el.asJsonObject
        val typeStr = obj.get("@type")?.asString.orEmpty()
        if (typeStr.equals("VideoObject", ignoreCase = true)) {
            val contentUrl = obj.get("contentUrl")?.asString?.trim()
                ?: obj.get("url")?.asString?.trim().orEmpty()
            if (contentUrl.startsWith("http")) {
                val creatorObj = obj.get("creator")?.takeIf { it.isJsonObject }?.asJsonObject
                val uploader = creatorObj?.get("name")?.asString
                    ?: creatorObj?.get("alternateName")?.asString
                val pageUrl = obj.get("mainEntityOfPage")?.takeIf { it.isJsonObject }
                    ?.asJsonObject?.get("@id")?.asString
                    ?: obj.get("url")?.asString
                out += VideoObjectMeta(
                    contentUrl = contentUrl,
                    title = obj.get("name")?.asString ?: obj.get("headline")?.asString,
                    description = obj.get("description")?.asString,
                    thumbnailUrl = obj.get("thumbnailUrl")?.asString,
                    uploader = uploader,
                    durationSeconds = parseIsoDurationSeconds(obj.get("duration")?.asString),
                    width = obj.get("width")?.asInt ?: 0,
                    height = obj.get("height")?.asInt ?: 0,
                    pageUrl = pageUrl
                )
            }
        }
        obj.get("@graph")?.let { collectVideoObjects(it, out) }
    }

    fun parseIsoDurationSeconds(iso: String?): Long {
        if (iso.isNullOrBlank()) return 0L
        val m = isoDurationRegex.matchEntire(iso.trim()) ?: return 0L
        val hours = m.groupValues[1].replace(',', '.').toDoubleOrNull() ?: 0.0
        val mins = m.groupValues[2].replace(',', '.').toDoubleOrNull() ?: 0.0
        val secs = m.groupValues[3].replace(',', '.').toDoubleOrNull() ?: 0.0
        return kotlin.math.round(hours * 3600.0 + mins * 60.0 + secs).toLong().coerceAtLeast(0L)
    }

    private fun hasSnapchatVideoMarkup(html: String): Boolean {
        return "\"@type\":\"VideoObject\"" in html ||
            "\"@type\": \"VideoObject\"" in html ||
            ("sc-cdn.net" in html && ("contentUrl" in html || "__next_f" in html || "__NEXT_DATA__" in html))
    }

    private fun extractSnapchatIds(rawUrl: String, resolvedUrl: String): List<String> {
        val pat = Regex("""(?:spotlight|/s)/([A-Za-z0-9_-]{6,})""", RegexOption.IGNORE_CASE)
        return listOfNotNull(
            pat.find(resolvedUrl)?.groupValues?.getOrNull(1),
            pat.find(rawUrl)?.groupValues?.getOrNull(1)
        ).distinct()
    }

    private fun extractVideoElementUrl(doc: Document): String? {
        val vSrc = doc.selectFirst("video[src]")?.attr("abs:src")
            ?.ifBlank { doc.selectFirst("video[src]")?.attr("src").orEmpty() }
        if (!vSrc.isNullOrBlank() && vSrc.startsWith("http")) return vSrc
        val sSrc = doc.selectFirst("video source[src]")?.attr("abs:src")
            ?.ifBlank { doc.selectFirst("video source[src]")?.attr("src").orEmpty() }
        return sSrc?.takeIf { it.startsWith("http") }
    }

    private fun extractMeta(doc: Document, key: String): String? {
        return doc.selectFirst("meta[property='$key']")?.attr("content")?.trim()?.takeIf { it.isNotEmpty() }
            ?: doc.selectFirst("meta[name='$key']")?.attr("content")?.trim()?.takeIf { it.isNotEmpty() }
    }

    private fun buildInstagramEmbedUrl(url: String): String? {
        val m = Regex("""instagram\.com/(reel|reels|p|tv)/([A-Za-z0-9_-]+)""", RegexOption.IGNORE_CASE)
            .find(url) ?: return null
        val kind = if (m.groupValues[1].startsWith("reel", true)) "reel" else m.groupValues[1].lowercase(Locale.US)
        val code = m.groupValues[2]
        return "https://www.instagram.com/$kind/$code/embed/captioned/"
    }

    private fun extractResolutionHeightFromUrl(url: String): Int? {
        val m = Regex("""/(\d{3,4})x(\d{3,4})/""").find(url) ?: return null
        val w = m.groupValues[1].toIntOrNull() ?: return null
        val h = m.groupValues[2].toIntOrNull() ?: return null
        return minOf(w, h)
    }

    private fun cleanTitleText(raw: String?, platform: SocialPlatform, badge: String): String {
        val cleaned = raw
            ?.let(::decodeHtmlEntities)
            ?.trim()
            ?.takeIf {
                it.isNotBlank() &&
                    !it.equals(platform.displayName, ignoreCase = true) &&
                    !it.equals("Facebook", ignoreCase = true) &&
                    !it.equals("Instagram", ignoreCase = true) &&
                    !it.equals("Snapchat", ignoreCase = true) &&
                    !it.contains("Log in or sign up", ignoreCase = true)
            }
            ?: "${platform.displayName} $badge"
        return cleaned.take(120)
    }

    private fun isValidMediaUrl(url: String): Boolean {
        val lower = url.lowercase(Locale.US)
        return (lower.startsWith("https://") || lower.startsWith("http://")) && !isLikelyImageUrl(lower)
    }

    private fun isLikelyImageUrl(url: String): Boolean {
        val pathOnly = url.substringBefore('?').lowercase(Locale.US)
        return pathOnly.endsWith(".jpg") || pathOnly.endsWith(".jpeg") ||
            pathOnly.endsWith(".png") || pathOnly.endsWith(".webp") ||
            "/preview/" in pathOnly || ".256." in pathOnly
    }

    internal fun isStreamManifestUrl(url: String): Boolean {
        val pathOnly = url.substringBefore('?').lowercase(Locale.US)
        return pathOnly.endsWith(".m3u8") || pathOnly.endsWith(".mpd") || ".m3u8" in pathOnly || ".mpd" in pathOnly
    }

    private fun isPlayableVideoUrl(url: String): Boolean {
        val lower = url.lowercase(Locale.US)
        return ".mp4" in lower || ".m4v" in lower || ".mov" in lower ||
            "video" in lower || "fbcdn" in lower || "cdninstagram" in lower ||
            "sc-cdn.net" in lower || "twimg.com" in lower || "tiktokcdn" in lower || "pinimg.com" in lower
    }

    private fun firstValidUrlFromPatterns(html: String, patterns: List<Regex>): String? {
        for (regex in patterns) {
            val raw = regex.find(html)?.groupValues?.getOrNull(1) ?: continue
            val clean = cleanExtractedUrl(raw) ?: continue
            if (clean.startsWith("http")) return clean
        }
        return null
    }

    internal fun cleanExtractedUrl(raw: String?): String? {
        if (raw.isNullOrBlank()) return null
        val unescaped = raw
            .replace("\\u0026", "&")
            .replace("\\u002F", "/")
            .replace("\\/", "/")
            .let(::decodeHtmlEntities)
            .trim()
        return unescaped.takeIf { it.startsWith("https://") || it.startsWith("http://") }
    }

    internal fun decodeHtmlEntities(s: String): String {
        return s
            .replace("&amp;", "&")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace("&#x27;", "'")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
    }
}
