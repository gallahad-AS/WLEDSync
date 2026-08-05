package com.gallahad.wledsync.repository

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class YouTubeStreamExtractor(private val context: Context) {
    private val chaquopyExecutor = YtDlpChaquopyExecutor(context)

    suspend fun getStreamUrl(videoId: String): String? = withContext(Dispatchers.IO) {
        return@withContext chaquopyExecutor.extractAudioUrl(videoId)
    }
}