package com.gallahad.wledsync.repository

import android.content.Context
import android.util.Log
import com.chaquo.python.Python
import com.chaquo.python.android.AndroidPlatform
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class YtDlpChaquopyExecutor(private val context: Context) {
    companion object {
        private const val TAG = "YtDlpChaq"
    }

    init {
        if (!Python.isStarted()) {
            Python.start(AndroidPlatform(context))
        }
    }

    suspend fun extractAudioUrl(videoId: String): String? = withContext(Dispatchers.IO) {
        val watchUrl = "https://www.youtube.com/watch?v=$videoId"
        try {
            val py = Python.getInstance()
            val pyModule = py.getModule("ytdlp_bridge")
            val result = pyModule.callAttr("get_audio_url", watchUrl)
            return@withContext result?.toString()
        } catch (e: Exception) {
            Log.e(TAG, "Chaquopy execution failed: ${e.message}", e)
            null
        }
    }
}