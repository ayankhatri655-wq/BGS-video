package com.viddrop.app.data

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import com.viddrop.app.model.AudioBitrate
import com.viddrop.app.model.FetchedVideoInfo
import com.viddrop.app.model.MediaType
import com.viddrop.app.model.VideoQuality
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

data class DownloadResult(
    val uri: Uri,
    val fileName: String,
    val fileSizeBytes: Long
)

class MediaDownloader(private val context: Context) {

    private val stagingDir: File
        get() = File(context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS), "staging").apply {
            if (!exists()) mkdirs()
        }

    suspend fun fetchInfo(url: String): FetchedVideoInfo = withContext(Dispatchers.IO) {
        val info = YoutubeDL.getInstance().getInfo(url)
        val heights = info.formats
            ?.mapNotNull { it.height }
            ?.filter { it > 0 }
            ?.toSet()
            ?: emptySet()

        FetchedVideoInfo(
            url = url,
            title = info.title?.takeIf { it.isNotBlank() } ?: "Untitled Video",
            uploader = info.uploader?.takeIf { it.isNotBlank() } ?: "Unknown Creator",
            durationSeconds = info.duration,
            thumbnailUrl = info.thumbnail,
            availableHeights = heights
        )
    }

    suspend fun download(
        processId: String,
        url: String,
        title: String,
        mediaType: MediaType,
        videoQuality: VideoQuality,
        audioBitrate: AudioBitrate,
        onProgress: (progress: Float, etaSeconds: Long, line: String) -> Unit
    ): DownloadResult = withContext(Dispatchers.IO) {
        val jobDir = File(stagingDir, processId).apply { mkdirs() }
        val safeBaseName = sanitizeFileName(title).take(70).ifBlank { "viddrop_media" }

        try {
            val request = YoutubeDLRequest(url).apply {
                addOption("--no-mtime")
                addOption("--no-playlist")
                addOption("-o", "${jobDir.absolutePath}/$safeBaseName.%(ext)s")

                when (mediaType) {
                    MediaType.VIDEO -> {
                        val formatSelector = when (val h = videoQuality.maxHeight) {
                            null -> "bv*[ext=mp4]+ba[ext=m4a]/b[ext=mp4]/bv*+ba/b"
                            else -> "bv*[height<=${h}][ext=mp4]+ba[ext=m4a]/b[height<=${h}][ext=mp4]/bv*[height<=${h}]+ba/b[height<=${h}]/b"
                        }
                        addOption("-f", formatSelector)
                        addOption("--merge-output-format", "mp4")
                    }

                    MediaType.AUDIO -> {
                        addOption("-x")
                        addOption("--audio-format", "mp3")
                        addOption("--audio-quality", audioBitrate.kbps)
                    }
                }
            }

            YoutubeDL.getInstance().execute(request, processId) { progress, etaInSeconds, line ->
                onProgress(progress.coerceIn(0f, 100f), etaInSeconds, line)
            }

            val outputFile = jobDir.listFiles()
                ?.filter { it.isFile && !it.name.endsWith(".part") && !it.name.endsWith(".ytdl") }
                ?.maxByOrNull { it.length() }
                ?: error("Download finished but no output file was produced")

            exportToDownloads(outputFile, mediaType)
        } finally {
            jobDir.deleteRecursively()
        }
    }

    fun cancel(processId: String): Boolean {
        return YoutubeDL.getInstance().destroyProcessById(processId)
    }

    suspend fun updateEngine(): YoutubeDL.UpdateStatus? = withContext(Dispatchers.IO) {
        try {
            YoutubeDL.getInstance().updateYoutubeDL(context, YoutubeDL.UpdateChannel.NIGHTLY)
        } catch (_: Exception) {
            YoutubeDL.getInstance().updateYoutubeDL(context, YoutubeDL.UpdateChannel.STABLE)
        }
    }

    fun isOutdatedEngineError(message: String?): Boolean {
        if (message.isNullOrBlank()) return false
        val lower = message.lowercase()
        return lower.contains("90 days") ||
            lower.contains("older than") ||
            lower.contains("outdated") ||
            lower.contains("unable to extract") ||
            lower.contains("nsig extraction failed") ||
            lower.contains("http error 403")
    }

    private fun exportToDownloads(sourceFile: File, mediaType: MediaType): DownloadResult {
        val mimeType = when (mediaType) {
            MediaType.VIDEO -> "video/mp4"
            MediaType.AUDIO -> "audio/mpeg"
        }
        val finalName = ensureUniqueName(sourceFile.name)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, finalName)
                put(MediaStore.Downloads.MIME_TYPE, mimeType)
                put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/VidDrop")
                put(MediaStore.Downloads.IS_PENDING, 1)
            }

            val resolver = context.contentResolver
            val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: error("Failed to create MediaStore entry")

            try {
                resolver.openOutputStream(uri)?.use { out ->
                    sourceFile.inputStream().use { input ->
                        input.copyTo(out)
                    }
                } ?: error("Failed to open MediaStore output stream")

                values.clear()
                values.put(MediaStore.Downloads.IS_PENDING, 0)
                resolver.update(uri, values, null, null)

                return DownloadResult(
                    uri = uri,
                    fileName = finalName,
                    fileSizeBytes = sourceFile.length()
                )
            } catch (e: Exception) {
                resolver.delete(uri, null, null)
                throw e
            }
        } else {
            @Suppress("DEPRECATION")
            val downloadsDir = File(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                "VidDrop"
            ).apply { mkdirs() }
            val dest = File(downloadsDir, finalName)
            sourceFile.copyTo(dest, overwrite = true)
            return DownloadResult(
                uri = Uri.fromFile(dest),
                fileName = finalName,
                fileSizeBytes = dest.length()
            )
        }
    }

    private fun sanitizeFileName(raw: String): String {
        return raw.replace(Regex("[^a-zA-Z0-9._ -]"), "_").trim()
    }

    private fun ensureUniqueName(name: String): String {
        val dot = name.lastIndexOf('.')
        val stem = if (dot > 0) name.substring(0, dot) else name
        val ext = if (dot > 0) name.substring(dot) else ""
        val stamp = System.currentTimeMillis() % 10000
        return "${stem}_$stamp$ext"
    }
}
