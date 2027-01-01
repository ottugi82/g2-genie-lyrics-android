package com.b2world.g2genielyrics.companion

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.view.View
import android.widget.Button
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import java.util.Locale

/**
 * 보조 앱 메인 화면.
 *  1) 알림 접근 권한 상태 + 바로가기
 *  2) 로컬 서버(127.0.0.1:5288) 상태 + 시작/중지
 *  3) 현재 감지된 곡 정보 (제목·가수·재생시간·상태)
 *  4) 연동 대상 필터 (지니뮤직만 / 전체 미디어 앱)
 *  5) 배터리 최적화 제외 안내
 */
class MainActivity : AppCompatActivity() {

    private lateinit var tvNotificationStatus: TextView
    private lateinit var btnNotificationAccess: Button
    private lateinit var tvServiceStatus: TextView
    private lateinit var btnToggleServer: Button
    private lateinit var tvTrackTitle: TextView
    private lateinit var tvTrackMeta: TextView
    private lateinit var tvTrackState: TextView
    private lateinit var switchOnlyGenie: Switch
    private lateinit var tvBatteryStatus: TextView
    private lateinit var btnBattery: Button

    private val handler = Handler(Looper.getMainLooper())
    private val pollRunnable = object : Runnable {
        override fun run() {
            refreshUi()
            handler.postDelayed(this, POLL_MS)
        }
    }

    private val notificationPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted) {
                startCompanionService()
            } else {
                Toast.makeText(this, R.string.toast_notification_denied, Toast.LENGTH_LONG).show()
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        setContentView(R.layout.activity_main)

        val root = findViewById<View>(R.id.rootScroll)
        ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            view.updatePadding(
                left = bars.left,
                top = bars.top,
                right = bars.right,
                bottom = bars.bottom,
            )
            insets
        }

        tvNotificationStatus = findViewById(R.id.tvNotificationStatus)
        btnNotificationAccess = findViewById(R.id.btnNotificationAccess)
        tvServiceStatus = findViewById(R.id.tvServiceStatus)
        btnToggleServer = findViewById(R.id.btnToggleServer)
        tvTrackTitle = findViewById(R.id.tvTrackTitle)
        tvTrackMeta = findViewById(R.id.tvTrackMeta)
        tvTrackState = findViewById(R.id.tvTrackState)
        switchOnlyGenie = findViewById(R.id.switchOnlyGenie)
        tvBatteryStatus = findViewById(R.id.tvBatteryStatus)
        btnBattery = findViewById(R.id.btnBattery)

        btnNotificationAccess.setOnClickListener {
            try {
                startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
            } catch (e: Exception) {
                Toast.makeText(this, "알림 접근 설정을 열지 못했습니다.", Toast.LENGTH_LONG).show()
            }
        }

        btnToggleServer.setOnClickListener {
            if (CompanionService.isRunning) {
                CompanionService.stop(this)
                handler.postDelayed({ refreshUi() }, 350)
            } else {
                requestPermissionAndStartIfNeeded()
            }
        }

        switchOnlyGenie.isChecked = AppPrefs.onlyGenie(this)
        switchOnlyGenie.setOnCheckedChangeListener { _, checked ->
            AppPrefs.setOnlyGenie(this, checked)
        }

        btnBattery.setOnClickListener { onBatteryButtonClick() }

        refreshUi()
    }

    override fun onResume() {
        super.onResume()
        handler.removeCallbacks(pollRunnable)
        handler.post(pollRunnable)
    }

    override fun onPause() {
        handler.removeCallbacks(pollRunnable)
        super.onPause()
    }

    override fun onDestroy() {
        handler.removeCallbacks(pollRunnable)
        super.onDestroy()
    }

    private fun requestPermissionAndStartIfNeeded() {
        val needsNotificationPermission = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        if (needsNotificationPermission) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            startCompanionService()
        }
    }

    private fun startCompanionService() {
        try {
            CompanionService.start(this)
        } catch (e: Exception) {
            Toast.makeText(this, "로컬 서버를 시작하지 못했습니다: ${e.message}", Toast.LENGTH_LONG).show()
        }
        handler.postDelayed({ refreshUi() }, 350)
    }

    private fun isNotificationListenerEnabled(): Boolean =
        NotificationManagerCompat.getEnabledListenerPackages(this).contains(packageName)

    private fun isIgnoringBatteryOptimizations(): Boolean {
        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        return pm.isIgnoringBatteryOptimizations(packageName)
    }

    private fun onBatteryButtonClick() {
        if (isIgnoringBatteryOptimizations()) {
            openBatterySettings()
            return
        }
        try {
            startActivity(
                Intent(
                    Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                    Uri.parse("package:$packageName"),
                )
            )
        } catch (e: Exception) {
            openBatterySettings()
        }
    }

    private fun openBatterySettings() {
        try {
            startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
        } catch (e: Exception) {
            Toast.makeText(this, "배터리 설정을 열지 못했습니다. 설정 → 배터리에서 직접 제외해 주세요.", Toast.LENGTH_LONG).show()
        }
    }

    private fun refreshUi() {
        val accent = ContextCompat.getColor(this, R.color.accent)
        val danger = ContextCompat.getColor(this, R.color.danger)

        val listenerEnabled = isNotificationListenerEnabled()
        tvNotificationStatus.text = getString(if (listenerEnabled) R.string.permission_ok else R.string.permission_missing)
        tvNotificationStatus.setTextColor(if (listenerEnabled) accent else danger)
        btnNotificationAccess.text = getString(
            if (listenerEnabled) R.string.btn_permission_open else R.string.btn_permission_missing
        )

        val running = CompanionService.isRunning
        if (running) {
            tvServiceStatus.text = getString(R.string.server_running_fmt, CompanionService.clientCount)
            tvServiceStatus.setTextColor(accent)
        } else {
            tvServiceStatus.text = getString(R.string.server_stopped)
            tvServiceStatus.setTextColor(danger)
        }
        btnToggleServer.text = getString(if (running) R.string.btn_server_stop else R.string.btn_server_start)

        val ignoring = isIgnoringBatteryOptimizations()
        tvBatteryStatus.text = getString(if (ignoring) R.string.battery_ok else R.string.battery_missing)
        tvBatteryStatus.setTextColor(if (ignoring) accent else danger)
        btnBattery.text = getString(if (ignoring) R.string.btn_battery_open else R.string.btn_battery_on)

        val snap = PlaybackStateStore.current()
        if (snap == null || snap.title.isBlank()) {
            tvTrackTitle.text = getString(R.string.track_none_title)
            tvTrackMeta.text = getString(R.string.track_none_body)
            tvTrackState.text = ""
        } else {
            tvTrackTitle.text = snap.title
            val meta = listOf(snap.artist, snap.album).filter { it.isNotBlank() }.joinToString(" · ")
            tvTrackMeta.text = meta.ifEmpty { getString(R.string.track_no_artist) }
            val pos = snap.positionMsAt()
            val dur = snap.durationMs
            val play = if (snap.isPlaying) "▶ 재생 중" else "❚❚ 일시정지"
            val source = snap.sourceApp.ifBlank { "-" }
            tvTrackState.text = "$play · ${formatTime(pos)} / ${if (dur > 0L) formatTime(dur) else "--:--"} · $source"
        }
    }

    private fun formatTime(ms: Long): String {
        val totalSec = (ms.coerceAtLeast(0L) / 1000L)
        val h = totalSec / 3600L
        val m = (totalSec % 3600L) / 60L
        val s = totalSec % 60L
        return if (h > 0L) {
            String.format(Locale.KOREA, "%d:%02d:%02d", h, m, s)
        } else {
            String.format(Locale.KOREA, "%d:%02d", m, s)
        }
    }

    companion object {
        private const val POLL_MS = 500L
    }
}
