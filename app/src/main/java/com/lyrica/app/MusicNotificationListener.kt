package com.lyrica.app

import android.content.ComponentName
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.os.Handler
import android.os.Looper
import android.service.notification.NotificationListenerService
import android.util.Log
import java.util.concurrent.Executors

class MusicNotificationListener : NotificationListenerService() {
    private var manager: MediaSessionManager? = null
    private var activeController: MediaController? = null
    private val handler = Handler(Looper.getMainLooper())
    private val networkExecutor = Executors.newSingleThreadExecutor()
    @Volatile private var lastLookupKey: String = ""

    private val sessionsChanged =
        MediaSessionManager.OnActiveSessionsChangedListener { controllers ->
            selectController(controllers.orEmpty())
        }

    private val callback = object : MediaController.Callback() {
        override fun onMetadataChanged(metadata: MediaMetadata?) {
            updateFromController()
        }

        override fun onPlaybackStateChanged(state: android.media.session.PlaybackState?) {
            updateFromController()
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
                sessionsChanged,
                ComponentName(this, MusicNotificationListener::class.java)
            )
        } catch (e: SecurityException) {
            Log.e("LYRICA", "Не удалось получить активные медиасессии", e)
        }
    }

    override fun onListenerDisconnected() {
        try { manager?.removeOnActiveSessionsChangedListener(sessionsChanged) } catch (_: Exception) {}
        activeController?.unregisterCallback(callback)
        activeController = null
        super.onListenerDisconnected()
    }

    override fun onDestroy() {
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
        val selected = controllers.firstOrNull { it.playbackState?.state == 3 }
            ?: controllers.firstOrNull()
        if (selected?.sessionToken == activeController?.sessionToken) {
            updateFromController()
            return
        }
        activeController?.unregisterCallback(callback)
        activeController = selected
        activeController?.registerCallback(callback, handler)
        updateFromController()
    }

    private fun updateFromController() {
        val controller = activeController
        val metadata = controller?.metadata
        val title = metadata?.getString(MediaMetadata.METADATA_KEY_TITLE)
            ?: "Ожидание музыки"
        val artist = metadata?.getString(MediaMetadata.METADATA_KEY_ARTIST)
            ?: controller?.packageName
            ?: "Включи музыку"
        val album = metadata?.getString(MediaMetadata.METADATA_KEY_ALBUM)
        val duration = metadata?.getLong(MediaMetadata.METADATA_KEY_DURATION) ?: 0L

        if (title == "Ожидание музыки" || artist.isBlank()) {
            TrackStore.save(this, title, artist, "Включи музыку в любом плеере", "Ожидаем воспроизведение")
            LyricsWidgetProvider.refreshAll(this)
            return
        }

        val key = "$title|$artist|$album|$duration"
        if (key == lastLookupKey) return
        lastLookupKey = key

        TrackStore.save(
            this, title, artist,
            "Ищем текст песни в интернете…",
            "Ищем текст песни в LRCLIB…"
        )
        LyricsWidgetProvider.refreshAll(this)

        networkExecutor.execute {
            val result = LyricsRepository.find(title, artist, album, duration)
            if (result != null) {
                TrackStore.save(
                    this,
                    title,
                    artist,
                    result.text,
                    if (result.synced) "Найден синхронизированный текст" else "Найден текст без синхронизации",
                    result.source
                )
            } else {
                TrackStore.save(
                    this,
                    title,
                    artist,
                    "Текст пока не найден. Можно будет добавить ручной поиск в следующей версии.",
                    "Текст не найден"
                )
            }
            handler.post { LyricsWidgetProvider.refreshAll(this) }
        }
    }
}
