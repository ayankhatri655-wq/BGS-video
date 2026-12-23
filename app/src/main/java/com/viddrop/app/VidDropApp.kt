package com.viddrop.app

import android.app.Application
import android.util.Log
import com.viddrop.app.data.DownloadRepository
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLException

class VidDropApp : Application() {

    val downloadRepository: DownloadRepository by lazy {
        DownloadRepository(applicationContext)
    }

    var isEngineReady: Boolean = false
        private set

    var initError: String? = null
        private set

    override fun onCreate() {
        super.onCreate()
        try {
            YoutubeDL.getInstance().init(this)
            FFmpeg.getInstance().init(this)
            isEngineReady = true
        } catch (e: YoutubeDLException) {
            Log.e("VidDropApp", "Failed to initialize download engine", e)
            initError = e.message ?: "Engine initialization failed"
        }
    }
}
