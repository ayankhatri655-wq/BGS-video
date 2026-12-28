package com.viddrop.app.ui

import android.app.Application
import android.content.Context
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.viddrop.app.VidDropApp
import com.viddrop.app.model.AudioBitrate
import com.viddrop.app.model.DownloadTask
import com.viddrop.app.model.FetchedVideoInfo
import com.viddrop.app.model.MediaType
import com.viddrop.app.model.VideoQuality
import com.viddrop.app.ui.theme.ThemeMode
import com.yausername.youtubedl_android.YoutubeDL
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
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
    val isUpdatingEngine: Boolean = false,
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val nowPlayingTask: DownloadTask? = null,
    val isPlayerOpen: Boolean = false
)

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val app = application as VidDropApp
    private val repository = app.downloadRepository
    private val prefs = app.getSharedPreferences("bgsvideo_prefs", Context.MODE_PRIVATE)

    private val _uiState = MutableStateFlow(
        MainUiState(themeMode = loadSavedTheme())
    )
    val uiState: StateFlow<MainUiState> = _uiState.asStateFlow()

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val messages = _messages.asSharedFlow()

    init {
        viewModelScope.launch {
            repository.tasks.collectLatest { taskList ->
                _uiState.update { it.copy(tasks = taskList) }
            }
        }
        viewModelScope.launch {
            repository.events.collectLatest { eventMsg ->
                _messages.emit(eventMsg)
            }
        }
        autoUpdateEngineIfNeeded()
    }

    private fun autoUpdateEngineIfNeeded() {
        if (!app.isEngineReady) return
        val lastUpdate = prefs.getLong(KEY_LAST_YTDLP_UPDATE_MS, 0L)
        val now = System.currentTimeMillis()
        if (now - lastUpdate < AUTO_UPDATE_INTERVAL_MS) return

        viewModelScope.launch {
            _uiState.update { it.copy(isUpdatingEngine = true) }
            try {
                val status = repository.updateEngine()
                prefs.edit().putLong(KEY_LAST_YTDLP_UPDATE_MS, System.currentTimeMillis()).apply()
                if (status == YoutubeDL.UpdateStatus.DONE) {
                    emitMessage("Download engine auto-updated to latest version")
                }
            } catch (_: Exception) {
                // Silent on background startup check; user can still retry manually or on download error
            } finally {
                _uiState.update { it.copy(isUpdatingEngine = false) }
            }
        }
    }

    fun cycleThemeMode() {
        val next = when (_uiState.value.themeMode) {
            ThemeMode.SYSTEM -> ThemeMode.LIGHT
            ThemeMode.LIGHT -> ThemeMode.DARK
            ThemeMode.DARK -> ThemeMode.SYSTEM
        }
        setThemeMode(next)
    }

    fun setThemeMode(mode: ThemeMode) {
        prefs.edit().putString(KEY_THEME_MODE, mode.name).apply()
        _uiState.update { it.copy(themeMode = mode) }
        emitMessage("Theme: ${mode.label}")
    }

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
        if (!app.isEngineReady) {
            emitMessage(app.initError ?: "Download engine is not ready")
            return
        }

        viewModelScope.launch {
            _uiState.update { it.copy(isFetchingInfo = true, fetchedInfo = null) }
            try {
                val info = repository.fetchInfo(rawUrl)
                _uiState.update { state ->
                    val bestDefault = chooseDefaultQuality(info.availableHeights, state.selectedVideoQuality)
                    state.copy(
                        isFetchingInfo = false,
                        fetchedInfo = info,
                        selectedVideoQuality = bestDefault
                    )
                }
            } catch (e: Exception) {
                if (repository.isOutdatedEngineError(e.message)) {
                    emitMessage("Engine outdated — updating yt-dlp and retrying...")
                    _uiState.update { it.copy(isUpdatingEngine = true) }
                    try {
                        repository.updateEngine()
                        prefs.edit().putLong(KEY_LAST_YTDLP_UPDATE_MS, System.currentTimeMillis()).apply()
                        val info = repository.fetchInfo(rawUrl)
                        _uiState.update { state ->
                            val bestDefault = chooseDefaultQuality(info.availableHeights, state.selectedVideoQuality)
                            state.copy(
                                isFetchingInfo = false,
                                isUpdatingEngine = false,
                                fetchedInfo = info,
                                selectedVideoQuality = bestDefault
                            )
                        }
                        return@launch
                    } catch (retryError: Exception) {
                        _uiState.update { it.copy(isFetchingInfo = false, isUpdatingEngine = false) }
                        emitMessage("Could not fetch video: ${retryError.message ?: "Unknown error"}")
                        return@launch
                    }
                }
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

        repository.enqueueDownload(
            url = url,
            title = info?.title ?: url,
            thumbnailUrl = info?.thumbnailUrl,
            mediaType = state.selectedMediaType,
            videoQuality = state.selectedVideoQuality,
            audioBitrate = state.selectedAudioBitrate
        )
        emitMessage("Downloading in background...")
    }

    fun cancelTask(taskId: String) {
        repository.cancelTask(taskId)
    }

    fun removeTask(task: DownloadTask, deleteFile: Boolean = false) {
        if (_uiState.value.nowPlayingTask?.id == task.id) {
            _uiState.update { it.copy(nowPlayingTask = null, isPlayerOpen = false) }
        }
        repository.removeTask(task, deleteFile)
    }

    fun playInBuiltInPlayer(task: DownloadTask) {
        if (task.outputUri == null) {
            emitMessage("Media file unavailable")
            return
        }
        _uiState.update { it.copy(nowPlayingTask = task, isPlayerOpen = true) }
    }

    fun openPlayerSheet() {
        if (_uiState.value.nowPlayingTask != null) {
            _uiState.update { it.copy(isPlayerOpen = true) }
        }
    }

    fun minimizePlayer() {
        _uiState.update { it.copy(isPlayerOpen = false) }
    }

    fun stopAndClosePlayer() {
        _uiState.update { it.copy(nowPlayingTask = null, isPlayerOpen = false) }
    }

    fun updateYtDlpEngine() {
        if (_uiState.value.isUpdatingEngine) return
        viewModelScope.launch {
            _uiState.update { it.copy(isUpdatingEngine = true) }
            try {
                val status = repository.updateEngine()
                prefs.edit().putLong(KEY_LAST_YTDLP_UPDATE_MS, System.currentTimeMillis()).apply()
                val msg = when (status) {
                    YoutubeDL.UpdateStatus.DONE -> "yt-dlp engine updated to latest!"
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

    private fun loadSavedTheme(): ThemeMode {
        val raw = prefs.getString(KEY_THEME_MODE, ThemeMode.SYSTEM.name)
        return ThemeMode.entries.firstOrNull { it.name == raw } ?: ThemeMode.SYSTEM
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
        _messages.tryEmit(message)
    }

    companion object {
        private const val KEY_THEME_MODE = "theme_mode"
        private const val KEY_LAST_YTDLP_UPDATE_MS = "last_ytdlp_update_ms"
        private const val AUTO_UPDATE_INTERVAL_MS = 24L * 60L * 60L * 1000L
    }
}
