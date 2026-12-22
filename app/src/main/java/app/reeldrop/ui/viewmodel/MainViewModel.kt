package app.reeldrop.ui.viewmodel

import android.app.Application
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.reeldrop.ReelDropApp
import app.reeldrop.data.DetectedLink
import app.reeldrop.data.MediaAnalysisException
import app.reeldrop.data.PlatformDetector
import app.reeldrop.data.StorageRouter
import app.reeldrop.data.UrlResolver
import app.reeldrop.domain.model.AppSettings
import app.reeldrop.domain.model.AudioCodecOption
import app.reeldrop.domain.model.DownloadStatus
import app.reeldrop.domain.model.DownloadTask
import app.reeldrop.domain.model.EngineState
import app.reeldrop.domain.model.MediaAnalysis
import app.reeldrop.domain.model.MediaKind
import app.reeldrop.domain.model.MediaLibraryItem
import app.reeldrop.domain.model.StorageLocationType
import app.reeldrop.domain.model.ThemePreference
import app.reeldrop.domain.model.VideoContainer
import app.reeldrop.domain.model.VideoQualityOption
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

sealed interface AnalysisUiState {
    data object Hidden : AnalysisUiState
    data class Loading(val detected: DetectedLink) : AnalysisUiState
    data class Ready(val analysis: MediaAnalysis) : AnalysisUiState
    data class Error(
        val detected: DetectedLink,
        val message: String
    ) : AnalysisUiState
}

enum class MainTab {
    HOME,
    DOWNLOADS,
    LIBRARY,
    SETTINGS
}

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val app = application as ReelDropApp
    private val settingsRepo = app.settingsRepository
    private val libraryRepo = app.libraryRepository
    private val mediaEngine = app.mediaEngine
    private val queueManager = app.downloadQueueManager

    val settings: StateFlow<AppSettings> = settingsRepo.settings
    val libraryItems: StateFlow<List<MediaLibraryItem>> = libraryRepo.items
    val downloadTasks: StateFlow<List<DownloadTask>> = queueManager.tasks
    val engineState: StateFlow<EngineState> = mediaEngine.engineState

    private val _selectedTab = MutableStateFlow(MainTab.HOME)
    val selectedTab: StateFlow<MainTab> = _selectedTab.asStateFlow()

    private val _linkInput = MutableStateFlow("")
    val linkInput: StateFlow<String> = _linkInput.asStateFlow()

    private val _detectedLink = MutableStateFlow<DetectedLink?>(null)
    val detectedLink: StateFlow<DetectedLink?> = _detectedLink.asStateFlow()

    private val _clipboardBannerLink = MutableStateFlow<DetectedLink?>(null)
    val clipboardBannerLink: StateFlow<DetectedLink?> = _clipboardBannerLink.asStateFlow()

    private val _analysisState = MutableStateFlow<AnalysisUiState>(AnalysisUiState.Hidden)
    val analysisState: StateFlow<AnalysisUiState> = _analysisState.asStateFlow()

    private val _isUpdatingEngine = MutableStateFlow(false)
    val isUpdatingEngine: StateFlow<Boolean> = _isUpdatingEngine.asStateFlow()

    private var lastAutoClipboardUrl: String? = null
    private var activeAnalyzingUrl: String? = null
    private var analysisJob: Job? = null

    fun selectTab(tab: MainTab) {
        _selectedTab.value = tab
    }

    fun onLinkInputChanged(text: String) {
        _linkInput.value = text
        _detectedLink.value = PlatformDetector.detect(text)
    }

    fun onClipboardDetected(rawClipboardText: String?) {
        if (!settings.value.autoDetectClipboard) return
        val detected = PlatformDetector.detect(rawClipboardText.orEmpty()) ?: return
        if (detected.normalizedUrl == lastAutoClipboardUrl) return
        if (detected.normalizedUrl == _linkInput.value.trim()) return
        lastAutoClipboardUrl = detected.normalizedUrl
        _clipboardBannerLink.value = detected
    }

    fun dismissClipboardBanner() {
        _clipboardBannerLink.value = null
    }

    fun pasteAndAnalyze(rawText: String) {
        val detected = PlatformDetector.detect(rawText)
        if (detected == null) {
            _linkInput.value = rawText
            _detectedLink.value = null
            Toast.makeText(app, "Please paste a valid video link", Toast.LENGTH_SHORT).show()
            return
        }
        _clipboardBannerLink.value = null
        _linkInput.value = detected.normalizedUrl
        _detectedLink.value = detected
        if (settings.value.instantDownload) {
            quickDownloadBest(detected)
        } else {
            analyzeDetectedLink(detected)
        }
    }

    fun analyzeCurrentInput() {
        val detected = PlatformDetector.detect(_linkInput.value)
        if (detected == null) {
            Toast.makeText(app, "Paste a video link first", Toast.LENGTH_SHORT).show()
            return
        }
        _detectedLink.value = detected
        if (settings.value.instantDownload) {
            quickDownloadBest(detected)
        } else {
            analyzeDetectedLink(detected)
        }
    }

    fun analyzeDetectedLink(detected: DetectedLink) {
        if (analysisJob?.isActive == true && activeAnalyzingUrl == detected.normalizedUrl) {
            return
        }
        analysisJob?.cancel()
        activeAnalyzingUrl = detected.normalizedUrl
        _analysisState.value = AnalysisUiState.Loading(detected)
        analysisJob = viewModelScope.launch {
            try {
                val result = mediaEngine.analyzeUrl(detected)
                _analysisState.value = AnalysisUiState.Ready(result)
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: MediaAnalysisException) {
                _analysisState.value = AnalysisUiState.Error(
                    detected = detected,
                    message = e.message
                )
            } catch (_: Throwable) {
                _analysisState.value = AnalysisUiState.Error(
                    detected = detected,
                    message = "Couldn't find a video at this link. Please try again."
                )
            } finally {
                if (activeAnalyzingUrl == detected.normalizedUrl) {
                    activeAnalyzingUrl = null
                }
            }
        }
    }

    fun dismissAnalysisSheet() {
        analysisJob?.cancel()
        activeAnalyzingUrl = null
        _analysisState.value = AnalysisUiState.Hidden
    }

    fun startVideoDownload(
        analysis: MediaAnalysis,
        quality: VideoQualityOption,
        container: VideoContainer,
        storageType: StorageLocationType
    ) {
        val cfg = settings.value
        val task = DownloadTask(
            url = analysis.resolvedUrl,
            directMediaUrl = quality.directUrl ?: analysis.directMediaUrl,
            directAudioUrl = quality.directAudioUrl,
            title = analysis.title,
            uploader = analysis.uploader,
            platform = analysis.platform,
            mediaKind = MediaKind.VIDEO,
            formatLabel = "${quality.badge} · ${container.label}",
            containerExt = container.ext,
            selectorOrAudioFormat = quality.selector,
            storageType = storageType,
            customTreeUri = cfg.customTreeUri,
            durationSeconds = analysis.durationSeconds,
            thumbnailUrl = analysis.thumbnailUrl
        )
        queueManager.enqueue(task)
        _analysisState.value = AnalysisUiState.Hidden
        _linkInput.value = ""
        _detectedLink.value = null
        _selectedTab.value = MainTab.DOWNLOADS
    }

    fun quickDownloadBest(detected: DetectedLink) {
        analysisJob?.cancel()
        val cfg = settings.value
        val resolved = UrlResolver.canonicalizeQuick(detected.normalizedUrl)
        val task = DownloadTask(
            url = resolved,
            title = "${detected.platform.displayName} ${detected.contentTypeBadge}",
            uploader = detected.platform.displayName,
            platform = detected.platform,
            mediaKind = MediaKind.VIDEO,
            formatLabel = "Best · MP4",
            containerExt = "mp4",
            selectorOrAudioFormat = "bestvideo[vcodec^=avc1]+bestaudio[acodec^=mp4a]/bestvideo[ext=mp4]+bestaudio[ext=m4a]/best[ext=mp4]/bestvideo+bestaudio/best",
            storageType = cfg.defaultStorageType,
            customTreeUri = cfg.customTreeUri
        )
        queueManager.enqueue(task)
        _analysisState.value = AnalysisUiState.Hidden
        _linkInput.value = ""
        _detectedLink.value = null
        _selectedTab.value = MainTab.DOWNLOADS
    }

    fun startAudioExtraction(
        analysis: MediaAnalysis,
        audioOption: AudioCodecOption,
        storageType: StorageLocationType,
        embedArtwork: Boolean
    ) {
        val cfg = settings.value
        val task = DownloadTask(
            url = analysis.resolvedUrl,
            directMediaUrl = analysis.directAudioUrl ?: analysis.directMediaUrl,
            title = analysis.title,
            uploader = analysis.uploader,
            platform = analysis.platform,
            mediaKind = MediaKind.AUDIO,
            formatLabel = audioOption.title,
            containerExt = audioOption.ext,
            selectorOrAudioFormat = audioOption.ytdlpFormat,
            audioQualityKbps = audioOption.bitrateKbps,
            storageType = storageType,
            customTreeUri = cfg.customTreeUri,
            durationSeconds = analysis.durationSeconds,
            thumbnailUrl = analysis.thumbnailUrl,
            embedArtwork = embedArtwork
        )
        queueManager.enqueue(task)
        _analysisState.value = AnalysisUiState.Hidden
        _linkInput.value = ""
        _detectedLink.value = null
        _selectedTab.value = MainTab.DOWNLOADS
    }

    fun retryDownload(taskId: String) = queueManager.retry(taskId)
    fun cancelDownload(taskId: String) = queueManager.cancel(taskId)
    fun removeDownloadTask(taskId: String) = queueManager.removeTask(taskId)
    fun clearFinishedTasks() = queueManager.clearFinished()

    fun deleteLibraryItem(item: MediaLibraryItem) {
        viewModelScope.launch(Dispatchers.IO) {
            libraryRepo.deleteItem(item, alsoDeleteFile = true)
        }
    }

    fun resolvePlayableUri(item: MediaLibraryItem): Uri? =
        StorageRouter.resolvePlayableUri(app, item.filePath, item.contentUri)

    fun shareMediaItem(item: MediaLibraryItem) {
        val uri = resolvePlayableUri(item)
        if (uri == null) {
            Toast.makeText(app, "File not found on device", Toast.LENGTH_SHORT).show()
            return
        }
        val mime = StorageRouter.mimeTypeForExtension(item.containerExt, item.mediaKind)
        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = mime
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val chooser = Intent.createChooser(shareIntent, "Share ${item.title}").apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        app.startActivity(chooser)
    }

    fun openExternally(item: MediaLibraryItem) {
        val uri = resolvePlayableUri(item)
        if (uri == null) {
            Toast.makeText(app, "File not found on device", Toast.LENGTH_SHORT).show()
            return
        }
        val mime = StorageRouter.mimeTypeForExtension(item.containerExt, item.mediaKind)
        val viewIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, mime)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { app.startActivity(viewIntent) }
            .onFailure { Toast.makeText(app, "No app installed to open this file", Toast.LENGTH_SHORT).show() }
    }

    fun setThemePreference(pref: ThemePreference) {
        settingsRepo.update { it.copy(themePreference = pref) }
    }

    fun cycleThemeQuick() {
        val next = when (settings.value.themePreference) {
            ThemePreference.SYSTEM -> ThemePreference.DARK
            ThemePreference.DARK -> ThemePreference.LIGHT
            ThemePreference.LIGHT -> ThemePreference.SYSTEM
        }
        setThemePreference(next)
        Toast.makeText(app, "Theme: ${next.label}", Toast.LENGTH_SHORT).show()
    }

    fun setStorageLocation(type: StorageLocationType) {
        settingsRepo.update { it.copy(defaultStorageType = type) }
    }

    fun setCustomFolder(treeUri: Uri, folderName: String?) {
        settingsRepo.update {
            it.copy(
                defaultStorageType = StorageLocationType.CUSTOM_SAF,
                customTreeUri = treeUri.toString(),
                customFolderName = folderName ?: "Custom Folder"
            )
        }
    }

    fun setAutoDetectClipboard(enabled: Boolean) {
        settingsRepo.update { it.copy(autoDetectClipboard = enabled) }
    }

    fun setEmbedAudioArtwork(enabled: Boolean) {
        settingsRepo.update { it.copy(embedAudioArtwork = enabled) }
    }

    fun setInstantDownload(enabled: Boolean) {
        settingsRepo.update { it.copy(instantDownload = enabled) }
    }

    fun checkForEngineUpdates() {
        if (_isUpdatingEngine.value) return
        _isUpdatingEngine.value = true
        viewModelScope.launch {
            val res = mediaEngine.updateEngine()
            _isUpdatingEngine.value = false
            val msg = res.getOrElse { "Couldn't check for updates right now" }
            Toast.makeText(app, msg, Toast.LENGTH_SHORT).show()
        }
    }

    fun clearStagingCache() {
        viewModelScope.launch(Dispatchers.IO) {
            val staging = File(app.cacheDir, "staging")
            runCatching { staging.deleteRecursively() }
            withContext(Dispatchers.Main) {
                Toast.makeText(app, "Temporary files cleared", Toast.LENGTH_SHORT).show()
            }
        }
    }

    fun activeDownloadCount(tasks: List<DownloadTask>): Int = tasks.count {
        it.status == DownloadStatus.QUEUED ||
            it.status == DownloadStatus.PREPARING ||
            it.status == DownloadStatus.DOWNLOADING ||
            it.status == DownloadStatus.PROCESSING
    }
}
