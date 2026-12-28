package com.viddrop.app.data

import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import com.viddrop.app.model.AudioBitrate
import com.viddrop.app.model.DownloadStatus
import com.viddrop.app.model.DownloadTask
import com.viddrop.app.model.MediaType
import com.viddrop.app.model.VideoQuality
import com.viddrop.app.service.DownloadForegroundService
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File

class DownloadRepository(private val appContext: Context) {

    private val downloader = MediaDownloader(appContext)
    private val updateMutex = Mutex()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val activeJobs = mutableMapOf<String, Job>()

    private val _tasks = MutableStateFlow<List<DownloadTask>>(emptyList())
    val tasks: StateFlow<List<DownloadTask>> = _tasks.asStateFlow()

    private val _events = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val events = _events.asSharedFlow()

    suspend fun fetchInfo(url: String) = downloader.fetchInfo(url)

    suspend fun updateEngine() = updateMutex.withLock {
        downloader.updateEngine()
    }

    fun isOutdatedEngineError(message: String?): Boolean = downloader.isOutdatedEngineError(message)

    fun enqueueDownload(
        url: String,
        title: String,
        thumbnailUrl: String?,
        mediaType: MediaType,
        videoQuality: VideoQuality,
        audioBitrate: AudioBitrate
    ) {
        val qualityLabel = when (mediaType) {
            MediaType.VIDEO -> videoQuality.label
            MediaType.AUDIO -> audioBitrate.label
        }

        val task = DownloadTask(
            url = url,
            title = title,
            thumbnailUrl = thumbnailUrl,
            mediaType = mediaType,
            qualityLabel = qualityLabel,
            status = DownloadStatus.DOWNLOADING,
            statusLine = "Starting download..."
        )

        _tasks.update { listOf(task) + it }
        ensureForegroundServiceRunning()

        val job = scope.launch {
            suspend fun runDownload(): DownloadResult {
                return downloader.download(
                    processId = task.id,
                    url = task.url,
                    title = task.title,
                    mediaType = task.mediaType,
                    videoQuality = videoQuality,
                    audioBitrate = audioBitrate
                ) { progress, eta, line ->
                    updateTask(task.id) { current ->
                        current.copy(
                            progress = progress,
                            etaSeconds = eta,
                            statusLine = line.ifBlank { "Downloading..." }
                        )
                    }
                }
            }

            try {
                val result = try {
                    runDownload()
                } catch (e: Exception) {
                    if (e !is CancellationException && isOutdatedEngineError(e.message)) {
                        updateTask(task.id) { current ->
                            current.copy(statusLine = "Updating download engine...")
                        }
                        updateEngine()
                        updateTask(task.id) { current ->
                            current.copy(statusLine = "Retrying download...")
                        }
                        runDownload()
                    } else {
                        throw e
                    }
                }

                updateTask(task.id) { current ->
                    current.copy(
                        progress = 100f,
                        status = DownloadStatus.COMPLETED,
                        statusLine = "Saved to Downloads/VidDrop",
                        outputUri = result.uri,
                        outputFileName = result.fileName,
                        fileSizeBytes = result.fileSizeBytes
                    )
                }
                _events.tryEmit("Downloaded: ${result.fileName}")
            } catch (_: CancellationException) {
                updateTask(task.id) { current ->
                    current.copy(
                        status = DownloadStatus.CANCELLED,
                        statusLine = "Cancelled"
                    )
                }
            } catch (e: Exception) {
                updateTask(task.id) { current ->
                    if (current.status == DownloadStatus.CANCELLED) {
                        current
                    } else {
                        current.copy(
                            status = DownloadStatus.FAILED,
                            statusLine = "Failed",
                            errorMessage = e.message ?: "Download error"
                        )
                    }
                }
                _events.tryEmit("Download failed: ${e.message ?: "Unknown error"}")
            } finally {
                activeJobs.remove(task.id)
            }
        }
        activeJobs[task.id] = job
    }

    fun cancelTask(taskId: String) {
        downloader.cancel(taskId)
        activeJobs[taskId]?.cancel()
        activeJobs.remove(taskId)
        updateTask(taskId) {
            it.copy(status = DownloadStatus.CANCELLED, statusLine = "Cancelled")
        }
    }

    fun cancelAllActive() {
        val ids = activeJobs.keys.toList()
        ids.forEach { cancelTask(it) }
    }

    fun removeTask(task: DownloadTask, deleteFile: Boolean) {
        if (deleteFile && task.outputUri != null) {
            runCatching {
                if (task.outputUri.scheme == "content") {
                    appContext.contentResolver.delete(task.outputUri, null, null)
                } else {
                    task.outputUri.path?.let { File(it).delete() }
                }
            }
        }
        _tasks.update { list -> list.filterNot { it.id == task.id } }
    }

    private fun updateTask(taskId: String, transform: (DownloadTask) -> DownloadTask) {
        _tasks.update { list ->
            list.map { if (it.id == taskId) transform(it) else it }
        }
    }

    private fun ensureForegroundServiceRunning() {
        val intent = Intent(appContext, DownloadForegroundService::class.java)
        ContextCompat.startForegroundService(appContext, intent)
    }
}
