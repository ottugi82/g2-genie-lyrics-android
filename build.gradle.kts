// 루트 빌드 파일 — 플러그인 버전만 선언하고 모듈(app)에서 적용한다.
// AGP 8.7.3 은 Gradle 8.9+, JDK 17, compileSdk 35 를 지원한다.
plugins {
    id("com.android.application") version "8.7.3" apply false
    id("org.jetbrains.kotlin.android") version "2.0.21" apply false
}
