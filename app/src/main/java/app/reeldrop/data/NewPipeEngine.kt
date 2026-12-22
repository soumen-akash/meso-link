package app.reeldrop.data

import app.reeldrop.domain.model.AudioCodecOption
import app.reeldrop.domain.model.MediaAnalysis
import app.reeldrop.domain.model.SocialPlatform
import app.reeldrop.domain.model.VideoQualityOption
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Headers
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.RequestBody.Companion.toRequestBody
import org.schabi.newpipe.extractor.MediaFormat as NewPipeMediaFormat
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.downloader.Request
import org.schabi.newpipe.extractor.downloader.Response
import org.schabi.newpipe.extractor.stream.AudioStream
import org.schabi.newpipe.extractor.stream.DeliveryMethod
import org.schabi.newpipe.extractor.stream.StreamInfo
import org.schabi.newpipe.extractor.stream.StreamType
import org.schabi.newpipe.extractor.stream.VideoStream

private class OkHttpNewPipeDownloader : Downloader() {

    override fun execute(request: Request): Response {
        val method = request.httpMethod().uppercase()
        val data = request.dataToSend()

        val headersBuilder = Headers.Builder()
        var hasUserAgent = false
        var contentType: String? = null
        request.headers().forEach { (key, values) ->
            if (key.equals("User-Agent", ignoreCase = true)) hasUserAgent = true
            if (key.equals("Content-Type", ignoreCase = true)) contentType = values.firstOrNull()
            values.forEach { value -> headersBuilder.add(key, value) }
        }
        if (!hasUserAgent) {
            headersBuilder.add("User-Agent", HttpClientProvider.CHROME_UA)
        }

        val body = when (method) {
            "POST", "PUT", "PATCH" -> {
                val mediaType = contentType?.toMediaTypeOrNull()
                (data ?: ByteArray(0)).toRequestBody(mediaType)
            }
            else -> null
        }

        val okReq = okhttp3.Request.Builder()
            .url(request.url())
            .headers(headersBuilder.build())
            .method(method, body)
            .build()

        HttpClientProvider.fastMetadataClient.newCall(okReq).execute().use { resp ->
            val responseBody = resp.body?.string().orEmpty()
            return Response(
                resp.code,
                resp.message,
                resp.headers.toMultimap(),
                responseBody,
                resp.request.url.toString()
            )
        }
    }
}

object NewPipeEngine {

    @Volatile
    private var initialized = false

    fun warmUp() {
        runCatching { ensureInit() }
    }

    private fun ensureInit() {
        if (initialized) return
        synchronized(this) {
            if (!initialized) {
                NewPipe.init(OkHttpNewPipeDownloader())
                initialized = true
            }
        }
    }

    fun supportsUrl(url: String, platform: SocialPlatform): Boolean {
        if (platform == SocialPlatform.YOUTUBE || platform == SocialPlatform.SOUNDCLOUD) return true
        if (platform != SocialPlatform.WEB) return false
        val host = runCatching { java.net.URI(url).host?.lowercase(java.util.Locale.US) }.getOrNull().orEmpty()
        return "bandcamp.com" in host || "media.ccc.de" in host || "peertube" in host || "framatube.org" in host
    }

    suspend fun analyze(url: String, detected: DetectedLink): MediaAnalysis? = withContext(Dispatchers.IO) {
        if (!supportsUrl(url, detected.platform)) return@withContext null
        runCatching {
            ensureInit()
            val info = StreamInfo.getInfo(url)
            if (info.streamType == StreamType.LIVE_STREAM || info.streamType == StreamType.AUDIO_LIVE_STREAM) {
                return@withContext null
            }

            val durationSec = info.duration.coerceAtLeast(0L)
            val audioStreams = info.audioStreams
                .orEmpty()
                .filter { it.isUrl && it.content.startsWith("http") && it.deliveryMethod == DeliveryMethod.PROGRESSIVE_HTTP }

            val bestM4aAudio = audioStreams
                .filter { it.format == NewPipeMediaFormat.M4A }
                .maxByOrNull { it.averageBitrate.coerceAtLeast(it.bitrate) }
            val bestAnyAudio = bestM4aAudio
                ?: audioStreams.maxByOrNull { it.averageBitrate.coerceAtLeast(it.bitrate) }

            val muxedStreams = info.videoStreams
                .orEmpty()
                .filter { it.isUrl && it.content.startsWith("http") && it.deliveryMethod == DeliveryMethod.PROGRESSIVE_HTTP }
            val videoOnlyStreams = info.videoOnlyStreams
                .orEmpty()
                .filter { it.isUrl && it.content.startsWith("http") && it.deliveryMethod == DeliveryMethod.PROGRESSIVE_HTTP }

            val qualityOptions = buildQualityOptions(muxedStreams, videoOnlyStreams, bestAnyAudio, durationSec)
            if (qualityOptions.isEmpty() && bestAnyAudio == null) {
                return@withContext null
            }

            val thumbUrl = info.thumbnails
                .orEmpty()
                .maxByOrNull { it.width.coerceAtLeast(1) * it.height.coerceAtLeast(1) }
                ?.url
                ?.takeIf { it.startsWith("http", ignoreCase = true) }

            val cleanTitle = info.name
                ?.trim()
                ?.takeIf { it.isNotBlank() }
                ?: "${detected.platform.displayName} ${detected.contentTypeBadge}"
            val cleanUploader = info.uploaderName
                ?.trim()
                ?.takeIf { it.isNotBlank() }
                ?: detected.platform.displayName

            MediaAnalysis(
                rawUrl = detected.normalizedUrl,
                resolvedUrl = info.url?.takeIf { it.startsWith("http") } ?: url,
                directMediaUrl = qualityOptions.firstOrNull()?.directUrl,
                directAudioUrl = bestAnyAudio?.content,
                platform = detected.platform,
                contentTypeBadge = detected.contentTypeBadge,
                title = cleanTitle.take(120),
                uploader = cleanUploader,
                durationSeconds = durationSec,
                thumbnailUrl = thumbUrl,
                videoOptions = qualityOptions.ifEmpty {
                    listOf(
                        VideoQualityOption(
                            id = "best",
                            label = "Best Quality",
                            badge = "Best",
                            height = 1080,
                            fps = null,
                            estimatedBytes = null,
                            selector = "bestvideo[vcodec^=avc1]+bestaudio[acodec^=mp4a]/best[ext=mp4]/best"
                        )
                    )
                },
                audioOptions = AudioCodecOption.entries
            )
        }.getOrNull()
    }

    private fun buildQualityOptions(
        muxed: List<VideoStream>,
        videoOnly: List<VideoStream>,
        bestAudio: AudioStream?,
        durationSeconds: Long
    ): List<VideoQualityOption> {
        val candidates = mutableListOf<Pair<VideoStream, AudioStream?>>()
        muxed.forEach { candidates += it to null }
        if (bestAudio != null) {
            videoOnly.forEach { candidates += it to bestAudio }
        }
        if (candidates.isEmpty()) return emptyList()

        val tierTargets = listOf(2160, 1440, 1080, 720, 480, 360, 240)
        val pickedByHeight = linkedMapOf<Int, VideoQualityOption>()

        for (targetH in tierTargets) {
            val match = candidates
                .filter { (vs, _) -> resolveHeight(vs) in (targetH - 110)..(targetH + 80) }
                .maxByOrNull { (vs, au) -> streamScore(vs, needsMux = au != null) }
                ?: continue

            val (vs, audio) = match
            val actualH = resolveHeight(vs).coerceAtLeast(targetH)
            val estBytes = estimateStreamBytes(vs, audio, durationSeconds)
            val label = when {
                targetH >= 2160 -> "4K Ultra HD · 2160p"
                targetH >= 1440 -> "2K · 1440p"
                targetH >= 1080 -> "Full HD · 1080p"
                targetH >= 720 -> "HD · 720p"
                targetH >= 480 -> "Standard · 480p"
                else -> "Small · ${actualH}p"
            }
            val badge = if (targetH >= 2160) "4K" else "${actualH}p"

            pickedByHeight[targetH] = VideoQualityOption(
                id = "np_$targetH",
                label = label,
                badge = badge,
                height = actualH,
                fps = vs.fps.takeIf { it > 0 },
                estimatedBytes = estBytes,
                selector = "bestvideo[height<=$actualH]+bestaudio/best[height<=$actualH]/best",
                directUrl = vs.content,
                directAudioUrl = audio?.content
            )
        }

        if (pickedByHeight.isEmpty()) {
            val top = candidates.maxByOrNull { (vs, au) -> streamScore(vs, au != null) } ?: return emptyList()
            val (vs, audio) = top
            val h = resolveHeight(vs).coerceAtLeast(360)
            pickedByHeight[h] = VideoQualityOption(
                id = "best",
                label = "Best Quality",
                badge = "${h}p",
                height = h,
                fps = vs.fps.takeIf { it > 0 },
                estimatedBytes = estimateStreamBytes(vs, audio, durationSeconds),
                selector = "bestvideo+bestaudio/best",
                directUrl = vs.content,
                directAudioUrl = audio?.content
            )
        }

        val ordered = pickedByHeight.values.sortedByDescending { it.height }
        val top = ordered.first()
        val bestOption = top.copy(
            id = "best",
            label = "Best Quality",
            badge = top.badge,
            selector = "bestvideo[vcodec^=avc1]+bestaudio[acodec^=mp4a]/bestvideo+bestaudio/best"
        )
        return listOf(bestOption) + ordered
    }

    private fun resolveHeight(stream: VideoStream): Int {
        if (stream.height > 0) return stream.height
        val resDigits = Regex("""(\d{3,4})p""").find(stream.getResolution().orEmpty())
            ?.groupValues?.getOrNull(1)?.toIntOrNull()
        return resDigits ?: 720
    }

    private fun streamScore(vs: VideoStream, needsMux: Boolean): Int {
        val h = resolveHeight(vs)
        val mp4Bonus = if (vs.format == NewPipeMediaFormat.MPEG_4) 60 else 0
        val h264Bonus = if (vs.codec?.contains("avc", ignoreCase = true) == true) 50 else 0
        val muxedBonus = if (!needsMux) 35 else 0
        val fpsBonus = vs.fps.coerceAtLeast(0).coerceAtMost(60)
        return h * 1000 + mp4Bonus + h264Bonus + muxedBonus + fpsBonus
    }

    private fun estimateStreamBytes(
        vs: VideoStream,
        audio: AudioStream?,
        durationSeconds: Long
    ): Long? {
        val vKnown = runCatching { vs.itagItem?.contentLength ?: -1L }.getOrDefault(-1L)
        val aKnown = runCatching { audio?.itagItem?.contentLength ?: -1L }.getOrDefault(-1L)
        if (vKnown > 0L && (audio == null || aKnown > 0L)) {
            return vKnown + if (aKnown > 0L) aKnown else 0L
        }
        if (durationSeconds <= 0L) return null
        val vBitrate = vs.bitrate.takeIf { it > 0 } ?: 0
        val aBitrate = audio?.let { it.bitrate.takeIf { b -> b > 0 } ?: (it.averageBitrate.takeIf { b -> b > 0 }?.times(1000) ?: 128_000) } ?: 0
        val totalBps = vBitrate + aBitrate
        return if (totalBps > 0) ((totalBps / 8.0) * durationSeconds).toLong() else null
    }
}
