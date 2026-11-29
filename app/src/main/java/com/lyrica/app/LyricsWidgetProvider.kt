package com.lyrica.app

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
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
            if (artwork != null) {
                views.setImageViewBitmap(R.id.album_art, artwork)
                views.setImageViewBitmap(R.id.gradient_background, createArtworkGradient(artwork))
            } else {
                views.setImageViewResource(R.id.album_art, R.drawable.artwork_placeholder)
                views.setImageViewBitmap(
                    R.id.gradient_background,
                    createGradientBitmap(Color.rgb(91, 47, 72), Color.rgb(30, 29, 48))
                )
            }

            manager.updateAppWidget(id, views)
        }

        /**
         * App widgets are rendered by the launcher through RemoteViews. We use a
         * generated gradient image rather than unsupported custom view animations.
         */
        private fun createArtworkGradient(artwork: Bitmap): Bitmap {
            val stepX = (artwork.width / 24).coerceAtLeast(1)
            val stepY = (artwork.height / 24).coerceAtLeast(1)
            var bestA = Color.rgb(112, 63, 100)
            var bestB = Color.rgb(43, 48, 78)
            var scoreA = -1f
            var scoreB = -1f
            var hsvA = FloatArray(3)

            for (y in 0 until artwork.height step stepY) {
                for (x in 0 until artwork.width step stepX) {
                    val color = artwork.getPixel(x, y)
                    val hsv = FloatArray(3)
                    Color.colorToHSV(color, hsv)
                    val score = hsv[1] * (0.35f + hsv[2] * 0.65f)
                    if (score > scoreA) {
                        scoreB = scoreA
                        bestB = bestA
                        scoreA = score
                        bestA = color
                        hsvA = hsv
                    } else if (score > scoreB && kotlin.math.abs(hsv[0] - hsvA[0]) > 28f) {
                        scoreB = score
                        bestB = color
                    }
                }
            }

            return createGradientBitmap(darken(bestA, 0.48f), darken(bestB, 0.34f))
        }

        private fun darken(color: Int, factor: Float): Int = Color.rgb(
            (Color.red(color) * factor).toInt().coerceIn(0, 255),
            (Color.green(color) * factor).toInt().coerceIn(0, 255),
            (Color.blue(color) * factor).toInt().coerceIn(0, 255)
        )

        private fun createGradientBitmap(start: Int, end: Int): Bitmap {
            val width = 480
            val height = 320
            val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG)
            paint.shader = LinearGradient(
                0f, 0f, width.toFloat(), height.toFloat(),
                start, end, Shader.TileMode.CLAMP
            )
            canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)
            return bitmap
        }
    }
}
