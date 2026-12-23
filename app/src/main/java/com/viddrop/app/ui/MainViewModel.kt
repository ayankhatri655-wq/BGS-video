package com.viddrop.app.ui

import android.app.Application
import android.content.Intent
import android.net.Uri
import android.provider.MediaStore
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.viddrop.app.VidDropApp
import com.viddrop.app.data.MediaDownloader
import com.viddrop.app.model.AudioBitrate
import com.viddrop.app.model.DownloadStatus
import com.viddrop.app.model.DownloadTask
import com.viddrop.app.model.FetchedVideoInfo
import com.viddrop.app.model.MediaType
import com.viddrop.app.model.VideoQuality
import com.yausername.youtubedl_android.YoutubeDL
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class MainUiState(
    val urlInput: String = "",
    val isFetchingInfo: Boolean = false,
    val fetchedInfo: FetchedVideoInfo? = null,
    val selectedMediaType: MediaType = MediaType.VIDEO,
    val selectedVideoQuality: VideoQuality = VideoQuality.Q720,
    val selectedAudioBitrate: AudioBitrate = AudioBitrate.B192,
    val tasks: List<DownloadTask> = emptyList(),
    val isUpdatingEngine: Boolean = false
)

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val downloader = MediaDownloader(application)
    private val activeJobs = mutableMapOf<String, Job>()

    private val _uiState = MutableStateFlow(MainUiState())
    val uiState: StateFlow<MainUiState> = _uiState.asStateFlow()

    private val _messages = MutableSharedFlow<String>()
    val messages = _messages.asSharedFlow()

    fun onUrlChange(newUrl: String) {
        _uiState.update { it.copy(urlInput = newUrl) }
    }

    fun clearUrl() {
        _uiState.update { it.copy(urlInput = "", fetchedInfo = null) }
    }

    fun setSharedUrl(url: String) {
        val extracted = extractFirstUrl(url) ?: url.trim()
        _uiState.update { it.copy(urlInput = extracted) }
        fetchVideoInfo()
    }

    fun selectMediaType(type: MediaType) {
        _uiState.update { it.copy(selectedMediaType = type) }
    }

    fun selectVideoQuality(quality: VideoQuality) {
        _uiState.update { it.copy(selectedVideoQuality = quality) }
    }

    fun selectAudioBitrate(bitrate: AudioBitrate) {
        _uiState.update { it.copy(selectedAudioBitrate = bitrate) }
    }

    fun fetchVideoInfo() {
        val rawUrl = _uiState.value.urlInput.trim()
        if (rawUrl.isBlank()) {
            emitMessage("Paste a video link first")
            return
        }
        val app = getApplication<VidDropApp>()
        if (!app.isEngineReady) {
            emitMessage(app.initError ?: "Download engine is not ready")
            return
        }

        viewModelScope.launch {
            _uiState.update { it.copy(isFetchingInfo = true, fetchedInfo = null) }
            try {
                val info = downloader.fetchInfo(rawUrl)
                _uiState.update { state ->
                    val bestDefault = chooseDefaultQuality(info.availableHeights, state.selectedVideoQuality)
                    state.copy(
                        isFetchingInfo = false,
                        fetchedInfo = info,
                        selectedVideoQuality = bestDefault
                    )
                }
            } catch (e: Exception) {
                _uiState.update { it.copy(isFetchingInfo = false) }
                emitMessage("Could not fetch video: ${e.message ?: "Unknown error"}")
            }
        }
    }

    fun startDownload() {
        val state = _uiState.value
        val info = state.fetchedInfo
        val url = info?.url ?: state.urlInput.trim()
        if (url.isBlank()) {
            emitMessage("Enter a valid video link")
            return
        }

        val qualityLabel = when (state.selectedMediaType) {
            MediaType.VIDEO -> state.selectedVideoQuality.label
            MediaType.AUDIO -> state.selectedAudioBitrate.label
        }

        val task = DownloadTask(
            url = url,
            title = info?.title ?: url,
            thumbnailUrl = info?.thumbnailUrl,
            mediaType = state.selectedMediaType,
            qualityLabel = qualityLabel,
            status = DownloadStatus.DOWNLOADING,
            statusLine = "Starting download..."
        )

        _uiState.update { it.copy(tasks = listOf(task) + it.tasks) }
        emitMessage("Added to download queue")

        val job = viewModelScope.launch {
            try {
                val result = downloader.download(
                    processId = task.id,
                    url = task.url,
                    title = task.title,
                    mediaType = task.mediaType,
                    videoQuality = state.selectedVideoQuality,
                    audioBitrate = state.selectedAudioBitrate
                ) { progress, eta, line ->
                    updateTask(task.id) { current ->
                        current.copy(
                            progress = progress,
                            etaSeconds = eta,
                            statusLine = line.ifBlank { "Downloading..." }
                        )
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
                emitMessage("Downloaded: ${result.fileName}")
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

    fun removeTask(task: DownloadTask, deleteFile: Boolean = false) {
        if (deleteFile && task.outputUri != null) {
            runCatching {
                val app = getApplication<Application>()
                if (task.outputUri.scheme == "content") {
                    app.contentResolver.delete(task.outputUri, null, null)
                } else {
                    task.outputUri.path?.let { java.io.File(it).delete() }
                }
            }
        }
        _uiState.update { state ->
            state.copy(tasks = state.tasks.filterNot { it.id == task.id })
        }
    }

    fun openTask(task: DownloadTask) {
        val uri = task.outputUri ?: return
        val mimeType = if (task.mediaType == MediaType.VIDEO) "video/mp4" else "audio/mpeg"
        val app = getApplication<Application>()
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, mimeType)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        runCatching {
            app.startActivity(intent)
        }.onFailure {
            emitMessage("No app found to open this file")
        }
    }

    fun updateYtDlpEngine() {
        if (_uiState.value.isUpdatingEngine) return
        viewModelScope.launch {
            _uiState.update { it.copy(isUpdatingEngine = true) }
            try {
                val status = downloader.updateEngine()
                val msg = when (status) {
                    YoutubeDL.UpdateStatus.DONE -> "yt-dlp engine updated!"
                    YoutubeDL.UpdateStatus.ALREADY_UP_TO_DATE -> "yt-dlp is already up to date"
                    null -> "Update check finished"
                }
                emitMessage(msg)
            } catch (e: Exception) {
                emitMessage("Engine update failed: ${e.message ?: "Unknown error"}")
            } finally {
                _uiState.update { it.copy(isUpdatingEngine = false) }
            }
        }
    }

    private fun updateTask(taskId: String, transform: (DownloadTask) -> DownloadTask) {
        _uiState.update { state ->
            state.copy(
                tasks = state.tasks.map { if (it.id == taskId) transform(it) else it }
            )
        }
    }

    private fun chooseDefaultQuality(available: Set<Int>, current: VideoQuality): VideoQuality {
        if (available.isEmpty()) return current
        val max = available.maxOrNull() ?: return current
        return when {
            current.maxHeight == null || max >= (current.maxHeight ?: 0) -> current
            max >= 720 -> VideoQuality.Q720
            max >= 480 -> VideoQuality.Q480
            else -> VideoQuality.Q360
        }
    }

    private fun extractFirstUrl(text: String): String? {
        val regex = Regex("https?://\\S+")
        return regex.find(text)?.value
    }

    private fun emitMessage(message: String) {
        viewModelScope.launch {
            _messages.emit(message)
        }
    }
}
