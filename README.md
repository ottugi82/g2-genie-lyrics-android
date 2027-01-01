# 🎵 G2 지니 가사 연동 — 안드로이드 보조 앱 (`g2-genie-lyrics-android`)

**G2 지니 가사** Even Hub 앱(`com.b2world.g2genielyrics`)과 함께 쓰는 아주 작은 **안드로이드 보조 앱**입니다.
지니뮤직 앱이 재생 중일 때 안드로이드의 **미디어 세션**(제목·가수·앨범·길이·재생 위치·재생 여부)만 읽어, **이 휴대폰 안(`127.0.0.1:5288`)** 의 로컬 WebSocket 서버로 0.5초마다 보내 줍니다. Even Hub 앱이 이 정보를 받아 LRCLIB에서 동기화 가사를 찾아 G2 안경에 띄웁니다.

- **녹음 없음 · 오디오 캡처 없음 · 지니뮤직 계정 로그인 없음 · 외부 서버 전송 없음** (모든 통신은 `127.0.0.1` 루프백)
- Kotlin · Android 10+ (minSdk 29, targetSdk 35, compileSdk 35) · 외부 서버 라이브러리 없이 순수 Kotlin WebSocket 서버
- 패키지: `com.b2world.g2genielyrics.companion` · 버전 `0.1.0`

> **이 zip 에는 APK 파일이 들어 있지 않습니다.** 이 저장소의 소스는 Android Studio 또는 아래 **GitHub Actions** 로 빌드해 APK를 만듭니다. (소스를 준비한 환경에는 JDK·Android SDK 가 없어 APK를 직접 컴파일하지 못했습니다.)

---

## 1. APK 만드는 두 가지 방법

### 방법 A — GitHub Actions 로 자동 빌드 (권장, PC에 Android Studio 없어도 됨)

1. GitHub에서 새 저장소(비공개 Private 권장)를 만듭니다.
2. 이 zip 을 풀어 **폴더 내용을 저장소 루트에 그대로** 올립니다 (`settings.gradle.kts`, `build.gradle.kts`, `app/`, `.github/` 가 루트에 오도록).
   ```bash
   cd g2-genie-lyrics-android
   git init -b main
   git add .
   git commit -m "G2 지니 가사 연동 보조 앱"
   git remote add origin https://github.com/<계정>/<저장소>.git
   git push -u origin main
   ```
   > `.github/workflows/build-apk.yml` 이 함께 올라가야 합니다. 파일 탐색기에 `.github` 폴더가 보이지 않으면 숨김 파일 표시를 켜세요.
3. 저장소의 **Actions** 탭 → **Build Debug APK** 워크플로가 자동으로 실행됩니다(또는 **Run workflow** 로 직접 실행).
4. 실행이 끝나면(약 2~5분) 그 실행 화면 맨 아래 **Artifacts** 에서 **`g2-genie-lyrics-companion-debug-apk`** 를 내려받습니다.
5. 압축을 풀면 **`app-debug.apk`** 이 나옵니다. 폴드7로 옮겨 설치합니다(8장 참고).

워크플로가 하는 일: JDK 17(Temurin) 설치 → Gradle 8.9 설치 → `gradle :app:assembleDebug` → `app/build/outputs/apk/debug/app-debug.apk` 를 Artifact 로 업로드.

### 방법 B — Android Studio 에서 직접 빌드·설치

1. **Android Studio** (Ladybug 2024.2 이상 권장, JDK 17 포함)를 설치합니다.
2. `File → Open` 으로 이 폴더(`settings.gradle.kts` 가 있는 폴더)를 엽니다.
3. Gradle 동기화가 끝나면 폴드7을 USB로 연결하고 **USB 디버깅**을 켠 뒤 상단 기기를 폴드7로 고르고 **Run ▶** 을 누릅니다. (또는 `Build → Build App Bundle(s) / APK(s) → Build APK(s)` → `app/build/outputs/apk/debug/app-debug.apk`.)
4. 폴더에 `local.properties` 가 없어도 Android Studio 가 SDK 경로를 자동으로 만듭니다.

필요 버전: **AGP 8.7.3 · Gradle 8.9 · Kotlin 2.0.21 · JDK 17 · compileSdk 35**.

---

## 2. 폴드7에 설치하기

1. 위에서 만든 `app-debug.apk` 를 폴드7로 옮깁니다(USB 케이블, 카카오톡 ‘나에게 보내기’, Google Drive 등).
2. **내 파일** 앱에서 `app-debug.apk` 을 눌러 설치 → “출처를 알 수 없는 앱 설치”를 허용합니다(파일 관리 앱에 한 번만 허용).
3. 설치 후 앱 목록에 **G2 지니 가사 연동** 이 생깁니다.

---

## 3. 보조 앱 한 번만 설정 (폴드7)

앱 **G2 지니 가사 연동** 을 엽니다.

| 순서 | 할 일 | 설명 |
|---|---|---|
| 1 | **알림 접근 권한 허용** | 버튼 → 안드로이드 설정 목록에서 **G2 지니 가사 연동** 스위치를 켭니다. (설정 → 알림 → 특별한 접근 → 알림에 접근) |
| 2 | **로컬 서버 시작** | `ws://127.0.0.1:5288` 이 열리고 알림에 “G2 지니 가사 연동 중” 이 뜹니다. Android 13+ 에서는 알림 권한을 먼저 묻습니다. |
| 3 | **배터리 최적화 제외** | 버튼 → 허용. 화면을 꺼도 서버가 살아 있게 합니다. (설정 → 배터리 → 백그라운드 제한 → 제한 없음 으로 해도 됩니다.) |
| 4 | **지니뮤직만 연동** (기본 켜짐) | 켜짐: 지니뮤직(`com.ktmusic.geniemusic`)만 읽습니다. 꺼짐: YouTube Music·Spotify 등 다른 미디어 앱도 연동합니다. |

설정이 끝나면 지니뮤직에서 아무 노래나 재생해 보세요. 보조 앱의 **3. 현재 감지된 곡** 에 제목·가수·재생 시간이 보이고, Even Hub 앱 **G2 지니 가사** 의 **연동** 탭에서 **연결됨** 이면 준비 완료입니다.

---

## 4. 동작 방식

```
지니뮤직(재생)
   │  Android MediaSession (제목·가수·앨범·길이·위치·상태)
   ▼
MediaListenerService ──▶ PlaybackStateStore ──▶ CompanionService
(알림 접근 권한)          (최신 스냅샷)            │ 0.5초마다 broadcast
                                                   ▼
                              LoopbackWebSocketServer (ws://127.0.0.1:5288)
                                                   ▼
                                   Even Hub 앱 ‘G2 지니 가사’
                                   → LRCLIB 동기화 가사 → G2 안경 HUD
```

### 4.1 보내는 JSON

```json
{
  "title": "별빛 산책",
  "artist": "G2 데모",
  "album": "자체 제작 테스트 가사",
  "durationMs": 72000,
  "positionMs": 45120,
  "isPlaying": true,
  "sourceApp": "com.ktmusic.geniemusic",
  "updatedAtMs": 1767249123456,
  "playbackSpeed": 1.0
}
```

- `positionMs` 는 **보낼 시점**의 재생 위치입니다(보조 앱이 `PlaybackState.position + 경과 시간 × 배속` 으로 계산). G2 앱은 그 위치를 앵커로 삼아 다음 메시지까지 로컬 시계로 보간합니다.
- 재생 중인 곡이 없으면 `title` 이 빈 문자열인 메시지를 보냅니다.
- 연결 직후에도 현재 상태를 바로 한 번 보냅니다.

### 4.2 어떤 값을 읽나

- `MediaMetadata`: `METADATA_KEY_TITLE`(없으면 `DISPLAY_TITLE`), `METADATA_KEY_ARTIST`(없으면 `ALBUM_ARTIST`·`DISPLAY_SUBTITLE`), `METADATA_KEY_ALBUM`, `METADATA_KEY_DURATION`
- `PlaybackState`: `state`(재생 중 여부), `position`, `lastPositionUpdateTime`, `playbackSpeed`
- 패키지 필터: `지니뮤직만 연동` 이 켜져 있으면 `com.ktmusic.geniemusic` 세션만. 우리 앱·시스템 UI 세션은 항상 제외.

### 4.3 Android 15(targetSdk 35) 관련

- 로컬 서버는 **포그라운드 서비스**(`CompanionService`)로 실행하며 `android:foregroundServiceType="mediaPlayback"` 과 `FOREGROUND_SERVICE_MEDIA_PLAYBACK` 권한을 선언합니다. 음악 재생 중 함께 동작하는 동반 서비스이고, Android 15 의 `dataSync` 6시간 제한을 피하기 위해 이 타입을 골랐습니다.
- `POST_NOTIFICATIONS`(Android 13+) 권한을 시작 시 요청합니다.
- `BIND_NOTIFICATION_LISTENER_SERVICE` 는 `MediaListenerService` 의 `android:permission` 속성으로 선언합니다(시스템이 서비스에 바인딩할 때 요구하는 권한이라 `uses-permission` 으로 요청하지 않습니다).
- `INTERNET` 권한은 `127.0.0.1` 루프백 소켓을 여는 데도 필요합니다.
- `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` 는 배터리 최적화 제외 대화상자를 띄우기 위한 것입니다.

---

## 5. 권한·개인정보 요약

| 권한/구성 | 이유 |
|---|---|
| `INTERNET` | `127.0.0.1:5288` 루프백 소켓 전용 (외부 통신 없음) |
| `POST_NOTIFICATIONS` | 포그라운드 서비스 상태 알림 |
| `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_MEDIA_PLAYBACK` | 화면이 꺼져도 로컬 서버 유지 |
| `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` | 배터리 최적화 제외 안내 |
| 알림 접근 (`NotificationListenerService`) | 활성 미디어 세션 읽기 |

- 저장하는 것: 위 설정 두 개(`지니뮤직만 연동`, `서버 시작 원함`)와 최근 곡 스냅샷(메모리). 곡 정보·가사는 어디에도 기록하거나 전송하지 않습니다.
- 녹음·마이크·위치·카메라·연락처 권한은 없습니다.
- 백업(`allowBackup="false"`)도 끄고, 디버그 서명 APK에는 민감한 데이터가 없습니다.

---

## 6. 문제 해결

| 증상 | 확인할 것 |
|---|---|
| **감지된 곡이 안 나온다** | 알림 접근 권한이 켜져 있는지(1장), 지니뮤직에서 실제로 재생 중인지, `지니뮤직만 연동` 을 꺼서 다른 앱으로 시험해 보기 |
| **G2 앱이 연결 끊김 / 재연결 대기** | 보조 앱에서 **로컬 서버 시작** 이 실행 중인지, 두 앱 모두 같은 폴드7에 있는지, 배터리 최적화 제외가 켜져 있는지. G2 앱 **연동** 탭 주소가 `ws://127.0.0.1:5288` 인지 확인 |
| **5288 포트가 이미 쓰임** | 휴대폰을 재부팅하거나 이전 보조 앱 프로세스를 종료한 뒤 다시 시작 |
| **가사가 `NO LRC`** | LRCLIB에 그 곡 가사가 없음 → G2 앱 **가사** 탭에서 `.lrc` 붙여 넣기(제목·가수가 자동 채워짐) |
| **화면을 끄면 끊긴다** | 배터리 최적화 제외(3장 3번) + 설정 → 애플리케이션 → G2 지니 가사 연동 → 배터리 → **제한 없음** |
| **빌드 실패(GitHub Actions)** | Actions 실행 로그의 `Build debug APK` 단계 확인. `settings.gradle.kts` 가 저장소 **루트**에 있는지 확인 |

---

## 7. 폴더 구조

```
g2-genie-lyrics-android/
├─ .github/workflows/build-apk.yml   GitHub Actions — APK 자동 빌드·Artifact 업로드
├─ settings.gradle.kts · build.gradle.kts · gradle.properties
├─ app/
│  ├─ build.gradle.kts               namespace/applicationId, minSdk 29, targetSdk 35
│  └─ src/main/
│     ├─ AndroidManifest.xml         권한·서비스(NotificationListener, Foreground mediaPlayback)
│     ├─ java/com/b2world/g2genielyrics/companion/
│     │  ├─ MainActivity.kt          한국어 설정 화면 (권한·서버·곡 정보·필터·배터리)
│     │  ├─ MediaListenerService.kt  NotificationListenerService + MediaSessionManager
│     │  ├─ LoopbackWebSocketServer.kt  RFC 6455 WebSocket 서버 (127.0.0.1 전용)
│     │  ├─ CompanionService.kt      포그라운드 서비스, 0.5초 브로드캐스트
│     │  ├─ PlaybackStateStore.kt    최신 곡 스냅샷 보관
│     │  ├─ TrackSnapshot.kt         위치 보간·JSON 직렬화
│     │  └─ AppPrefs.kt              설정·허용 패키지 판정
│     └─ res/                        layout/activity_main.xml · values(문자열·색·테마) · drawable · mipmap
└─ scripts/verify-android.py         소스 정적 검증 스크립트 (Python 3)
```

---

## 8. 정적 검증

JDK·Android SDK 없이도 소스 일관성을 확인할 수 있는 스크립트가 있습니다.

```bash
python3 scripts/verify-android.py
```

검사 항목: XML 파싱(매니페스트·레이아웃·리소스), 패키지/네임스페이스 일치, 필수 권한·서비스 선언(`BIND_NOTIFICATION_LISTENER_SERVICE` 서비스 권한, `foregroundServiceType="mediaPlayback"`, `FOREGROUND_SERVICE_MEDIA_PLAYBACK`), 루프백(`127.0.0.1`)·포트(5288) 바인딩, 레이아웃 ID 와 `R.id.*`/`R.string.*` 참조 일치, Kotlin 괄호·중괄호 균형, `build.gradle.kts` 의 minSdk 29·targetSdk 35·compileSdk 35·applicationId, GitHub Actions 워크플로의 `assembleDebug`·Artifact 경로.
