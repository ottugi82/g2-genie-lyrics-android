package com.b2world.g2genielyrics.companion

import android.os.SystemClock
import org.json.JSONObject

/**
 * 어느 한 시점의 곡 상태. 재생 위치는 "앵커 시각(elapsedRealtime)의 위치"로 저장하고,
 * 보낼 때마다 경과 시간 × 배속으로 계산한다.
 *
 * G2 지니 가사 앱이 받는 JSON 필드와 1:1 로 맞춘다.
 */
data class TrackSnapshot(
    val title: String,
    val artist: String,
    val album: String,
    val durationMs: Long,
    val anchorPositionMs: Long,
    val anchorElapsedRealtimeMs: Long,
    val isPlaying: Boolean,
    val sourceApp: String,
    val updatedAtMs: Long,
    val playbackSpeed: Float,
) {
    /** 지금 시각(elapsedRealtime) 기준 재생 위치(ms) */
    fun positionMsAt(nowElapsedRealtimeMs: Long = SystemClock.elapsedRealtime()): Long {
        val elapsed = (nowElapsedRealtimeMs - anchorElapsedRealtimeMs).coerceAtLeast(0L)
        val speed = if (playbackSpeed > 0f && playbackSpeed <= 4f) playbackSpeed else 1f
        val raw = if (isPlaying) anchorPositionMs + (elapsed * speed).toLong() else anchorPositionMs
        var pos = raw.coerceAtLeast(0L)
        if (durationMs > 0L) pos = pos.coerceAtMost(durationMs)
        return pos
    }

    fun toJson(nowElapsedRealtimeMs: Long = SystemClock.elapsedRealtime()): String {
        val o = JSONObject()
        o.put("title", title)
        o.put("artist", artist)
        o.put("album", album)
        o.put("durationMs", durationMs)
        o.put("positionMs", positionMsAt(nowElapsedRealtimeMs))
        o.put("isPlaying", isPlaying)
        o.put("sourceApp", sourceApp)
        o.put("updatedAtMs", updatedAtMs)
        o.put("playbackSpeed", playbackSpeed.toDouble())
        return o.toString()
    }

    companion object {
        /** 재생 중인 곡이 없을 때 보내는 메시지 (G2 앱은 빈 제목을 idle 로 해석한다) */
        fun idleJson(updatedAtMs: Long = System.currentTimeMillis()): String {
            val o = JSONObject()
            o.put("title", "")
            o.put("artist", "")
            o.put("album", "")
            o.put("durationMs", 0L)
            o.put("positionMs", 0L)
            o.put("isPlaying", false)
            o.put("sourceApp", "")
            o.put("updatedAtMs", updatedAtMs)
            o.put("playbackSpeed", 1.0)
            return o.toString()
        }
    }
}
