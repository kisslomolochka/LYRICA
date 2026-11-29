package com.lyrica.app

import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/** A single lyric line. timeMs == -1 means that the source has no timing. */
data class LyricLine(val timeMs: Long, val text: String)

data class LyricsResult(
    val lines: List<LyricLine>,
    val synced: Boolean,
    val source: String,
    val matchedTitle: String,
    val matchedArtist: String
)

object LyricsRepository {
    private const val BASE = "https://lrclib.net"
    private const val USER_AGENT = "LYRICA Android/0.3.0 (personal project)"
    private val timestampRegex = Regex("\\[(\\d{1,2}):(\\d{2})(?:\\.(\\d{1,3}))?]")

    fun find(title: String, artist: String, album: String?, durationMs: Long): LyricsResult? {
        if (title.isBlank() || artist.isBlank()) return null
        val durationSeconds = (durationMs / 1000L).takeIf { it in 1..3600 }
        if (durationSeconds != null) {
            val params = linkedMapOf("track_name" to title, "artist_name" to artist)
            if (!album.isNullOrBlank()) params["album_name"] = album
            params["duration"] = durationSeconds.toString()
            requestObject("$BASE/api/get?${query(params)}")
                ?.let { resultFromJson(it, title, artist) }?.let { return it }
        }

        val params = linkedMapOf("track_name" to title, "artist_name" to artist)
        val results = requestArray("$BASE/api/search?${query(params)}") ?: return null
        val candidates = (0 until results.length()).mapNotNull { results.optJSONObject(it) }
        val best = candidates.firstOrNull {
            it.optString("trackName").equals(title, true) &&
                it.optString("artistName").equals(artist, true)
        } ?: candidates.firstOrNull() ?: return null
        val id = best.optLong("id", -1L)
        if (id > 0) {
            requestObject("$BASE/api/get/$id")
                ?.let { resultFromJson(it, title, artist) }?.let { return it }
        }
        return resultFromJson(best, title, artist)
    }

    private fun resultFromJson(json: JSONObject, requestedTitle: String, requestedArtist: String): LyricsResult? {
        val synced = json.optString("syncedLyrics").takeUnless { it == "null" || it.isBlank() }
        val plain = json.optString("plainLyrics").takeUnless { it == "null" || it.isBlank() }
        val lines: List<LyricLine> = when {
            synced != null -> parseLrc(synced)
            plain != null -> plain.lines().map { LyricLine(-1L, it.trim()) }.filter { it.text.isNotEmpty() }
            else -> return null
        }
        if (lines.isEmpty()) return null
        return LyricsResult(
            lines = lines,
            synced = synced != null && lines.any { it.timeMs >= 0L },
            source = "LRCLIB",
            matchedTitle = json.optString("trackName", requestedTitle),
            matchedArtist = json.optString("artistName", requestedArtist)
        )
    }

    private fun parseLrc(raw: String): List<LyricLine> {
        val output = mutableListOf<LyricLine>()
        raw.lineSequence().forEach { rawLine ->
            val matches = timestampRegex.findAll(rawLine).toList()
            if (matches.isEmpty()) return@forEach
            val lyric = rawLine.replace(timestampRegex, "").trim()
            if (lyric.isEmpty()) return@forEach
            matches.forEach { match ->
                val minutes = match.groupValues[1].toLongOrNull() ?: 0L
                val seconds = match.groupValues[2].toLongOrNull() ?: 0L
                val fractionRaw = match.groupValues[3]
                val millis = when (fractionRaw.length) {
                    1 -> (fractionRaw.toLongOrNull() ?: 0L) * 100L
                    2 -> (fractionRaw.toLongOrNull() ?: 0L) * 10L
                    3 -> fractionRaw.toLongOrNull() ?: 0L
                    else -> 0L
                }
                output += LyricLine((minutes * 60L + seconds) * 1000L + millis, lyric)
            }
        }
        return output.sortedBy { it.timeMs }
    }

    private fun query(values: Map<String, String>) = values.entries.joinToString("&") {
        "${encode(it.key)}=${encode(it.value)}"
    }

    private fun encode(value: String) = URLEncoder.encode(value, Charsets.UTF_8.name())

    private fun requestObject(address: String): JSONObject? {
        val connection = open(address) ?: return null
        return try {
            if (connection.responseCode !in 200..299) return null
            JSONObject(connection.inputStream.bufferedReader().use { it.readText() })
        } catch (_: Exception) { null } finally { connection.disconnect() }
    }

    private fun requestArray(address: String): JSONArray? {
        val connection = open(address) ?: return null
        return try {
            if (connection.responseCode !in 200..299) return null
            JSONArray(connection.inputStream.bufferedReader().use { it.readText() })
        } catch (_: Exception) { null } finally { connection.disconnect() }
    }

    private fun open(address: String): HttpURLConnection? = try {
        (URL(address).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 8000
            readTimeout = 10000
            setRequestProperty("User-Agent", USER_AGENT)
            setRequestProperty("Accept", "application/json")
        }
    } catch (_: Exception) { null }
}
