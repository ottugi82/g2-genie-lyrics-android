package com.b2world.g2genielyrics.companion

import android.content.ComponentName
import android.content.Context
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSession
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log

/**
 * 알림 접근 권한(NotificationListenerService)으로 안드로이드의 활성 미디어 세션을 살펴보고,
 * 지니뮤직(또는 설정에 따라 허용한 미디어 앱)의 곡 상태를 읽어 PlaybackStateStore 에 올린다.
 *
 * 읽는 값: 제목·가수·앨범·길이(메타데이터), 재생 상태·위치·배속(PlaybackState)뿐.
 * 녹음, 오디오 캡처, 지니뮤직 계정 접근은 하지 않는다.
 */
class MediaListenerService : NotificationListenerService() {

    private data class AttachedSession(
        val controller: MediaController,
        val callback: MediaController.Callback,
    )

    private data class Scored(
        val snapshot: TrackSnapshot,
        val isGenie: Boolean,
        val lastPositionUpdateMs: Long,
    )

    private lateinit var sessionManager: MediaSessionManager
    private val mainHandler = Handler(Looper.getMainLooper())
    private val attached = mutableListOf<AttachedSession>()
    private var sessionsListener: MediaSessionManager.OnActiveSessionsChangedListener? = null

    private val componentName: ComponentName
        get() = ComponentName(this, MediaListenerService::class.java)

    override fun onCreate() {
        super.onCreate()
        sessionManager = getSystemService(Context.MEDIA_SESSION_SERVICE) as MediaSessionManager
    }

    override fun onListenerConnected() {
        super.onListenerConnected()
        Log.i(TAG, "notification listener connected")
        attachSessionWatcher()
        refreshSessions()
    }

    override fun onListenerDisconnected() {
        Log.i(TAG, "notification listener disconnected")
        detachSessionWatcher()
        detachAll()
        PlaybackStateStore.update(null)
        super.onListenerDisconnected()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        // 지니뮤직이 알림(재생 상태)을 갱신할 때도 세션을 다시 확인한다.
        refreshSessions()
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification?) {
        refreshSessions()
    }

    override fun onDestroy() {
        detachSessionWatcher()
        detachAll()
        super.onDestroy()
    }

    // ───────────────────────────── 세션 감시 ─────────────────────────────

    private fun attachSessionWatcher() {
        if (sessionsListener != null) return
        val listener = MediaSessionManager.OnActiveSessionsChangedListener { refreshSessions() }
        sessionsListener = listener
        try {
            sessionManager.addOnActiveSessionsChangedListener(listener, componentName)
        } catch (e: SecurityException) {
            Log.w(TAG, "notification listener permission missing", e)
            sessionsListener = null
        }
    }

    private fun detachSessionWatcher() {
        val listener = sessionsListener ?: return
        sessionsListener = null
        try {
            sessionManager.removeOnActiveSessionsChangedListener(listener)
        } catch (e: Exception) {
            Log.w(TAG, "remove session listener failed", e)
        }
    }

    private fun detachAll() {
        for (a in attached) {
            try {
                a.controller.unregisterCallback(a.callback)
            } catch (_: Exception) {
            }
        }
        attached.clear()
    }

    @Synchronized
    private fun refreshSessions() {
        val tokens: List<MediaSession.Token> = try {
            sessionManager.getActiveSessions(componentName)
        } catch (e: SecurityException) {
            Log.w(TAG, "cannot read active sessions (permission?)", e)
            return
        }

        // 허용된 패키지의 세션만 남긴다 (MediaController.packageName 으로 확인).
        val allowed: List<MediaController> = tokens
            .map { token -> MediaController(this, token) }
            .filter { controller -> AppPrefs.isAllowedPackage(this, controller.packageName) }

        // 사라진 세션은 정리
        val it = attached.iterator()
        while (it.hasNext()) {
            val a = it.next()
            val stillThere = allowed.any { it.sessionToken == a.controller.sessionToken }
            if (!stillThere) {
                try {
                    a.controller.unregisterCallback(a.callback)
                } catch (_: Exception) {
                }
                it.remove()
            }
        }

        // 새 세션에 콜백 등록
        for (controller in allowed) {
            if (attached.none { it.controller.sessionToken == controller.sessionToken }) {
                val callback = object : MediaController.Callback() {
                    override fun onPlaybackStateChanged(state: PlaybackState?) = publishFromSessions()
                    override fun onMetadataChanged(metadata: MediaMetadata?) = publishFromSessions()
                    override fun onSessionDestroyed() = refreshSessions()
                }
                try {
                    controller.registerCallback(callback, mainHandler)
                } catch (e: Exception) {
                    Log.w(TAG, "registerCallback failed for ${controller.packageName}", e)
                    continue
                }
                attached.add(AttachedSession(controller, callback))
            }
        }

        publishFromSessions()
    }

    @Synchronized
    private fun publishFromSessions() {
        val nowElapsed = SystemClock.elapsedRealtime()
        val nowWall = System.currentTimeMillis()
        val results = attached.mapNotNull { readSnapshot(it.controller, nowElapsed, nowWall) }
        if (results.isEmpty()) {
            PlaybackStateStore.update(null)
            return
        }
        // 재생 중인 세션 우선 → 지니뮤직 우선 → 최근 갱신 순
        val best = results.sortedWith(
            compareByDescending<Scored> { it.snapshot.isPlaying }
                .thenByDescending { it.isGenie }
                .thenByDescending { it.lastPositionUpdateMs }
        ).first().snapshot
        PlaybackStateStore.update(best)
    }

    @Suppress("DEPRECATION")
    private fun readSnapshot(controller: MediaController, nowElapsed: Long, nowWall: Long): Scored? {
        val metadata = try {
            controller.metadata
        } catch (_: Exception) {
            null
        } ?: return null

        val rawTitle = metadata.getString(MediaMetadata.METADATA_KEY_TITLE)
            ?: metadata.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE)
            ?: return null
        val title = clean(rawTitle, 200)
        if (title.isEmpty()) return null

        val rawArtist = metadata.getString(MediaMetadata.METADATA_KEY_ARTIST)
            ?: metadata.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST)
            ?: metadata.getString(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE)
            ?: ""
        val artist = clean(rawArtist, 200)
        val album = clean(metadata.getString(MediaMetadata.METADATA_KEY_ALBUM) ?: "", 200)
        val rawDuration = metadata.getLong(MediaMetadata.METADATA_KEY_DURATION)
        val durationMs = if (rawDuration > 0L) rawDuration else 0L

        val pb = try {
            controller.playbackState
        } catch (_: Exception) {
            null
        }
        val state = pb?.state ?: PlaybackState.STATE_NONE
        val isPlaying = state == PlaybackState.STATE_PLAYING
        val speed = pb?.playbackSpeed?.let { if (it > 0f && it <= 4f) it else 1f } ?: 1f
        val rawPos = pb?.position?.coerceAtLeast(0L) ?: 0L
        val lastUpdate = pb?.lastPositionUpdateTime ?: 0L

        // PlaybackState.position 은 lastPositionUpdateTime 시점의 위치다.
        // 지금(elapsedRealtime) 기준 위치로 환산해 앵커로 저장한다.
        val elapsedSinceUpdate = if (lastUpdate > 0L && lastUpdate <= nowElapsed) nowElapsed - lastUpdate else 0L
        val anchorPos = rawPos + if (isPlaying) (elapsedSinceUpdate * speed).toLong() else 0L
        val clampedAnchor = if (durationMs > 0L) anchorPos.coerceAtMost(durationMs) else anchorPos

        val packageName = try {
            controller.packageName ?: ""
        } catch (_: Exception) {
            ""
        }

        val snapshot = TrackSnapshot(
            title = title,
            artist = artist,
            album = album,
            durationMs = durationMs,
            anchorPositionMs = clampedAnchor.coerceAtLeast(0L),
            anchorElapsedRealtimeMs = nowElapsed,
            isPlaying = isPlaying,
            sourceApp = packageName,
            updatedAtMs = nowWall,
            playbackSpeed = speed,
        )
        return Scored(
            snapshot = snapshot,
            isGenie = packageName == AppPrefs.GENIE_PACKAGE,
            lastPositionUpdateMs = lastUpdate,
        )
    }

    private fun clean(value: String, maxLength: Int): String =
        value.replace(Regex("\\s+"), " ").trim().take(maxLength)

    companion object {
        private const val TAG = "G2GenieListener"
    }
}
