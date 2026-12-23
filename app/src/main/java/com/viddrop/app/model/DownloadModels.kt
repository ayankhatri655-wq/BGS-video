package com.viddrop.app.model

import android.net.Uri
import java.util.UUID

enum class MediaType(val label: String, val extension: String) {
    VIDEO("Video (MP4)", "mp4"),
    AUDIO("Audio (MP3)", "mp3")
}

enum class VideoQuality(val label: String, val maxHeight: Int?) {
    BEST("Best", null),
    Q1080("1080p", 1080),
    Q720("720p", 720),
    Q480("480p", 480),
    Q360("360p", 360)
}

enum class AudioBitrate(val label: String, val kbps: String) {
    B320("320 kbps", "320K"),
    B192("192 kbps", "192K"),
    B128("128 kbps", "128K")
}

enum class DownloadStatus {
    QUEUED,
    DOWNLOADING,
    COMPLETED,
    FAILED,
    CANCELLED
}

data class FetchedVideoInfo(
    val url: String,
    val title: String,
    val uploader: String,
    val durationSeconds: Int,
    val thumbnailUrl: String?,
    val availableHeights: Set<Int>
)

data class DownloadTask(
    val id: String = UUID.randomUUID().toString(),
    val url: String,
    val title: String,
    val thumbnailUrl: String?,
    val mediaType: MediaType,
    val qualityLabel: String,
    val progress: Float = 0f,
    val etaSeconds: Long = 0L,
    val statusLine: String = "Queued",
    val status: DownloadStatus = DownloadStatus.QUEUED,
    val errorMessage: String? = null,
    val outputUri: Uri? = null,
    val outputFileName: String? = null,
    val fileSizeBytes: Long = 0L
)
