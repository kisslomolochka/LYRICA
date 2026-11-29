package com.lyrica.app

import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale

data class LyricsResult(
    val text: String,
    val synced: Boolean,
    val source: String,
    val matchedTitle: String,
    val matchedArtist: String
)

object LyricsRepository {
    private const val BASE = "https://lrclib.net"
    private const val USER_AGENT = "LYRICA Android/0.2.0 (personal project)"

    fun find(title: String, artist: String, album: String?, durationMs: Long): LyricsResult? {
        if (title.isBlank() || artist.isBlank()) return null

        val durationSeconds = (durationMs / 1000L).takeIf { it in 1..3600 }
        if (durationSeconds != null) {
            val params = linkedMapOf(
                "track_name" to title,
                "artist_name" to artist
            )
            if (!album.isNullOrBlank()) params["album_name"] = album
            params["duration"] = durationSeconds.toString()

            val exactUrl = "$BASE/api/get?${query(params)}"
            val exact = requestObject(exactUrl)
            exact?.let { resultFromJson(it, title, artist) }?.let { return it }
        }

        // Fallback: search by title and artist if an exact duration match was unavailable.
        val searchParams = linkedMapOf(
            "track_name" to title,
            "artist_name" to artist
        )
        val results = requestArray("$BASE/api/search?${query(searchParams)}") ?: return null
        val candidates = (0 until results.length()).mapNotNull { index ->
            results.optJSONObject(index)
        }

        val best = candidates.firstOrNull { item ->
            item.optString("trackName").equals(title, ignoreCase = true) &&
                item.optString("artistName").equals(artist, ignoreCase = true)
        } ?: candidates.firstOrNull() ?: return null

        val id = best.optLong("id", -1L)
        if (id > 0) {
            val full = requestObject("$BASE/api/get/$id")
            full?.let { resultFromJson(it, title, artist) }?.let { return it }
        }
        return resultFromJson(best, title, artist)
    }

    private fun resultFromJson(
        json: JSONObject,
        requestedTitle: String,
        requestedArtist: String
    ): LyricsResult? {
        val synced = json.optString("syncedLyrics").takeUnless { it == "null" || it.isBlank() }
        val plain = json.optString("plainLyrics").takeUnless { it == "null" || it.isBlank() }

        val text = when {
            synced != null -> synced.lines().mapNotNull { line ->
                // Convert [mm:ss.xx] lyric lines to readable text for the widget.
                val cleaned = line.replace(Regex("^\\s*\\[[0-9:.]+]\\s*"), "").trim()
                cleaned.takeIf { it.isNotEmpty() }
            }.joinToString("\n")
            plain != null -> plain
            else -> return null
        }

        return LyricsResult(
            text = text,
            synced = synced != null,
            source = "LRCLIB",
            matchedTitle = json.optString("trackName", requestedTitle),
            matchedArtist = json.optString("artistName", requestedArtist)
        )
    }

    private fun query(values: Map<String, String>): String =
        values.entries.joinToString("&") {
            "${encode(it.key)}=${encode(it.value)}"
        }

    private fun encode(value: String): String =
        URLEncoder.encode(value, Charsets.UTF_8.name())

    private fun requestObject(address: String): JSONObject? {
        val connection = open(address) ?: return null
        return try {
            if (connection.responseCode !in 200..299) return null
            JSONObject(connection.inputStream.bufferedReader().use { it.readText() })
        } catch (_: Exception) {
            null
        } finally {
            connection.disconnect()
        }
    }

    private fun requestArray(address: String): JSONArray? {
        val connection = open(address) ?: return null
        return try {
            if (connection.responseCode !in 200..299) return null
            JSONArray(connection.inputStream.bufferedReader().use { it.readText() })
        } catch (_: Exception) {
            null
        } finally {
            connection.disconnect()
        }
    }

    private fun open(address: String): HttpURLConnection? {
        return try {
            (URL(address).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 8000
                readTimeout = 10000
                setRequestProperty("User-Agent", USER_AGENT)
                setRequestProperty("Accept", "application/json")
            }
        } catch (_: Exception) {
            null
        }
    }
}
