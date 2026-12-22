package app.reeldrop.data

import android.content.Context
import android.media.MediaMetadataRetriever
import android.util.LruCache
import app.reeldrop.BuildConfig
import app.reeldrop.domain.model.AudioCodecOption
import app.reeldrop.domain.model.DownloadStatus
import app.reeldrop.domain.model.DownloadTask
import app.reeldrop.domain.model.EngineState
import app.reeldrop.domain.model.MediaAnalysis
import app.reeldrop.domain.model.MediaFormatters
import app.reeldrop.domain.model.MediaKind
import app.reeldrop.domain.model.MediaLibraryItem
import app.reeldrop.domain.model.SocialPlatform
import app.reeldrop.domain.model.VideoContainer
import app.reeldrop.domain.model.VideoQualityOption
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLException
import com.yausername.youtubedl_android.YoutubeDLRequest
import com.yausername.youtubedl_android.mapper.VideoFormat
import com.yausername.youtubedl_android.mapper.VideoInfo
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

class MediaAnalysisException(
    override val message: String
) : Exception(message)

data class DownloadProgressUpdate(
    val status: DownloadStatus,
    val progress: Float,
    val etaSeconds: Long,
    val speedText: String,
    val sizeText: String,
    val stageText: String
)

private data class CachedAnalysis(
    val analysis: MediaAnalysis,
    val timestampMillis: Long
)

class MediaEngine(private val context: Context) {

    private val engineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val initMutex = Mutex()
    private val analysisCache = LruCache<String, CachedAnalysis>(24)
    private val inFlightAnalyses = ConcurrentHashMap<String, Deferred<MediaAnalysis>>()

    private val _engineState = MutableStateFlow(EngineState.INITIALIZING)
    val engineState: StateFlow<EngineState> = _engineState.asStateFlow()

    private val _engineError = MutableStateFlow<String?>(null)
    val engineError: StateFlow<String?> = _engineError.asStateFlow()

    private val speedRegex = Regex("""at\s+([0-9.]+[KMGTP]?i?B/s)""", RegexOption.IGNORE_CASE)
    private val totalSizeRegex = Regex("""of\s+~?\s*([0-9.]+[KMGTP]?i?B)""", RegexOption.IGNORE_CASE)

    companion object {
        private const val BUNDLED_YTDLP_STAMP = "${BuildConfig.VERSION_CODE}_2026.12.12"
        private const val CACHE_TTL_MS = 5 * 60 * 1000L
        private const val AUTO_UPDATE_INTERVAL_MS = 48 * 60 * 60 * 1000L
    }

    suspend fun ensureInitialized(): Boolean {
        if (_engineState.value == EngineState.READY) return true
        return initMutex.withLock {
            if (_engineState.value == EngineState.READY) return@withLock true
            withContext(Dispatchers.IO) {
                try {
                    val appContext = context.applicationContext
                    _engineState.value = EngineState.INITIALIZING
                    _engineError.value = null
                    val baseDir = File(appContext.noBackupFilesDir, "youtubedl-android")
                    syncBundledYtDlpIfNeeded(appContext, baseDir)
                    initWithRecovery(
                        cleanupDirs = listOf(
                            File(baseDir, "packages/python"),
                            File(baseDir, "yt-dlp")
                        )
                    ) {
                        YoutubeDL.getInstance().init(appContext)
                    }
                    initWithRecovery(
                        cleanupDirs = listOf(File(baseDir, "packages/ffmpeg"))
                    ) {
                        FFmpeg.getInstance().init(appContext)
                    }
                    _engineState.value = EngineState.READY
                    true
                } catch (_: Throwable) {
                    _engineError.value = "Could not start the video downloader. Please reopen the app."
                    _engineState.value = EngineState.ERROR
                    false
                }
            }
        }
    }

    suspend fun maybeRefreshYtDlpQuietly() {
        withContext(Dispatchers.IO) {
            if (!ensureInitialized()) return@withContext
            val prefs = context.getSharedPreferences("reeldrop_engine_meta", Context.MODE_PRIVATE)
            val lastCheck = prefs.getLong("last_ytdlp_bg_check", 0L)
            val now = System.currentTimeMillis()
            if (now - lastCheck < AUTO_UPDATE_INTERVAL_MS) return@withContext
            prefs.edit().putLong("last_ytdlp_bg_check", now).apply()
            runCatching {
                YoutubeDL.getInstance().updateYoutubeDL(
                    context.applicationContext,
                    YoutubeDL.UpdateChannel.STABLE
                )
            }
        }
    }

    private fun syncBundledYtDlpIfNeeded(appContext: Context, baseDir: File) {
        runCatching {
            val stampFile = File(baseDir, ".bundled_ytdlp_ver")
            val currentStamp = if (stampFile.exists()) stampFile.readText().trim() else ""
            if (currentStamp != BUNDLED_YTDLP_STAMP) {
                val existingVer = YoutubeDL.getInstance().versionName(appContext).orEmpty()
                if (!existingVer.startsWith("2026.") && !existingVer.startsWith("2027.")) {
                    File(baseDir, "yt-dlp/yt-dlp").delete()
                }
                baseDir.mkdirs()
                stampFile.writeText(BUNDLED_YTDLP_STAMP)
            }
        }
    }

    private inline fun initWithRecovery(cleanupDirs: List<File>, block: () -> Unit) {
        try {
            block()
        } catch (_: Throwable) {
            cleanupDirs.forEach { dir -> runCatching { dir.deleteRecursively() } }
            block()
        }
    }

    suspend fun updateEngine(): Result<String> {
        ensureInitialized()
        return withContext(Dispatchers.IO) {
            runCatching {
                val status = YoutubeDL.getInstance().updateYoutubeDL(
                    context.applicationContext,
                    YoutubeDL.UpdateChannel.STABLE
                )
                when (status) {
                    YoutubeDL.UpdateStatus.DONE -> "Video source support updated"
                    YoutubeDL.UpdateStatus.ALREADY_UP_TO_DATE -> "Everything is already up to date"
                    else -> "Update check finished"
                }
            }
        }
    }

    suspend fun analyzeUrl(detected: DetectedLink): MediaAnalysis {
        val quickKey = UrlResolver.canonicalizeQuick(detected.normalizedUrl)
        analysisCache.get(quickKey)?.let { cached ->
            if (System.currentTimeMillis() - cached.timestampMillis < CACHE_TTL_MS) {
                return cached.analysis
            }
        }

        val deferred = inFlightAnalyses.computeIfAbsent(quickKey) {
            engineScope.async {
                try {
                    performAnalysis(detected, quickKey)
                } finally {
                    inFlightAnalyses.remove(quickKey)
                }
            }
        }
        return deferred.await()
    }

    private suspend fun performAnalysis(detected: DetectedLink, quickKey: String): MediaAnalysis {
        var resolvedUrl = quickKey
        var finalDetected = detected.copy(normalizedUrl = resolvedUrl)

        // Stage 1A: Fast native JVM extraction via NewPipeExtractor (YouTube, SoundCloud, PeerTube, Bandcamp)
        if (NewPipeEngine.supportsUrl(resolvedUrl, finalDetected.platform)) {
            val npResult = NewPipeEngine.analyze(resolvedUrl, finalDetected)
            if (npResult != null && npResult.videoOptions.isNotEmpty()) {
                return npResult.also {
                    analysisCache.put(quickKey, CachedAnalysis(it, System.currentTimeMillis()))
                }
            }
        }

        // Stage 1B: Concurrent native platform extractors (Snapchat, TikTok, X, Instagram, Threads, Facebook, Pinterest, Web)
        if (finalDetected.platform != SocialPlatform.YOUTUBE) {
            val resolution = UrlResolver.resolveAndTryDirect(detected)
            resolvedUrl = resolution.resolvedUrl
            finalDetected = PlatformDetector.detect(resolvedUrl) ?: finalDetected.copy(normalizedUrl = resolvedUrl)

            if (resolution.directAnalysis != null) {
                return resolution.directAnalysis.also {
                    analysisCache.put(quickKey, CachedAnalysis(it, System.currentTimeMillis()))
                }
            }
        }

        // Stage 2: Fast yt-dlp waterfall
        if (!ensureInitialized()) {
            throw MediaAnalysisException(_engineError.value ?: "Downloader is getting ready. Try again in a moment.")
        }

        var lastErrorMsg: String? = null

        val info1 = runCatching {
            val req = buildFastInfoRequest(resolvedUrl, finalDetected.platform, skipYoutubeHls = true, userAgentOverride = null)
            YoutubeDL.getInstance().getInfo(req)
        }.onFailure { lastErrorMsg = it.message }.getOrNull()

        if (info1 != null && !info1.formats.isNullOrEmpty()) {
            return mapVideoInfo(info1, detected.normalizedUrl, resolvedUrl, finalDetected).also {
                analysisCache.put(quickKey, CachedAnalysis(it, System.currentTimeMillis()))
            }
        }

        val shouldSkipRetry = isNetworkTimeoutError(lastErrorMsg) ||
            lastErrorMsg?.contains("unsupported url", ignoreCase = true) == true
        if (!shouldSkipRetry) {
            val fallbackUrl = if (resolvedUrl != detected.normalizedUrl) detected.normalizedUrl else resolvedUrl
            val fallbackUa = when (finalDetected.platform) {
                SocialPlatform.SNAPCHAT -> HttpClientProvider.WHATSAPP_UA
                SocialPlatform.YOUTUBE -> null
                else -> HttpClientProvider.CHROME_UA
            }
            val info2 = runCatching {
                val req = buildFastInfoRequest(
                    url = fallbackUrl,
                    platform = finalDetected.platform,
                    skipYoutubeHls = false,
                    userAgentOverride = fallbackUa
                )
                YoutubeDL.getInstance().getInfo(req)
            }.onFailure { lastErrorMsg = it.message }.getOrNull()

            if (info2 != null && (!info2.formats.isNullOrEmpty() || !info2.url.isNullOrBlank())) {
                return mapVideoInfo(info2, detected.normalizedUrl, resolvedUrl, finalDetected).also {
                    analysisCache.put(quickKey, CachedAnalysis(it, System.currentTimeMillis()))
                }
            }
        }

        throw MediaAnalysisException(friendlyErrorMessage(lastErrorMsg))
    }

    private fun buildFastInfoRequest(
        url: String,
        platform: SocialPlatform,
        skipYoutubeHls: Boolean,
        userAgentOverride: String?
    ): YoutubeDLRequest {
        return YoutubeDLRequest(url).apply {
            addOption("-4")
            addOption("--no-playlist")
            addOption("--no-warnings")
            addOption("--no-check-formats")
            addOption("--socket-timeout", "7")
            addOption("--retries", "0")
            addOption("--extractor-retries", "0")
            addOption("--geo-bypass")
            if (platform == SocialPlatform.YOUTUBE && skipYoutubeHls) {
                addOption("--extractor-args", "youtube:skip=hls,translated_subs")
            }
            if (!userAgentOverride.isNullOrBlank()) {
                addOption("--user-agent", userAgentOverride)
            }
        }
    }

    private fun mapVideoInfo(
        info: VideoInfo,
        rawUrl: String,
        resolvedUrl: String,
        detected: DetectedLink
    ): MediaAnalysis {
        val durationSec = info.duration.toLong().coerceAtLeast(0L)
        val formats = info.formats.orEmpty()
        val videoOptions = buildVideoQualityOptions(formats, durationSec)

        val cleanTitle = info.title
            ?.trim()
            ?.takeIf { it.isNotBlank() }
            ?: "${detected.platform.displayName} ${detected.contentTypeBadge}"

        val cleanUploader = info.uploader
            ?.trim()
            ?.takeIf { it.isNotBlank() }
            ?: detected.platform.displayName

        return MediaAnalysis(
            rawUrl = rawUrl,
            resolvedUrl = resolvedUrl,
            platform = detected.platform,
            contentTypeBadge = detected.contentTypeBadge,
            title = cleanTitle,
            uploader = cleanUploader,
            durationSeconds = durationSec,
            thumbnailUrl = info.thumbnail?.takeIf { it.startsWith("http", ignoreCase = true) },
            videoOptions = videoOptions,
            audioOptions = AudioCodecOption.entries,
            isLive = durationSec <= 0L && formats.any { it.ext == "m3u8" }
        )
    }

    private fun buildVideoQualityOptions(
        formats: List<VideoFormat>,
        durationSeconds: Long
    ): List<VideoQualityOption> {
        val bestAudioBytes = formats
            .filter { hasAudio(it) && !hasVideo(it) }
            .maxOfOrNull { estimateFormatBytes(it, durationSeconds) ?: 0L }
            ?.takeIf { it > 0L } ?: 0L

        val videoStreams = formats.filter { hasVideo(it) && it.height > 0 }
        val maxHeight = videoStreams.maxOfOrNull { it.height } ?: 1080
        val bestStream = videoStreams.maxByOrNull { streamCompatibilityScore(it) }

        val result = mutableListOf<VideoQualityOption>()
        result += VideoQualityOption(
            id = "best",
            label = "Best Quality",
            badge = if (videoStreams.isNotEmpty()) "${maxHeight}p" else "Best",
            height = maxHeight,
            fps = bestStream?.fps?.takeIf { it > 0 },
            estimatedBytes = estimateCombinedBytes(bestStream, bestAudioBytes, durationSeconds),
            selector = "bestvideo[vcodec^=avc1]+bestaudio[acodec^=mp4a]/bestvideo[ext=mp4]+bestaudio[ext=m4a]/best[ext=mp4]/bestvideo+bestaudio/best"
        )

        val tiers = listOf(
            2160 to ("4K Ultra HD · 2160p" to "4K"),
            1440 to ("2K · 1440p" to "1440p"),
            1080 to ("Full HD · 1080p" to "1080p"),
            720 to ("HD · 720p" to "720p"),
            480 to ("Standard · 480p" to "480p"),
            360 to ("Small · 360p" to "360p")
        )

        for ((targetH, labels) in tiers) {
            val matching = videoStreams.filter { it.height in (targetH - 120)..(targetH + 80) }
            val bestAtTier = matching.maxByOrNull { streamCompatibilityScore(it) }
            if (bestAtTier != null || (videoStreams.isEmpty() && targetH in listOf(1080, 720, 480))) {
                result += VideoQualityOption(
                    id = "h_$targetH",
                    label = labels.first,
                    badge = labels.second,
                    height = targetH,
                    fps = bestAtTier?.fps?.takeIf { it > 0 },
                    estimatedBytes = estimateCombinedBytes(bestAtTier, bestAudioBytes, durationSeconds),
                    selector = "bestvideo[height<=$targetH][vcodec^=avc1]+bestaudio[acodec^=mp4a]/bestvideo[height<=$targetH][ext=mp4]+bestaudio[ext=m4a]/best[height<=$targetH][ext=mp4]/bestvideo[height<=$targetH]+bestaudio/best[height<=$targetH]/best"
                )
            }
        }
        return result
    }

    private fun streamCompatibilityScore(f: VideoFormat): Int {
        val h264Bonus = if (f.vcodec?.startsWith("avc1") == true || f.vcodec?.contains("h264", true) == true) 50 else 0
        val mp4Bonus = if (f.ext == "mp4") 20 else 0
        return f.height * 1000 + f.fps * 10 + h264Bonus + mp4Bonus
    }

    private fun hasVideo(f: VideoFormat): Boolean =
        !f.vcodec.isNullOrBlank() && f.vcodec != "none"

    private fun hasAudio(f: VideoFormat): Boolean =
        !f.acodec.isNullOrBlank() && f.acodec != "none"

    private fun estimateCombinedBytes(
        video: VideoFormat?,
        audioBytes: Long,
        durationSeconds: Long
    ): Long? {
        val vBytes = video?.let { estimateFormatBytes(it, durationSeconds) } ?: return null
        return if (hasAudio(video)) vBytes else vBytes + audioBytes
    }

    private fun estimateFormatBytes(f: VideoFormat, durationSeconds: Long): Long? {
        if (f.fileSize > 0L) return f.fileSize
        if (f.fileSizeApproximate > 0L) return f.fileSizeApproximate
        if (f.tbr > 0 && durationSeconds > 0L) {
            return ((f.tbr * 1000.0 / 8.0) * durationSeconds).toLong()
        }
        return null
    }

    suspend fun executeDownload(
        task: DownloadTask,
        customFolderName: String?,
        onProgress: (DownloadProgressUpdate) -> Unit
    ): MediaLibraryItem = withContext(Dispatchers.IO) {
        val stagingDir = File(context.cacheDir, "staging/${task.id}").apply {
            if (exists()) deleteRecursively()
            mkdirs()
        }

        try {
            onProgress(
                DownloadProgressUpdate(
                    status = DownloadStatus.PREPARING,
                    progress = 0f,
                    etaSeconds = -1L,
                    speedText = "",
                    sizeText = "",
                    stageText = "Starting..."
                )
            )

            var effectiveTask = resolveTaskMediaIfMissing(task)

            val directUrl = effectiveTask.directMediaUrl
            val canDownloadDirect = !directUrl.isNullOrBlank() && !PlatformExtractors.isStreamManifestUrl(directUrl)

            val produced: File = if (canDownloadDirect) {
                runCatching {
                    downloadDirectAndProcess(effectiveTask, directUrl!!, stagingDir, onProgress)
                }.getOrElse { err ->
                    if (err is CancellationException) throw err
                    requireNativeEngine()
                    executeWithYtDlp(effectiveTask, stagingDir, onProgress)
                }
            } else {
                requireNativeEngine()
                executeWithYtDlp(effectiveTask, stagingDir, onProgress)
            }

            val finalFile = if (
                effectiveTask.mediaKind == MediaKind.VIDEO &&
                effectiveTask.containerExt.equals("mp4", ignoreCase = true)
            ) {
                val probe = FFmpegHelper.probeFileCodecs(produced)
                if (probe.isContainerReadable && produced.extension.equals("mp4", ignoreCase = true)) {
                    produced
                } else {
                    requireNativeEngine()
                    onProgress(
                        DownloadProgressUpdate(
                            status = DownloadStatus.PROCESSING,
                            progress = 99f,
                            etaSeconds = 0L,
                            speedText = "",
                            sizeText = "",
                            stageText = "Preparing video..."
                        )
                    )
                    val compatOut = File(stagingDir, "compat_output.mp4")
                    FFmpegHelper.ensureUniversalMp4(context, produced, compatOut)
                }
            } else {
                produced
            }

            val finalExt = finalFile.extension.ifBlank { effectiveTask.containerExt }
            val saved = StorageRouter.saveStagedFile(
                context = context,
                stagedFile = finalFile,
                displayBaseName = effectiveTask.title,
                ext = finalExt,
                mediaKind = effectiveTask.mediaKind,
                storageType = effectiveTask.storageType,
                customTreeUri = effectiveTask.customTreeUri,
                customFolderLabel = customFolderName
            )

            val durationSec = if (effectiveTask.durationSeconds > 0L) {
                effectiveTask.durationSeconds
            } else {
                probeDurationSeconds(finalFile)
            }

            MediaLibraryItem(
                title = effectiveTask.title,
                uploader = effectiveTask.uploader,
                platform = effectiveTask.platform,
                mediaKind = effectiveTask.mediaKind,
                formatLabel = effectiveTask.formatLabel,
                containerExt = finalExt.uppercase(Locale.US),
                durationSeconds = durationSec,
                fileSizeBytes = saved.fileSizeBytes,
                savedLocationLabel = saved.locationLabel,
                filePath = saved.filePath,
                contentUri = saved.contentUri,
                thumbnailUrl = effectiveTask.thumbnailUrl,
                sourceUrl = effectiveTask.url
            )
        } catch (e: YoutubeDLException) {
            throw MediaAnalysisException(friendlyErrorMessage(e.message))
        } finally {
            runCatching { stagingDir.deleteRecursively() }
        }
    }

    private suspend fun resolveTaskMediaIfMissing(task: DownloadTask): DownloadTask {
        if (!task.directMediaUrl.isNullOrBlank()) return task
        val quickKey = UrlResolver.canonicalizeQuick(task.url)

        // Reuse cached or already-running analysis instead of duplicating network scrapes
        val readyAnalysis = analysisCache.get(quickKey)
            ?.takeIf { System.currentTimeMillis() - it.timestampMillis < CACHE_TTL_MS }
            ?.analysis
            ?: inFlightAnalyses[quickKey]?.let { inflight -> runCatching { inflight.await() }.getOrNull() }

        if (readyAnalysis != null) {
            val bestOpt = readyAnalysis.videoOptions.firstOrNull()
            return task.copy(
                url = readyAnalysis.resolvedUrl,
                directMediaUrl = if (task.mediaKind == MediaKind.AUDIO) {
                    readyAnalysis.directAudioUrl ?: readyAnalysis.directMediaUrl
                } else {
                    bestOpt?.directUrl ?: readyAnalysis.directMediaUrl
                },
                directAudioUrl = if (task.mediaKind == MediaKind.VIDEO) bestOpt?.directAudioUrl else null,
                title = if (task.title.startsWith(task.platform.displayName)) readyAnalysis.title else task.title,
                uploader = if (task.uploader == task.platform.displayName) readyAnalysis.uploader else task.uploader,
                thumbnailUrl = task.thumbnailUrl ?: readyAnalysis.thumbnailUrl,
                durationSeconds = if (task.durationSeconds > 0L) task.durationSeconds else readyAnalysis.durationSeconds
            )
        }

        val detectedLink = PlatformDetector.detect(task.url) ?: return task
        if (NewPipeEngine.supportsUrl(task.url, task.platform)) {
            val np = NewPipeEngine.analyze(task.url, detectedLink) ?: return task
            val npBest = np.videoOptions.firstOrNull()
            return task.copy(
                url = np.resolvedUrl,
                directMediaUrl = if (task.mediaKind == MediaKind.AUDIO) (np.directAudioUrl ?: npBest?.directUrl) else npBest?.directUrl,
                directAudioUrl = if (task.mediaKind == MediaKind.VIDEO) npBest?.directAudioUrl else null,
                title = if (task.title.startsWith(task.platform.displayName)) np.title else task.title,
                thumbnailUrl = task.thumbnailUrl ?: np.thumbnailUrl,
                durationSeconds = if (task.durationSeconds > 0L) task.durationSeconds else np.durationSeconds
            )
        }

        val resolution = UrlResolver.resolveAndTryDirect(detectedLink)
        val resolvedDirect = resolution.directAnalysis?.directMediaUrl
        return task.copy(
            url = resolution.resolvedUrl,
            directMediaUrl = if (task.mediaKind == MediaKind.AUDIO) {
                resolution.directAnalysis?.directAudioUrl ?: resolvedDirect
            } else resolvedDirect,
            title = resolution.directAnalysis?.title?.takeIf { task.title.startsWith(task.platform.displayName) }
                ?: task.title,
            thumbnailUrl = task.thumbnailUrl ?: resolution.directAnalysis?.thumbnailUrl,
            durationSeconds = if (task.durationSeconds > 0L) task.durationSeconds else (resolution.directAnalysis?.durationSeconds ?: 0L)
        )
    }

    private suspend fun requireNativeEngine() {
        if (!ensureInitialized()) {
            throw MediaAnalysisException(_engineError.value ?: "Downloader is not ready yet")
        }
    }

    private suspend fun downloadDirectAndProcess(
        task: DownloadTask,
        directUrl: String,
        stagingDir: File,
        onProgress: (DownloadProgressUpdate) -> Unit
    ): File {
        val referer = when (task.platform) {
            SocialPlatform.TIKTOK -> "https://www.tiktok.com/"
            SocialPlatform.SNAPCHAT -> "https://www.snapchat.com/"
            SocialPlatform.INSTAGRAM -> "https://www.instagram.com/"
            SocialPlatform.FACEBOOK -> "https://www.facebook.com/"
            else -> null
        }

        if (task.mediaKind == MediaKind.AUDIO) {
            val rawAudio = File(stagingDir, "direct_media.tmp")
            HttpClientProvider.downloadFile(
                streamUrl = directUrl,
                targetFile = rawAudio,
                referer = referer,
                rangeStartPct = 0f,
                rangeEndPct = 95f,
                onProgress = onProgress
            )
            requireNativeEngine()
            onProgress(
                DownloadProgressUpdate(
                    status = DownloadStatus.PROCESSING,
                    progress = 98f,
                    etaSeconds = 0L,
                    speedText = "",
                    sizeText = "",
                    stageText = "Saving audio..."
                )
            )
            val outAudio = File(stagingDir, "output.${task.containerExt}")
            return FFmpegHelper.extractAudioFromVideoFile(
                context = context,
                inputFile = rawAudio,
                outputFile = outAudio,
                formatExt = task.containerExt,
                bitrateKbps = task.audioQualityKbps
            )
        }

        val splitAudioUrl = task.directAudioUrl
        if (!splitAudioUrl.isNullOrBlank()) {
            val rawVideo = File(stagingDir, "video_stream.tmp")
            val rawAudio = File(stagingDir, "audio_stream.tmp")
            downloadVideoAndAudioInParallel(
                videoUrl = directUrl,
                videoFile = rawVideo,
                audioUrl = splitAudioUrl,
                audioFile = rawAudio,
                referer = referer,
                onProgress = onProgress
            )
            requireNativeEngine()
            onProgress(
                DownloadProgressUpdate(
                    status = DownloadStatus.PROCESSING,
                    progress = 97f,
                    etaSeconds = 0L,
                    speedText = "",
                    sizeText = "",
                    stageText = "Saving video..."
                )
            )
            val ext = VideoContainer.entries
                .firstOrNull { it.ext.equals(task.containerExt, ignoreCase = true) }
                ?.ext ?: "mp4"
            val muxedOut = File(stagingDir, "muxed_output.$ext")
            return FFmpegHelper.muxVideoAndAudio(context, rawVideo, rawAudio, muxedOut)
        }

        val rawDirect = File(stagingDir, "direct.mp4")
        HttpClientProvider.downloadFile(
            streamUrl = directUrl,
            targetFile = rawDirect,
            referer = referer,
            rangeStartPct = 0f,
            rangeEndPct = 99f,
            onProgress = onProgress
        )
        return rawDirect
    }

    private suspend fun downloadVideoAndAudioInParallel(
        videoUrl: String,
        videoFile: File,
        audioUrl: String,
        audioFile: File,
        referer: String?,
        onProgress: (DownloadProgressUpdate) -> Unit
    ) = coroutineScope {
        val videoDone = AtomicLong(0L)
        val videoTotal = AtomicLong(0L)
        val audioDone = AtomicLong(0L)
        val audioTotal = AtomicLong(0L)
        val startMs = System.currentTimeMillis()
        val lastUiMs = AtomicLong(0L)

        fun reportCombined(force: Boolean = false) {
            val now = System.currentTimeMillis()
            if (!force && now - lastUiMs.get() < 220L) return
            lastUiMs.set(now)

            val done = videoDone.get() + audioDone.get()
            val vT = videoTotal.get().coerceAtLeast(0L)
            val aT = audioTotal.get().coerceAtLeast(0L)
            val total = if (vT > 0L && aT > 0L) vT + aT else vT.coerceAtLeast(aT)
            val elapsedSec = ((now - startMs) / 1000.0).coerceAtLeast(0.2)
            val bps = done / elapsedSec
            val speedMb = bps / (1024.0 * 1024.0)
            val speedStr = if (speedMb >= 1.0) {
                String.format(Locale.US, "%.1f MB/s", speedMb)
            } else {
                String.format(Locale.US, "%.0f KB/s", bps / 1024.0)
            }
            val pct = if (total > 0L) (done * 95f / total).coerceIn(0f, 95f) else 0f
            val eta = if (total > 0L && bps > 100.0) ((total - done) / bps).toLong().coerceAtLeast(0L) else -1L
            val sizeStr = if (total > 0L) MediaFormatters.formatBytes(total) else MediaFormatters.formatBytes(done)

            onProgress(
                DownloadProgressUpdate(
                    status = DownloadStatus.DOWNLOADING,
                    progress = pct,
                    etaSeconds = eta,
                    speedText = speedStr,
                    sizeText = sizeStr,
                    stageText = "Downloading..."
                )
            )
        }

        val vJob = async(Dispatchers.IO) {
            HttpClientProvider.downloadFileWithByteProgress(videoUrl, videoFile, referer = referer) { d, t ->
                videoDone.set(d)
                if (t > 0L) videoTotal.set(t)
                reportCombined()
            }
        }
        val aJob = async(Dispatchers.IO) {
            HttpClientProvider.downloadFileWithByteProgress(audioUrl, audioFile, referer = referer) { d, t ->
                audioDone.set(d)
                if (t > 0L) audioTotal.set(t)
                reportCombined()
            }
        }
        vJob.await()
        aJob.await()
        reportCombined(force = true)
    }

    private fun executeWithYtDlp(
        task: DownloadTask,
        stagingDir: File,
        onProgress: (DownloadProgressUpdate) -> Unit
    ): File {
        val targetUrl = UrlResolver.canonicalizeQuick(task.url)
        val request = YoutubeDLRequest(targetUrl).apply {
            addOption("-4")
            addOption("--no-playlist")
            addOption("--no-warnings")
            addOption("--newline")
            addOption("--socket-timeout", "12")
            addOption("--retries", "2")
            addOption("--fragment-retries", "2")
            addOption("--geo-bypass")
            addOption("-o", "${stagingDir.absolutePath}/output.%(ext)s")
        }

        if (task.mediaKind == MediaKind.AUDIO) {
            request.addOption("-f", "bestaudio/best")
            request.addOption("-x")
            request.addOption("--audio-format", task.selectorOrAudioFormat)
            val qArg = if (task.selectorOrAudioFormat == "mp3") "${task.audioQualityKbps}K" else "0"
            request.addOption("--audio-quality", qArg)
            request.addOption("--embed-metadata")
            if (task.embedArtwork && task.containerExt != "opus") {
                request.addOption("--embed-thumbnail")
                request.addOption("--convert-thumbnails", "jpg")
            }
        } else {
            val mergeExt = VideoContainer.entries
                .firstOrNull { it.ext.equals(task.containerExt, ignoreCase = true) }
                ?.ext ?: "mp4"

            request.addOption("-f", task.selectorOrAudioFormat)
            if (mergeExt == "mp4") {
                request.addOption("-S", "vcodec:h264,res,acodec:m4a")
            }
            request.addOption("--merge-output-format", mergeExt)
            request.addOption("--embed-metadata")
        }

        var lastProgress = 0f
        YoutubeDL.getInstance().execute(request, task.id) { progress, etaInSeconds, line ->
            val isProcessingLine = line.contains("[ExtractAudio]") ||
                line.contains("[Merger]") ||
                line.contains("[EmbedThumbnail]") ||
                line.contains("[Metadata]") ||
                line.contains("[ffmpeg]")

            val clampedProgress = if (progress >= 0f) {
                progress.coerceIn(0f, 100f).also { lastProgress = it }
            } else {
                lastProgress
            }

            val speed = speedRegex.find(line)?.groupValues?.getOrNull(1).orEmpty()
            val totalSize = totalSizeRegex.find(line)?.groupValues?.getOrNull(1).orEmpty()

            val status = if (isProcessingLine || clampedProgress >= 99.8f) {
                DownloadStatus.PROCESSING
            } else {
                DownloadStatus.DOWNLOADING
            }

            val stage = when {
                line.contains("[ExtractAudio]") -> "Saving audio..."
                line.contains("[EmbedThumbnail]") -> "Adding cover image..."
                line.contains("[Merger]") -> "Saving video..."
                status == DownloadStatus.PROCESSING -> "Preparing file..."
                clampedProgress > 0f -> "Downloading..."
                else -> "Connecting..."
            }

            onProgress(
                DownloadProgressUpdate(
                    status = status,
                    progress = clampedProgress,
                    etaSeconds = etaInSeconds,
                    speedText = speed,
                    sizeText = totalSize,
                    stageText = stage
                )
            )
        }

        return pickOutputFile(stagingDir, task.mediaKind)
            ?: throw MediaAnalysisException("Download finished, but the file couldn't be saved.")
    }

    fun cancelExecution(taskId: String) {
        runCatching { YoutubeDL.getInstance().destroyProcessById(taskId) }
    }

    private fun pickOutputFile(stagingDir: File, mediaKind: MediaKind): File? {
        val ignoredExtensions = setOf("part", "ytdl", "tmp", "jpg", "jpeg", "png", "webp", "txt", "json")
        val candidates = stagingDir.listFiles()
            ?.filter { it.isFile && it.length() > 0L && it.extension.lowercase(Locale.US) !in ignoredExtensions }
            .orEmpty()
        if (candidates.isEmpty()) return null
        val preferredExts = if (mediaKind == MediaKind.AUDIO) {
            setOf("mp3", "m4a", "opus", "ogg", "aac", "wav", "flac")
        } else {
            setOf("mp4", "mkv", "webm", "mov")
        }
        return candidates.firstOrNull { it.extension.lowercase(Locale.US) in preferredExts }
            ?: candidates.maxByOrNull { it.length() }
    }

    private fun probeDurationSeconds(file: File): Long {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(file.absolutePath)
            val ms = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            ms / 1000L
        } catch (_: Throwable) {
            0L
        } finally {
            runCatching { retriever.release() }
        }
    }

    private fun isNetworkTimeoutError(raw: String?): Boolean {
        val lower = raw.orEmpty().lowercase(Locale.US)
        return "timed out" in lower || "unable to resolve" in lower || "network is unreachable" in lower
    }

    private fun friendlyErrorMessage(raw: String?): String {
        if (raw.isNullOrBlank()) return "Couldn't find a playable video at this link."
        val lower = raw.lowercase(Locale.US)
        return when {
            "private" in lower || "login" in lower || "sign in" in lower ||
                "cookies" in lower || "403" in lower || "401" in lower ||
                "not available" in lower || "unavailable" in lower ->
                "This video appears private or unavailable."
            "timed out" in lower || "unable to resolve" in lower ||
                "connection" in lower || "network" in lower || "ssl" in lower ->
                "Connection failed. Check your internet and try again."
            "429" in lower || "rate" in lower || "too many requests" in lower ->
                "Too many requests right now. Please wait a moment and try again."
            "unsupported url" in lower ->
                "No downloadable video was found at this link."
            else ->
                "Couldn't find a video at this link. Make sure the post is public and try again."
        }
    }
}
