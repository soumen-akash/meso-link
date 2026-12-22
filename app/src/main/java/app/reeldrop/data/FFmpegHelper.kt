package app.reeldrop.data

import android.content.Context
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

data class CodecProbeResult(
    val hasVideo: Boolean,
    val hasAudio: Boolean,
    val isH264: Boolean,
    val isAacOrNoAudio: Boolean,
    val isContainerReadable: Boolean
) {
    val isAndroidUniversalMp4: Boolean
        get() = isContainerReadable && (!hasVideo || isH264) && isAacOrNoAudio
}

object FFmpegHelper {

    fun probeFileCodecs(file: File): CodecProbeResult {
        val extractor = MediaExtractor()
        return try {
            extractor.setDataSource(file.absolutePath)
            readTracks(extractor)
        } catch (_: Throwable) {
            CodecProbeResult(
                hasVideo = true,
                hasAudio = false,
                isH264 = false,
                isAacOrNoAudio = false,
                isContainerReadable = false
            )
        } finally {
            runCatching { extractor.release() }
        }
    }

    private fun readTracks(extractor: MediaExtractor): CodecProbeResult {
        var hasVideo = false
        var hasAudio = false
        var isH264 = false
        var isAac = false

        for (i in 0 until extractor.trackCount) {
            val format = extractor.getTrackFormat(i)
            val mime = format.getString(MediaFormat.KEY_MIME)?.lowercase().orEmpty()
            if (mime.startsWith("video/")) {
                hasVideo = true
                if (mime == "video/avc") isH264 = true
            } else if (mime.startsWith("audio/")) {
                hasAudio = true
                if (mime == "audio/mp4a-latm" || mime == "audio/mpeg") isAac = true
            }
        }
        return CodecProbeResult(
            hasVideo = hasVideo,
            hasAudio = hasAudio,
            isH264 = isH264,
            isAacOrNoAudio = !hasAudio || isAac,
            isContainerReadable = extractor.trackCount > 0
        )
    }

    suspend fun ensureUniversalMp4(
        context: Context,
        inputFile: File,
        outputFile: File
    ): File = withContext(Dispatchers.IO) {
        val probe = probeFileCodecs(inputFile)
        // Skip slow CPU transcoding when saving readable MP4 directly; player transcodes on demand if needed.
        if (probe.isContainerReadable && inputFile.extension.equals("mp4", ignoreCase = true)) {
            return@withContext inputFile
        }

        val ffmpegArgs = if (probe.isContainerReadable) {
            listOf(
                "-y", "-i", inputFile.absolutePath,
                "-c", "copy",
                "-movflags", "+faststart",
                outputFile.absolutePath
            )
        } else {
            listOf(
                "-y", "-i", inputFile.absolutePath,
                "-c:v", "libx264",
                "-preset", "ultrafast",
                "-crf", "22",
                "-pix_fmt", "yuv420p",
                "-c:a", "aac",
                "-b:a", "128k",
                "-movflags", "+faststart",
                outputFile.absolutePath
            )
        }

        val ok = runFFmpeg(context, ffmpegArgs)
        if (ok && outputFile.exists() && outputFile.length() > 1024L) {
            outputFile
        } else {
            inputFile
        }
    }

    suspend fun extractAudioFromVideoFile(
        context: Context,
        inputFile: File,
        outputFile: File,
        formatExt: String,
        bitrateKbps: Int
    ): File = withContext(Dispatchers.IO) {
        val args = when (formatExt.lowercase()) {
            "mp3" -> listOf(
                "-y", "-i", inputFile.absolutePath,
                "-vn", "-c:a", "libmp3lame", "-b:a", "${bitrateKbps}k",
                outputFile.absolutePath
            )
            "opus" -> listOf(
                "-y", "-i", inputFile.absolutePath,
                "-vn", "-c:a", "libopus", "-b:a", "${bitrateKbps}k",
                outputFile.absolutePath
            )
            else -> listOf(
                "-y", "-i", inputFile.absolutePath,
                "-vn", "-c:a", "aac", "-b:a", "${bitrateKbps}k",
                outputFile.absolutePath
            )
        }
        val ok = runFFmpeg(context, args)
        if (ok && outputFile.exists() && outputFile.length() > 512L) {
            outputFile
        } else {
            error("Could not extract audio from this video")
        }
    }

    suspend fun muxVideoAndAudio(
        context: Context,
        videoFile: File,
        audioFile: File,
        outputFile: File
    ): File = withContext(Dispatchers.IO) {
        val copyArgs = listOf(
            "-y",
            "-i", videoFile.absolutePath,
            "-i", audioFile.absolutePath,
            "-c:v", "copy",
            "-c:a", "copy",
            "-movflags", "+faststart",
            outputFile.absolutePath
        )
        if (runFFmpeg(context, copyArgs) && outputFile.exists() && outputFile.length() > 1024L) {
            return@withContext outputFile
        }
        val aacArgs = listOf(
            "-y",
            "-i", videoFile.absolutePath,
            "-i", audioFile.absolutePath,
            "-c:v", "copy",
            "-c:a", "aac",
            "-b:a", "192k",
            "-movflags", "+faststart",
            outputFile.absolutePath
        )
        if (runFFmpeg(context, aacArgs) && outputFile.exists() && outputFile.length() > 1024L) {
            outputFile
        } else {
            error("Could not combine video and audio streams")
        }
    }

    suspend fun preparePlayableCacheVideo(
        context: Context,
        cacheKey: String,
        sourceUri: Uri
    ): File? = withContext(Dispatchers.IO) {
        val cacheDir = File(context.cacheDir, "player_compat").apply { mkdirs() }
        pruneOldCacheFiles(cacheDir, maxKeep = 4)

        val safeKey = cacheKey.replace(Regex("[^a-zA-Z0-9_-]"), "_")
        val readyFile = File(cacheDir, "${safeKey}_play.mp4")
        if (readyFile.exists() && readyFile.length() > 2048L) {
            return@withContext readyFile
        }

        val rawFile = File(cacheDir, "${safeKey}_raw.tmp")
        try {
            val copied = runCatching {
                context.contentResolver.openInputStream(sourceUri)?.use { input ->
                    FileOutputStream(rawFile).use { out ->
                        input.copyTo(out, bufferSize = 64 * 1024)
                    }
                } != null
            }.getOrDefault(false)

            if (!copied || !rawFile.exists() || rawFile.length() == 0L) {
                return@withContext null
            }

            val probe = probeFileCodecs(rawFile)
            val args = if (probe.isAndroidUniversalMp4) {
                listOf(
                    "-y", "-i", rawFile.absolutePath,
                    "-c", "copy",
                    "-movflags", "+faststart",
                    readyFile.absolutePath
                )
            } else {
                listOf(
                    "-y", "-i", rawFile.absolutePath,
                    "-c:v", "libx264",
                    "-preset", "ultrafast",
                    "-crf", "23",
                    "-pix_fmt", "yuv420p",
                    "-c:a", "aac",
                    "-b:a", "128k",
                    "-movflags", "+faststart",
                    readyFile.absolutePath
                )
            }

            val ok = runFFmpeg(context, args)
            if (ok && readyFile.exists() && readyFile.length() > 1024L) {
                readyFile
            } else {
                // If remux/transcode wasn't needed or failed, keep raw local file if readable
                if (probe.isContainerReadable) {
                    val fallback = File(cacheDir, "${safeKey}_direct.mp4")
                    rawFile.copyTo(fallback, overwrite = true)
                    fallback
                } else null
            }
        } finally {
            runCatching { rawFile.delete() }
        }
    }

    private fun runFFmpeg(context: Context, args: List<String>): Boolean {
        val binDir = File(context.applicationInfo.nativeLibraryDir)
        val ffmpegBin = File(binDir, "libffmpeg.so")
        if (!ffmpegBin.exists()) return false

        val pkgRoot = File(context.noBackupFilesDir, "youtubedl-android/packages")
        val ldPath = listOf(
            File(pkgRoot, "python/usr/lib").absolutePath,
            File(pkgRoot, "ffmpeg/usr/lib").absolutePath,
            File(pkgRoot, "aria2c/usr/lib").absolutePath,
            binDir.absolutePath
        ).joinToString(":")

        val cmd = listOf(ffmpegBin.absolutePath) + args
        return runCatching {
            val pb = ProcessBuilder(cmd)
            pb.environment()["LD_LIBRARY_PATH"] = ldPath
            pb.redirectErrorStream(true)
            val proc = pb.start()
            proc.inputStream.bufferedReader().use { it.readText() }
            proc.waitFor() == 0
        }.getOrDefault(false)
    }

    private fun pruneOldCacheFiles(dir: File, maxKeep: Int) {
        val files = dir.listFiles()?.sortedByDescending { it.lastModified() }.orEmpty()
        if (files.size > maxKeep) {
            files.drop(maxKeep).forEach { runCatching { it.delete() } }
        }
    }
}
