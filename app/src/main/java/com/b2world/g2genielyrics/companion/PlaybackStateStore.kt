package com.b2world.g2genielyrics.companion

/**
 * MediaListenerService 가 감지한 최신 곡 상태를 CompanionService 와 MainActivity 가
 * 함께 읽는 아주 작은 보관소. 프로세스 안에서만 존재한다.
 */
object PlaybackStateStore {
    @Volatile
    var snapshot: TrackSnapshot? = null
        private set

    fun update(value: TrackSnapshot?) {
        snapshot = value
    }

    fun current(): TrackSnapshot? = snapshot
}
