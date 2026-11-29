package com.lyrica.app

import android.content.ComponentName
import android.graphics.Bitmap
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.service.notification.NotificationListenerService
import android.util.Log
import java.util.concurrent.Executors

class MusicNotificationListener : NotificationListenerService() {
    companion object {
        /** Как часто перерисовывать виджет (мс). Меньше = плавнее, но больше расход батареи. */
        private const val WIDGET_FRAME_MS = 250L
    }

    private var manager: MediaSessionManager? = null
    private var activeController: MediaController? = null
    private val handler = Handler(Looper.getMainLooper())
    private val networkExecutor = Executors.newSingleThreadExecutor()
    @Volatile private var lastLookupKey = ""
    @Volatile private var activeTrackKey = ""
    private var lastDisplayedLine = -1

    private val ticker = object : Runnable {
        override fun run() {
            updateLyricPosition()
            handler.postDelayed(this, 500L)
        }
    }

    // Виджет не умеет анимироваться сам, поэтому перерисовываем его картинку несколько раз в секунду,
    // пока играет музыка и экран включён.
    private val widgetTicker = object : Runnable {
        override fun run() {
            val pm = getSystemService(POWER_SERVICE) as PowerManager
            if (pm.isInteractive && TrackStore.anchor?.playing == true && LyricsWidgetProvider.hasWidgets(this@MusicNotificationListener)) {
                LyricsWidgetProvider.refreshAll(this@MusicNotificationListener)
            }
            handler.postDelayed(this, WIDGET_FRAME_MS)
        }
    }

    private val sessionsChanged = MediaSessionManager.OnActiveSessionsChangedListener { controllers ->
        selectController(controllers.orEmpty())
    }

    private val callback = object : MediaController.Callback() {
        override fun onMetadataChanged(metadata: MediaMetadata?) = updateFromController()
        override fun onPlaybackStateChanged(state: android.media.session.PlaybackState?) {
            updateFromController()
            updateLyricPosition()
        }
        override fun onSessionDestroyed() {
            activeController = null
            refreshSessions()
        }
    }

    override fun onListenerConnected() {
        super.onListenerConnected()
        manager = getSystemService(MEDIA_SESSION_SERVICE) as MediaSessionManager
        refreshSessions()
        try {
            manager?.addOnActiveSessionsChangedListener(
                sessionsChanged, ComponentName(this, MusicNotificationListener::class.java)
            )
        } catch (e: SecurityException) {
            Log.e("LYRICA", "Не удалось получить активные медиасессии", e)
        }
        handler.removeCallbacks(ticker)
        handler.post(ticker)
        handler.removeCallbacks(widgetTicker)
        handler.post(widgetTicker)
    }

    override fun onListenerDisconnected() {
        handler.removeCallbacks(ticker)
        handler.removeCallbacks(widgetTicker)
        try { manager?.removeOnActiveSessionsChangedListener(sessionsChanged) } catch (_: Exception) { }
        activeController?.unregisterCallback(callback)
        activeController = null
        super.onListenerDisconnected()
    }

    override fun onDestroy() {
        handler.removeCallbacks(ticker)
        handler.removeCallbacks(widgetTicker)
        networkExecutor.shutdown()
        super.onDestroy()
    }

    private fun refreshSessions() {
        try {
            val controllers = manager?.getActiveSessions(
                ComponentName(this, MusicNotificationListener::class.java)
            ).orEmpty()
            selectController(controllers)
        } catch (e: SecurityException) {
            Log.e("LYRICA", "Нет разрешения на чтение медиасессий", e)
        }
    }

    private fun selectController(controllers: List<MediaController>) {
        val selected = controllers.firstOrNull {
            it.playbackState?.state == android.media.session.PlaybackState.STATE_PLAYING
        } ?: controllers.firstOrNull()
        if (selected?.sessionToken == activeController?.sessionToken) {
            updateFromController()
            return
        }
        activeController?.unregisterCallback(callback)
        activeController = selected
        activeController?.registerCallback(callback, handler)
        lastLookupKey = ""
        updateFromController()
    }

    private fun updateFromController() {
        val controller = activeController
        val metadata = controller?.metadata
        val title = metadata?.getString(MediaMetadata.METADATA_KEY_TITLE)?.takeIf { it.isNotBlank() }
            ?: "Ожидание музыки"
        val artist = metadata?.getString(MediaMetadata.METADATA_KEY_ARTIST)?.takeIf { it.isNotBlank() }
            ?: controller?.packageName ?: "Включи музыку"
        val album = metadata?.getString(MediaMetadata.METADATA_KEY_ALBUM)
        val duration = metadata?.getLong(MediaMetadata.METADATA_KEY_DURATION) ?: 0L

        if (title == "Ожидание музыки") {
            activeTrackKey = ""
            TrackStore.saveTrack(this, title, artist, "Включи музыку в любом плеере")
            TrackStore.saveArtwork(this, null)
            lastDisplayedLine = -1
            LyricsWidgetProvider.refreshAll(this)
            return
        }

        val key = "$title|$artist|$album|$duration"
        val bitmap = readArtwork(metadata)
        if (bitmap != null) {
            TrackStore.saveArtwork(this, bitmap)
        } else if (key != lastLookupKey) {
            TrackStore.saveArtwork(this, null)
        }

        if (key == lastLookupKey) {
            updateLyricPosition()
            return
        }

        lastLookupKey = key
        activeTrackKey = key
        lastDisplayedLine = -1
        TrackStore.saveTrack(this, title, artist, "Ищем текст песни в LRCLIB…")
        LyricsWidgetProvider.refreshAll(this)

        networkExecutor.execute {
            val result = LyricsRepository.find(title, artist, album, duration)
            if (activeTrackKey != key) return@execute
            if (result != null) {
                TrackStore.saveLyrics(
                    this, result.lines,
                    if (result.synced) "Синхронизированный текст" else "Текст без синхронизации",
                    result.source
                )
            } else {
                TrackStore.saveLyrics(
                    this, listOf(LyricLine(-1L, "Текст песни не найден")),
                    "Текст не найден", ""
                )
            }
            lastDisplayedLine = -1
            handler.post {
                updateLyricPosition()
                LyricsWidgetProvider.refreshAll(this)
            }
        }
    }

    private fun readArtwork(metadata: MediaMetadata?): Bitmap? {
        if (metadata == null) return null
        return try {
            metadata.getBitmap(MediaMetadata.METADATA_KEY_ART)
                ?: metadata.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
                ?: metadata.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON)
        } catch (e: Exception) {
            Log.w("LYRICA", "Не удалось получить обложку", e)
            null
        }
    }

    private fun updateLyricPosition() {
        val state = activeController?.playbackState ?: return
        TrackStore.anchor = PositionAnchor(
            state.position,
            state.lastPositionUpdateTime,
            state.playbackSpeed,
            state.state == android.media.session.PlaybackState.STATE_PLAYING
        )
        val position = if (state.state == android.media.session.PlaybackState.STATE_PLAYING &&
            state.lastPositionUpdateTime > 0L) {
            state.position + ((SystemClock.elapsedRealtime() - state.lastPositionUpdateTime) * state.playbackSpeed).toLong()
        } else state.position

        val index = TrackStore.indexAtPosition(this, position.coerceAtLeast(0L))
        if (index != lastDisplayedLine) {
            lastDisplayedLine = index
            TrackStore.setCurrentIndex(this, index)
            LyricsWidgetProvider.refreshAll(this)
        }
    }
}
