package com.gallahad.wledsync.repository

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class YouTubeMusicRepository(private val context: Context) {
    private val htmlSearch = YouTubeHtmlSearch()

    suspend fun searchSongs(query: String): List<SongItem> = withContext(Dispatchers.IO) {
        return@withContext try {
            htmlSearch.search(query)
        } catch (e: Exception) {
            e.printStackTrace()
            emptyList()
        }
    }
}