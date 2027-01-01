package com.b2world.g2genielyrics.companion

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * 로컬 WebSocket 서버(127.0.0.1:5288)를 유지하는 포그라운드 서비스.
 *  - 0.5초마다 최신 곡 상태(JSON)를 연결된 G2 앱에 보낸다.
 *  - 화면이 꺼져 있어도 Android 가 프로세스를 죽이지 않도록 포그라운드 알림을 띄운다.
 */
class CompanionService : Service() {

    companion object {
        const val ACTION_START = "com.b2world.g2genielyrics.companion.action.START"
        const val ACTION_STOP = "com.b2world.g2genielyrics.companion.action.STOP"
        private const val TAG = "G2GenieService"
        private const val CHANNEL_ID = "g2genie_sync"
        private const val NOTIFICATION_ID = 5288
        private const val TICK_MS = 500L

        @Volatile
        var isRunning: Boolean = false

        @Volatile
        var clientCount: Int = 0

        fun start(context: Context) {
            val intent = Intent(context, CompanionService::class.java).setAction(ACTION_START)
            ContextCompat.startForegroundService(context, intent)
        }

        fun stop(context: Context) {
            val intent = Intent(context, CompanionService::class.java).setAction(ACTION_STOP)
            try {
                context.startService(intent)
            } catch (e: Exception) {
                Log.w("G2GenieService", "stop via startService failed, calling stopService", e)
                context.stopService(Intent(context, CompanionService::class.java))
            }
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var server: LoopbackWebSocketServer? = null
    private var tickerJob: Job? = null

    @Volatile
    private var lastNotificationText: String = ""

    override fun onCreate() {
        super.onCreate()
        createChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            AppPrefs.setServerDesired(this, false)
            stopSelf()
            return START_NOT_STICKY
        }
        AppPrefs.setServerDesired(this, true)
        // targetSdk 35: 선언한 foregroundServiceType="mediaPlayback" 과 권한에 맞춰 시작한다.
        startForeground(
            NOTIFICATION_ID,
            buildNotification(getString(R.string.notif_idle_fmt, clientCount)),
            ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK,
        )
        startServerIfNeeded()
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        isRunning = false
        clientCount = 0
        tickerJob?.cancel()
        tickerJob = null
        try {
            server?.stop()
        } catch (e: Exception) {
            Log.w(TAG, "server stop failed", e)
        }
        server = null
        scope.cancel()
        super.onDestroy()
    }

    private fun startServerIfNeeded() {
        if (server != null) return
        val srv = LoopbackWebSocketServer(
            port = AppPrefs.PORT,
            host = AppPrefs.HOST,
            stateProvider = ::stateJson,
            onClientsChanged = { count ->
                clientCount = count
                updateNotification()
            },
        )
        try {
            srv.start()
        } catch (e: Exception) {
            Log.e(TAG, "failed to start loopback server on ${AppPrefs.HOST}:${AppPrefs.PORT}", e)
            stopSelf()
            return
        }
        server = srv
        isRunning = true
        updateNotification()
        tickerJob = scope.launch {
            while (isActive) {
                try {
                    srv.broadcast(stateJson())
                    updateNotification()
                } catch (e: Exception) {
                    Log.w(TAG, "tick failed", e)
                }
                delay(TICK_MS)
            }
        }
    }

    /** 지금 보낼 상태 JSON — 곡이 없으면 빈 제목(idle) 메시지 */
    private fun stateJson(): String {
        val snap = PlaybackStateStore.current()
        return snap?.toJson() ?: TrackSnapshot.idleJson()
    }

    private fun updateNotification() {
        val snap = PlaybackStateStore.current()
        val text = if (snap != null && snap.title.isNotBlank()) {
            val artistPart = if (snap.artist.isNotBlank()) " - ${snap.artist}" else ""
            val playPart = if (snap.isPlaying) "재생 중" else "일시정지"
            "${snap.title}$artistPart · $playPart"
        } else {
            getString(R.string.notif_idle_fmt, clientCount)
        }
        if (text == lastNotificationText) return
        lastNotificationText = text
        try {
            val nm = getSystemService(NotificationManager::class.java)
            nm.notify(NOTIFICATION_ID, buildNotification(text))
        } catch (e: Exception) {
            Log.w(TAG, "notification update failed", e)
        }
    }

    private fun buildNotification(text: String): Notification {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val openPending = PendingIntent.getActivity(
            this,
            0,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val stopPending = PendingIntent.getService(
            this,
            1,
            Intent(this, CompanionService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_music_note)
            .setContentTitle(getString(R.string.notif_title))
            .setContentText(text)
            .setContentIntent(openPending)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .addAction(R.drawable.ic_music_note, getString(R.string.notif_action_stop), stopPending)
            .build()
    }

    private fun createChannel() {
        val nm = getSystemService(NotificationManager::class.java)
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.channel_name),
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = getString(R.string.channel_desc)
            setShowBadge(false)
        }
        nm.createNotificationChannel(channel)
    }
}
