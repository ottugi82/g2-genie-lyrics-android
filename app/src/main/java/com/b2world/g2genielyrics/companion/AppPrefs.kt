package com.b2world.g2genielyrics.companion

import android.content.Context
import android.content.SharedPreferences

/**
 * 로컬 설정 — 모두 이 기기의 SharedPreferences 에만 저장한다.
 *  - onlyGenie: true(기본)면 지니뮤직(com.ktmusic.geniemusic)만 연동, false면 모든 미디어 앱 허용
 *  - serverDesired: 사용자가 로컬 서버 시작을 원했는지 (앱 재시작 후 상태 표시용)
 */
object AppPrefs {
    const val HOST = "127.0.0.1"
    const val PORT = 5288
    const val GENIE_PACKAGE = "com.ktmusic.geniemusic"

    private const val PREFS_NAME = "g2_genie_companion_prefs"
    private const val KEY_ONLY_GENIE = "only_genie"
    private const val KEY_SERVER_DESIRED = "server_desired"

    private fun prefs(context: Context): SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun onlyGenie(context: Context): Boolean = prefs(context).getBoolean(KEY_ONLY_GENIE, true)

    fun setOnlyGenie(context: Context, value: Boolean) {
        prefs(context).edit().putBoolean(KEY_ONLY_GENIE, value).apply()
    }

    fun isServerDesired(context: Context): Boolean = prefs(context).getBoolean(KEY_SERVER_DESIRED, false)

    fun setServerDesired(context: Context, value: Boolean) {
        prefs(context).edit().putBoolean(KEY_SERVER_DESIRED, value).apply()
    }

    /** 이 패키지의 미디어 세션을 읽어도 되는지 */
    fun isAllowedPackage(context: Context, packageName: String?): Boolean {
        if (packageName.isNullOrEmpty()) return false
        if (packageName == context.packageName) return false
        if (packageName == "com.android.systemui") return false
        return if (onlyGenie(context)) packageName == GENIE_PACKAGE else true
    }
}
