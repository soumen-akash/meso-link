package app.reeldrop.data

import android.content.Context
import android.content.Intent
import android.os.Build
import app.reeldrop.domain.model.DownloadStatus
import app.reeldrop.domain.model.DownloadTask
import app.reeldrop.domain.model.MediaFormatters
import app.reeldrop.service.DownloadForegroundService
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.util.concurrent.ConcurrentHashMap

class DownloadQueueManager(
    private val context: Context,
    private val mediaEngine: MediaEngine,
    private val libraryRepository: LibraryRepository,
    private val settingsRepository: SettingsRepository
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val activeJobs = ConcurrentHashMap<String, Job>()
    private val concurrencySemaphore = Semaphore(2)

    private val _tasks = MutableStateFlow<List<DownloadTask>>(emptyList())
    val tasks: StateFlow<List<DownloadTask>> = _tasks.asStateFlow()

    fun enqueue(task: DownloadTask) {
        _tasks.update { list -> listOf(task) + list }
        startServiceForDownloads()
        launchTask(task)
    }

    fun retry(taskId: String) {
        val old = _tasks.value.firstOrNull { it.id == taskId } ?: return
        val reset = old.copy(
            status = DownloadStatus.QUEUED,
            progress = 0f,
            etaSeconds = -1L,
            speedText = "",
            downloadedSizeText = "",
            stageText = "Waiting...",
            errorMessage = null
        )
        updateTask(taskId) { reset }
        startServiceForDownloads()
        launchTask(reset)
    }

    fun cancel(taskId: String) {
        activeJobs[taskId]?.cancel()
        mediaEngine.cancelExecution(taskId)
        updateTask(taskId) {
            it.copy(
                status = DownloadStatus.CANCELLED,
                stageText = "Cancelled",
                etaSeconds = -1L,
                speedText = ""
            )
        }
    }

    fun removeTask(taskId: String) {
        cancel(taskId)
        _tasks.update { list -> list.filterNot { it.id == taskId } }
    }

    fun clearFinished() {
        _tasks.update { list ->
            list.filter {
                it.status == DownloadStatus.QUEUED ||
                    it.status == DownloadStatus.PREPARING ||
                    it.status == DownloadStatus.DOWNLOADING ||
                    it.status == DownloadStatus.PROCESSING
            }
        }
    }

    private fun launchTask(task: DownloadTask) {
        val job = scope.launch {
            try {
                concurrencySemaphore.withPermit {
                    val current = _tasks.value.firstOrNull { it.id == task.id }
                    if (current?.status == DownloadStatus.CANCELLED) return@withPermit

                    val customFolderName = settingsRepository.settings.value.customFolderName
                    val savedItem = mediaEngine.executeDownload(
                        task = task,
                        customFolderName = customFolderName
                    ) { upd ->
                        updateTask(task.id) { existing ->
                            if (existing.status == DownloadStatus.CANCELLED) existing
                            else existing.copy(
                                status = upd.status,
                                progress = upd.progress,
                                etaSeconds = upd.etaSeconds,
                                speedText = upd.speedText,
                                downloadedSizeText = upd.sizeText,
                                stageText = upd.stageText
                            )
                        }
                    }

                    libraryRepository.addItem(savedItem)
                    updateTask(task.id) {
                        it.copy(
                            status = DownloadStatus.COMPLETED,
                            progress = 100f,
                            etaSeconds = 0L,
                            speedText = "",
                            downloadedSizeText = MediaFormatters.formatBytes(savedItem.fileSizeBytes),
                            stageText = "Saved to ${savedItem.savedLocationLabel}",
                            outputPath = savedItem.filePath,
                            outputUri = savedItem.contentUri,
                            durationSeconds = savedItem.durationSeconds
                        )
                    }
                    DownloadForegroundService.notifyCompletion(context, savedItem)
                }
            } catch (_: CancellationException) {
                updateTask(task.id) {
                    it.copy(status = DownloadStatus.CANCELLED, stageText = "Cancelled")
                }
            } catch (e: MediaAnalysisException) {
                updateTask(task.id) {
                    it.copy(
                        status = DownloadStatus.FAILED,
                        stageText = "Failed",
                        errorMessage = e.message,
                        etaSeconds = -1L,
                        speedText = ""
                    )
                }
            } catch (_: Throwable) {
                updateTask(task.id) {
                    it.copy(
                        status = DownloadStatus.FAILED,
                        stageText = "Failed",
                        errorMessage = "Download failed. Please try again.",
                        etaSeconds = -1L,
                        speedText = ""
                    )
                }
            } finally {
                activeJobs.remove(task.id)
            }
        }
        activeJobs[task.id] = job
    }

    private fun updateTask(taskId: String, transform: (DownloadTask) -> DownloadTask) {
        _tasks.update { list ->
            list.map { if (it.id == taskId) transform(it) else it }
        }
    }

    private fun startServiceForDownloads() {
        val intent = Intent(context, DownloadForegroundService::class.java)
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }
    }
}
