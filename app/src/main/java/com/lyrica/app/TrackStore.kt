package com.lyrica.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.SystemClock
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream

/** Опорная точка позиции трека (живёт в памяти процесса). */
data class PositionAnchor(val positionMs: Long, val updatedAt: Long, val speed: Float, val playing: Boolean)

object TrackStore {
    private const val PREFS = "lyrica_track"
    private const val SETTINGS = "lyrica_settings"

    @Volatile var anchor: PositionAnchor? = null

    /** Текущая позиция трека в мс, с учётом прошедшего времени. */
    fun livePosition(): Long {
        val a = anchor ?: return 0L
        return if (a.playing && a.updatedAt > 0L) {
            a.positionMs + ((SystemClock.elapsedRealtime() - a.updatedAt) * a.speed).toLong()
        } else a.positionMs
    }

    fun mode(context: Context): Int =
        context.getSharedPreferences(SETTINGS, Context.MODE_PRIVATE).getInt("display_mode", 1)

    fun setMode(context: Context, mode: Int) {
        context.getSharedPreferences(SETTINGS, Context.MODE_PRIVATE).edit().putInt("display_mode", mode).apply()
    }

    /** Меняется, когда сменился трек, текст, статус или обложка. */
    fun dataKey(context: Context): String {
        val raw = get(context, "lyrics_json", "[]")
        val art = File(context.filesDir, ARTWORK_FILE)
        val stamp = if (art.exists()) art.lastModified() else 0L
        return "${title(context)}|${artist(context)}|${status(context)}|${raw.length}|${raw.hashCode()}|$stamp"
    }
    private const val ARTWORK_FILE = "lyrica_current_artwork.png"

    fun saveTrack(context: Context, title: String, artist: String, status: String = "Ищем текст песни…") {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString("title", title)
            .putString("artist", artist)
            .putString("status", status)
            .putString("source", "")
            .putString("lyrics_json", "[]")
            .putInt("current_index", 0)
            .apply()
    }

    fun saveLyrics(context: Context, lines: List<LyricLine>, status: String, source: String) {
        val array = JSONArray()
        lines.forEach { line ->
            array.put(JSONObject().put("time", line.timeMs).put("text", line.text))
        }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString("lyrics_json", array.toString())
            .putString("status", status)
            .putString("source", source)
            .putInt("current_index", 0)
            .apply()
    }

    fun saveArtwork(context: Context, bitmap: Bitmap?) {
        val file = File(context.filesDir, ARTWORK_FILE)
        if (bitmap == null) {
            file.delete()
            return
        }
        try {
            val maxSide = 640
            val scale = minOf(1f, maxSide.toFloat() / maxOf(bitmap.width, bitmap.height))
            val scaled = if (scale < 1f) Bitmap.createScaledBitmap(
                bitmap, (bitmap.width * scale).toInt().coerceAtLeast(1),
                (bitmap.height * scale).toInt().coerceAtLeast(1), true
            ) else bitmap
            FileOutputStream(file).use { scaled.compress(Bitmap.CompressFormat.PNG, 92, it) }
            if (scaled !== bitmap) scaled.recycle()
        } catch (_: Exception) {
            file.delete()
        }
    }

    fun artwork(context: Context): Bitmap? = try {
        val file = File(context.filesDir, ARTWORK_FILE)
        if (file.exists()) BitmapFactory.decodeFile(file.absolutePath) else null
    } catch (_: Exception) { null }

    fun title(context: Context) = get(context, "title", "Ожидание музыки")
    fun artist(context: Context) = get(context, "artist", "Включи музыку в любом плеере")
    fun status(context: Context) = get(context, "status", "Ожидание музыки")
    fun source(context: Context) = get(context, "source", "")

    fun lines(context: Context): List<LyricLine> {
        val raw = get(context, "lyrics_json", "[]")
        return try {
            val array = JSONArray(raw)
            (0 until array.length()).mapNotNull { index ->
                val item = array.optJSONObject(index) ?: return@mapNotNull null
                LyricLine(item.optLong("time", -1L), item.optString("text"))
            }
        } catch (_: Exception) { emptyList() }
    }

    fun indexAtPosition(context: Context, positionMs: Long): Int {
        val items = lines(context)
        if (items.isEmpty()) return 0
        if (items.first().timeMs < 0L) return 0
        var found = 0
        for (i in items.indices) {
            if (items[i].timeMs <= positionMs) found = i else break
        }
        return found
    }

    fun setCurrentIndex(context: Context, index: Int) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putInt("current_index", index).apply()
    }

    fun currentIndex(context: Context) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getInt("current_index", 0)

    private fun get(context: Context, key: String, fallback: String) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(key, fallback) ?: fallback
}
