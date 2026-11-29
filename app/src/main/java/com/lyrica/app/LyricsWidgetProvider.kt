package com.lyrica.app

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.widget.RemoteViews

class LyricsWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        ids.forEach { updateOne(context, manager, it) }
    }

    companion object {
        fun refreshAll(context: Context) {
            val manager = AppWidgetManager.getInstance(context)
            val component = ComponentName(context, LyricsWidgetProvider::class.java)
            manager.getAppWidgetIds(component).forEach { updateOne(context, manager, it) }
        }

        private fun updateOne(context: Context, manager: AppWidgetManager, id: Int) {
            val views = RemoteViews(context.packageName, R.layout.lyrics_widget)
            val lines = TrackStore.lines(context)
            val index = TrackStore.currentIndex(context).coerceIn(0, (lines.size - 1).coerceAtLeast(0))
            val current = lines.getOrNull(index)?.text ?: TrackStore.status(context)
            val previous = lines.getOrNull(index - 1)?.text.orEmpty()
            val next = lines.getOrNull(index + 1)?.text.orEmpty()

            views.setTextViewText(R.id.track_title, TrackStore.title(context))
            views.setTextViewText(R.id.track_artist, TrackStore.artist(context))
            views.setTextViewText(R.id.prev_lyric, previous)
            views.setTextViewText(R.id.current_lyric, current)
            views.setTextViewText(R.id.next_lyric, next)

            val artwork = TrackStore.artwork(context)
            if (artwork != null) views.setImageViewBitmap(R.id.album_art, artwork)
            else views.setImageViewResource(R.id.album_art, R.drawable.artwork_placeholder)

            manager.updateAppWidget(id, views)
        }
    }
}
