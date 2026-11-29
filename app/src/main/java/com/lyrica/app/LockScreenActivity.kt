package com.lyrica.app

import android.app.Activity
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager

/**
 * Полноэкранный экран текста. Показывается поверх экрана блокировки,
 * пока он открыт (setShowWhenLocked). Закрывается кнопкой «Назад».
 */
class LockScreenActivity : Activity() {

    private lateinit var lyricsView: LyricsView
    private val handler = Handler(Looper.getMainLooper())
    private var lastKey = ""

    private val poll = object : Runnable {
        override fun run() {
            refresh()
            handler.postDelayed(this, 400L)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        if (Build.VERSION.SDK_INT >= 27) {
            setShowWhenLocked(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED)
        }

        if (Build.VERSION.SDK_INT >= 30) {
            window.attributes = window.attributes.apply {
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            }
        } else if (Build.VERSION.SDK_INT >= 28) {
            window.attributes = window.attributes.apply {
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }

        lyricsView = LyricsView(this)
        lyricsView.positionProvider = { TrackStore.livePosition() }
        setContentView(lyricsView)
        hideSystemBars()
    }

    override fun onResume() {
        super.onResume()
        lyricsView.running = true
        lastKey = ""
        handler.post(poll)
    }

    override fun onPause() {
        handler.removeCallbacks(poll)
        lyricsView.running = false
        super.onPause()
    }

    private fun refresh() {
        lyricsView.mode = TrackStore.mode(this)
        val key = TrackStore.dataKey(this)
        if (key == lastKey) return
        lastKey = key
        val lines = TrackStore.lines(this)
        lyricsView.setTrack(
            title = TrackStore.title(this),
            artist = TrackStore.artist(this),
            cover = TrackStore.artwork(this),
            lines = if (lines.isEmpty()) listOf(LyricLine(-1L, TrackStore.status(this))) else lines
        )
    }

    private fun hideSystemBars() {
        if (Build.VERSION.SDK_INT >= 30) {
            window.setDecorFitsSystemWindows(false)
            window.insetsController?.let {
                it.hide(WindowInsets.Type.systemBars())
                it.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            }
        } else {
            @Suppress("DEPRECATION")
            window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
                View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
                View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION or
                View.SYSTEM_UI_FLAG_FULLSCREEN or
                View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
        }
    }
}
