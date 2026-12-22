package app.reeldrop

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.os.Build
import app.reeldrop.data.DownloadQueueManager
import app.reeldrop.data.HttpClientProvider
import app.reeldrop.data.LibraryRepository
import app.reeldrop.data.MediaBitmapLoader
import app.reeldrop.data.MediaEngine
import app.reeldrop.data.NewPipeEngine
import app.reeldrop.data.SettingsRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class ReelDropApp : Application() {

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    lateinit var settingsRepository: SettingsRepository
        private set
    lateinit var libraryRepository: LibraryRepository
        private set
    lateinit var mediaEngine: MediaEngine
        private set
    lateinit var downloadQueueManager: DownloadQueueManager
        private set

    override fun onCreate() {
        super.onCreate()
        createNotificationChannels()

        settingsRepository = SettingsRepository(this)
        libraryRepository = LibraryRepository(this)
        mediaEngine = MediaEngine(this)
        downloadQueueManager = DownloadQueueManager(
            context = this,
            mediaEngine = mediaEngine,
            libraryRepository = libraryRepository,
            settingsRepository = settingsRepository
        )

        appScope.launch(Dispatchers.IO) {
            HttpClientProvider.warmUp()
            NewPipeEngine.warmUp()
            libraryRepository.removeMissingEntries()
            mediaEngine.ensureInitialized()
            mediaEngine.maybeRefreshYtDlpQuietly()
        }
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= TRIM_MEMORY_RUNNING_LOW) {
            MediaBitmapLoader.clearCache()
        }
    }

    private fun createNotificationChannels() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(NotificationManager::class.java) ?: return
            val progressChannel = NotificationChannel(
                CHANNEL_PROGRESS,
                "Active Downloads",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Shows download progress and time remaining"
                setShowBadge(false)
            }
            val completeChannel = NotificationChannel(
                CHANNEL_COMPLETE,
                "Completed Downloads",
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = "Notifies when a video or audio download finishes"
            }
            nm.createNotificationChannel(progressChannel)
            nm.createNotificationChannel(completeChannel)
        }
    }

    companion object {
        const val CHANNEL_PROGRESS = "reeldrop_progress"
        const val CHANNEL_COMPLETE = "reeldrop_complete"
    }
}
