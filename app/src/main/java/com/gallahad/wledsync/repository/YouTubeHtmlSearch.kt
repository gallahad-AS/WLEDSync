package com.gallahad.wledsync.repository

import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import org.jsoup.Jsoup
import java.net.URLEncoder
import java.nio.charset.StandardCharsets

class YouTubeHtmlSearch {
    companion object {
        private const val TAG = "YTSEARCH"
        private val MARKERS = listOf(
            "var ytInitialData = ",
            "window[\"ytInitialData\"] = ",
            "ytInitialData = "
        )
    }

    suspend fun search(query: String): List<SongItem> = withContext(Dispatchers.IO) {
        val encoded = URLEncoder.encode(query, StandardCharsets.UTF_8.toString())
        val url = "https://www.youtube.com/results?search_query=$encoded"

        try {
            val response = Jsoup.connect(url)
                .userAgent("Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36")
                .header("Accept-Language", "en-US,en;q=0.9")
                .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,image/webp,*/*;q=0.8")
                // Pre-accept the EU/GDPR consent cookie so YouTube doesn't redirect to a consent page
                .cookie("CONSENT", "YES+1")
                .timeout(15000)
                .followRedirects(true)
                .execute()

            val html = response.body()
            Log.d(TAG, "HTML length=${html.length}, status=${response.statusCode()}, finalUrl=${response.url()}")

            if (html.contains("consent.youtube.com") || response.url().toString().contains("consent")) {
                Log.e(TAG, "Blocked by YouTube consent page — need CONSENT cookie or different region handling")
                return@withContext emptyList<SongItem>()
            }

            val json = extractYtInitialData(html)
            if (json == null) {
                Log.e(TAG, "ytInitialData not found. First 300 chars: ${html.take(300)}")
                return@withContext emptyList<SongItem>()
            }

            val songs = mutableListOf<SongItem>()
            parseVideoRenderers(json, songs)
            Log.d(TAG, "Parsed ${songs.size} songs")
            return@withContext songs.take(20)
        } catch (e: Exception) {
            Log.e(TAG, "Search failed", e)
            emptyList()
        }
    }

    private fun extractYtInitialData(html: String): JSONObject? {
        for (marker in MARKERS) {
            val startIdx = html.indexOf(marker)
            if (startIdx == -1) continue

            val jsonStart = startIdx + marker.length
            var depth = 0
            var i = jsonStart
            var inString = false
            var escaped = false
            while (i < html.length) {
                val c = html[i]
                if (escaped) {
                    escaped = false
                } else if (c == '\\') {
                    escaped = true
                } else if (c == '"') {
                    inString = !inString
                } else if (!inString) {
                    if (c == '{') depth++
                    if (c == '}') {
                        depth--
                        if (depth == 0) {
                            val jsonStr = html.substring(jsonStart, i + 1)
                            return try {
                                JSONObject(jsonStr)
                            } catch (e: Exception) {
                                Log.e(TAG, "JSON parse failed for marker '$marker'", e)
                                null
                            }
                        }
                    }
                }
                i++
            }
        }
        return null
    }

    private fun parseVideoRenderers(node: Any?, out: MutableList<SongItem>) {
        if (out.size >= 20) return
        when (node) {
            is JSONObject -> {
                if (node.has("videoRenderer")) {
                    val vr = node.getJSONObject("videoRenderer")
                    val videoId = vr.optString("videoId", "")
                    val title = vr.optJSONObject("title")
                        ?.optJSONArray("runs")
                        ?.optJSONObject(0)
                        ?.optString("text")
                        ?: ""
                    val byline = vr.optJSONObject("longBylineText")
                        ?.optJSONArray("runs")
                        ?.optJSONObject(0)
                        ?.optString("text")
                        ?: vr.optJSONObject("shortBylineText")
                            ?.optJSONArray("runs")
                            ?.optJSONObject(0)
                            ?.optString("text")
                        ?: "YouTube"

                    if (videoId.length == 11 && title.isNotBlank() &&
                        out.none { it.videoId == videoId }
                    ) {
                        out.add(
                            SongItem(
                                videoId = videoId,
                                title = title,
                                artist = byline,
                                thumbnailUrl = "https://i.ytimg.com/vi/$videoId/hqdefault.jpg"
                            )
                        )
                    }
                }
                node.keys().forEach { key -> parseVideoRenderers(node.opt(key), out) }
            }
            is JSONArray -> {
                for (i in 0 until node.length()) parseVideoRenderers(node.opt(i), out)
            }
        }
    }
}