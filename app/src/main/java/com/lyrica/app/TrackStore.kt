package com.lyrica.app

import android.content.Context

object TrackStore {
    private const val PREFS = "lyrica_track"

    fun save(
        context: Context,
        title: String,
        artist: String,
        lyrics: String,
        status: String = "Ищем текст песни…",
        source: String = ""
    ) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString("title", title)
            .putString("artist", artist)
            .putString("lyrics", lyrics)
            .putString("status", status)
            .putString("source", source)
            .apply()
    }

    fun title(context: Context) = get(context, "title", "Ожидание музыки")
    fun artist(context: Context) = get(context, "artist", "Включи музыку в любом плеере")
    fun lyrics(context: Context) = get(context, "lyrics", "Здесь появится текст песни")
    fun status(context: Context) = get(context, "status", "Ожидание музыки")
    fun source(context: Context) = get(context, "source", "")

    private fun get(context: Context, key: String, fallback: String) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(key, fallback) ?: fallback
}
