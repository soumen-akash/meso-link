package app.reeldrop.domain.model

import java.util.Locale
import java.util.UUID

enum class SocialPlatform(
    val displayName: String,
    val badgeShort: String,
    val accentHex: Long,
    val secondaryHex: Long
) {
    YOUTUBE("YouTube", "YT", 0xFFFF3B5C, 0xFFFF758F),
    INSTAGRAM("Instagram", "IG", 0xFFE1306C, 0xFFF77737),
    FACEBOOK("Facebook", "FB", 0xFF1877F2, 0xFF38BDF8),
    TIKTOK("TikTok", "TT", 0xFF00F2EA, 0xFFFF0050),
    THREADS("Threads", "TH", 0xFF8B5CF6, 0xFF22D3EE),
    X_TWITTER("X", "X", 0xFF38BDF8, 0xFF6366F1),
    SNAPCHAT("Snapchat", "SC", 0xFFFACC15, 0xFFF59E0B),
    REDDIT("Reddit", "RD", 0xFFFF4500, 0xFFFB923C),
    PINTEREST("Pinterest", "PI", 0xFFE60023, 0xFFFB7185),
    VIMEO("Vimeo", "VM", 0xFF1AB7EA, 0xFF38BDF8),
    TWITCH("Twitch", "TW", 0xFF9146FF, 0xFFC084FC),
    SOUNDCLOUD("SoundCloud", "SC+", 0xFFFF5500, 0xFFFB923C),
    WEB("Web Video", "WEB", 0xFF6366F1, 0xFF22D3EE)
}

enum class MediaKind {
    VIDEO,
    AUDIO
}

enum class VideoContainer(val ext: String, val label: String) {
    MP4("mp4", "MP4"),
    WEBM("webm", "WebM"),
    MKV("mkv", "MKV")
}

enum class AudioCodecOption(
    val id: String,
    val title: String,
    val subtitle: String,
    val ext: String,
    val ytdlpFormat: String,
    val bitrateKbps: Int
) {
    MP3_320(
        id = "mp3_320",
        title = "MP3 · High (320k)",
        subtitle = "Best MP3 audio quality",
        ext = "mp3",
        ytdlpFormat = "mp3",
        bitrateKbps = 320
    ),
    MP3_192(
        id = "mp3_192",
        title = "MP3 · Standard (192k)",
        subtitle = "Balanced quality and file size",
        ext = "mp3",
        ytdlpFormat = "mp3",
        bitrateKbps = 192
    ),
    MP3_128(
        id = "mp3_128",
        title = "MP3 · Compact (128k)",
        subtitle = "Smaller file size",
        ext = "mp3",
        ytdlpFormat = "mp3",
        bitrateKbps = 128
    ),
    M4A_ORIGINAL(
        id = "m4a_best",
        title = "M4A · Original",
        subtitle = "Original audio format",
        ext = "m4a",
        ytdlpFormat = "m4a",
        bitrateKbps = 256
    ),
    OPUS_BEST(
        id = "opus_best",
        title = "OPUS · Compact",
        subtitle = "Light modern audio file",
        ext = "opus",
        ytdlpFormat = "opus",
        bitrateKbps = 160
    )
}

data class VideoQualityOption(
    val id: String,
    val label: String,
    val badge: String,
    val height: Int,
    val fps: Int?,
    val estimatedBytes: Long?,
    val selector: String,
    val directUrl: String? = null,
    val directAudioUrl: String? = null
)

data class MediaAnalysis(
    val rawUrl: String,
    val resolvedUrl: String,
    val directMediaUrl: String? = null,
    val directAudioUrl: String? = null,
    val platform: SocialPlatform,
    val contentTypeBadge: String,
    val title: String,
    val uploader: String,
    val durationSeconds: Long,
    val thumbnailUrl: String?,
    val videoOptions: List<VideoQualityOption>,
    val audioOptions: List<AudioCodecOption>,
    val isLive: Boolean = false
)

enum class StorageLocationType(val title: String, val subtitle: String) {
    DOWNLOADS("Downloads", "Saved inside Downloads/MesoLink"),
    MEDIA_PUBLIC("Movies & Music", "Videos in Movies, audio in Music"),
    CUSTOM_SAF("Custom Folder", "Choose any folder on your phone")
}

enum class DownloadStatus {
    QUEUED,
    PREPARING,
    DOWNLOADING,
    PROCESSING,
    COMPLETED,
    FAILED,
    CANCELLED
}

data class DownloadTask(
    val id: String = UUID.randomUUID().toString(),
    val url: String,
    val directMediaUrl: String? = null,
    val directAudioUrl: String? = null,
    val title: String,
    val uploader: String,
    val platform: SocialPlatform,
    val mediaKind: MediaKind,
    val formatLabel: String,
    val containerExt: String,
    val selectorOrAudioFormat: String,
    val audioQualityKbps: Int = 192,
    val storageType: StorageLocationType,
    val customTreeUri: String? = null,
    val status: DownloadStatus = DownloadStatus.QUEUED,
    val progress: Float = 0f,
    val etaSeconds: Long = -1L,
    val speedText: String = "",
    val downloadedSizeText: String = "",
    val stageText: String = "Waiting...",
    val outputPath: String? = null,
    val outputUri: String? = null,
    val durationSeconds: Long = 0L,
    val thumbnailUrl: String? = null,
    val errorMessage: String? = null,
    val embedArtwork: Boolean = true,
    val createdAt: Long = System.currentTimeMillis()
)

data class MediaLibraryItem(
    val id: String = UUID.randomUUID().toString(),
    val title: String,
    val uploader: String,
    val platform: SocialPlatform,
    val mediaKind: MediaKind,
    val formatLabel: String,
    val containerExt: String,
    val durationSeconds: Long,
    val fileSizeBytes: Long,
    val savedLocationLabel: String,
    val filePath: String? = null,
    val contentUri: String? = null,
    val thumbnailUrl: String? = null,
    val sourceUrl: String = "",
    val createdAt: Long = System.currentTimeMillis()
)

enum class ThemePreference(val label: String) {
    SYSTEM("Auto"),
    DARK("Dark"),
    LIGHT("Light")
}

data class AppSettings(
    val themePreference: ThemePreference = ThemePreference.SYSTEM,
    val defaultStorageType: StorageLocationType = StorageLocationType.DOWNLOADS,
    val customTreeUri: String? = null,
    val customFolderName: String? = null,
    val autoDetectClipboard: Boolean = true,
    val embedAudioArtwork: Boolean = true,
    val instantDownload: Boolean = false
)

enum class EngineState {
    INITIALIZING,
    READY,
    ERROR
}

object MediaFormatters {
    fun formatDuration(seconds: Long): String {
        if (seconds <= 0L) return "Unknown"
        val hrs = seconds / 3600
        val mins = (seconds % 3600) / 60
        val secs = seconds % 60
        return if (hrs > 0) {
            String.format(Locale.US, "%d:%02d:%02d", hrs, mins, secs)
        } else {
            String.format(Locale.US, "%02d:%02d", mins, secs)
        }
    }

    fun formatBytes(bytes: Long?): String {
        if (bytes == null || bytes <= 0L) return ""
        val kb = bytes / 1024.0
        val mb = kb / 1024.0
        val gb = mb / 1024.0
        return when {
            gb >= 1.0 -> String.format(Locale.US, "%.2f GB", gb)
            mb >= 1.0 -> String.format(Locale.US, "%.1f MB", mb)
            else -> String.format(Locale.US, "%.0f KB", kb.coerceAtLeast(1.0))
        }
    }

    fun formatEta(seconds: Long): String {
        if (seconds < 0L) return "Calculating..."
        if (seconds == 0L) return "Almost done..."
        val hrs = seconds / 3600
        val mins = (seconds % 3600) / 60
        val secs = seconds % 60
        return when {
            hrs > 0 -> String.format(Locale.US, "%dh %dm left", hrs, mins)
            mins > 0 -> String.format(Locale.US, "%dm %02ds left", mins, secs)
            else -> String.format(Locale.US, "%ds left", secs)
        }
    }
}
