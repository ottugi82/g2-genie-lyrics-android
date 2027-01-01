#!/usr/bin/env python3
"""
G2 지니 가사 연동 — 안드로이드 보조 앱 정적 검증기 (JDK·Android SDK 불필요).

검사 항목:
  - 필수 파일 존재
  - 모든 XML 파싱 (매니페스트·레이아웃·리소스)
  - AndroidManifest: 권한·서비스(알림 리스너 바인딩 권한, 포그라운드 mediaPlayback)·액티비티
  - Gradle: namespace/applicationId · minSdk 29 · targetSdk 35 · compileSdk 35 · 플러그인 버전
  - Kotlin: 패키지 선언, 괄호/중괄호 균형(문자열·주석 제외), 핵심 API 사용, 루프백 바인딩
  - 리소스 참조: R.id.* ↔ activity_main.xml, R.string.*/@string ↔ strings.xml, @color/@drawable/@mipmap/@style
  - GitHub Actions 워크플로 필수 내용
  - README 필수 내용
"""
from __future__ import annotations

import os
import re
import sys
import xml.etree.ElementTree as ET

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
ANDROID_NS = "http://schemas.android.com/apk/res/android"

errors: list[str] = []
notes: list[str] = []


def fail(msg: str) -> None:
    errors.append(msg)


def ok(msg: str) -> None:
    notes.append(msg)


def path(*parts: str) -> str:
    return os.path.join(ROOT, *parts)


def read(rel: str) -> str:
    with open(path(rel), "r", encoding="utf-8") as f:
        return f.read()


# ───────────────────────── 1. 필수 파일 ─────────────────────────

REQUIRED = [
    "settings.gradle.kts",
    "build.gradle.kts",
    "gradle.properties",
    "app/build.gradle.kts",
    "app/proguard-rules.pro",
    "app/src/main/AndroidManifest.xml",
    "app/src/main/res/layout/activity_main.xml",
    "app/src/main/res/values/strings.xml",
    "app/src/main/res/values/colors.xml",
    "app/src/main/res/values/themes.xml",
    "app/src/main/res/values/ic_launcher_background.xml",
    "app/src/main/res/drawable/bg_card.xml",
    "app/src/main/res/drawable/ic_music_note.xml",
    "app/src/main/res/drawable/ic_launcher_foreground.xml",
    "app/src/main/res/mipmap-anydpi-v26/ic_launcher.xml",
    "app/src/main/res/mipmap-anydpi-v26/ic_launcher_round.xml",
    ".github/workflows/build-apk.yml",
    "README.md",
    "scripts/verify-android.py",
]
for rel in REQUIRED:
    if not os.path.isfile(path(rel)):
        fail(f"missing required file: {rel}")
ok(f"required files: {len(REQUIRED)} checked")

KOTLIN_DIR = "app/src/main/java/com/b2world/g2genielyrics/companion"
EXPECTED_KT = [
    "MainActivity.kt",
    "MediaListenerService.kt",
    "LoopbackWebSocketServer.kt",
    "CompanionService.kt",
    "PlaybackStateStore.kt",
    "TrackSnapshot.kt",
    "AppPrefs.kt",
]
kt_files: dict[str, str] = {}
for name in EXPECTED_KT:
    rel = f"{KOTLIN_DIR}/{name}"
    if not os.path.isfile(path(rel)):
        fail(f"missing Kotlin source: {rel}")
    else:
        kt_files[name] = read(rel)
extra_kt = [f for f in os.listdir(path(KOTLIN_DIR)) if f.endswith(".kt") and f not in EXPECTED_KT]
for f in extra_kt:
    kt_files[f] = read(f"{KOTLIN_DIR}/{f}")

# ───────────────────────── 2. XML 파싱 ─────────────────────────

xml_trees: dict[str, ET.Element] = {}
for base, _dirs, files in os.walk(path("app/src/main")):
    for fn in files:
        if not fn.endswith(".xml"):
            continue
        full = os.path.join(base, fn)
        rel = os.path.relpath(full, ROOT).replace(os.sep, "/")
        try:
            xml_trees[rel] = ET.parse(full).getroot()
        except ET.ParseError as e:
            fail(f"XML parse error in {rel}: {e}")
ok(f"XML files parsed: {len(xml_trees)}")

# ───────────────────────── 3. AndroidManifest ─────────────────────────

manifest = xml_trees.get("app/src/main/AndroidManifest.xml")
if manifest is not None:
    uses = set()
    for el in manifest.findall("uses-permission"):
        name = el.get(f"{{{ANDROID_NS}}}name")
        if name:
            uses.add(name)
    required_perms = {
        "android.permission.INTERNET",
        "android.permission.POST_NOTIFICATIONS",
        "android.permission.FOREGROUND_SERVICE",
        "android.permission.FOREGROUND_SERVICE_MEDIA_PLAYBACK",
        "android.permission.REQUEST_IGNORE_BATTERY_OPTIMIZATIONS",
    }
    for p in sorted(required_perms):
        if p not in uses:
            fail(f"manifest missing uses-permission: {p}")
    if "android.permission.BIND_NOTIFICATION_LISTENER_SERVICE" in uses:
        fail("BIND_NOTIFICATION_LISTENER_SERVICE must be a service android:permission, not uses-permission")
    forbidden_perms = {
        "android.permission.RECORD_AUDIO",
        "android.permission.ACCESS_FINE_LOCATION",
        "android.permission.ACCESS_COARSE_LOCATION",
        "android.permission.CAMERA",
        "android.permission.READ_EXTERNAL_STORAGE",
    }
    for p in sorted(forbidden_perms & uses):
        fail(f"manifest must not request permission: {p}")

    app = manifest.find("application")
    if app is None:
        fail("manifest has no <application>")
    else:
        if app.get(f"{{{ANDROID_NS}}}allowBackup") != "false":
            fail('application android:allowBackup should be "false"')

        activities = {a.get(f"{{{ANDROID_NS}}}name"): a for a in app.findall("activity")}
        main = activities.get(".MainActivity")
        if main is None:
            fail("MainActivity not declared")
        else:
            if main.get(f"{{{ANDROID_NS}}}exported") != "true":
                fail("MainActivity must be exported=true")
            actions = [
                a.get(f"{{{ANDROID_NS}}}name")
                for a in main.findall("intent-filter/action")
            ]
            cats = [
                c.get(f"{{{ANDROID_NS}}}name")
                for c in main.findall("intent-filter/category")
            ]
            if "android.intent.action.MAIN" not in actions or "android.intent.category.LAUNCHER" not in cats:
                fail("MainActivity missing MAIN/LAUNCHER intent filter")

        services = {s.get(f"{{{ANDROID_NS}}}name"): s for s in app.findall("service")}
        listener = services.get(".MediaListenerService")
        if listener is None:
            fail("MediaListenerService not declared")
        else:
            if listener.get(f"{{{ANDROID_NS}}}permission") != "android.permission.BIND_NOTIFICATION_LISTENER_SERVICE":
                fail("MediaListenerService must set android:permission=BIND_NOTIFICATION_LISTENER_SERVICE")
            if listener.get(f"{{{ANDROID_NS}}}exported") != "true":
                fail("MediaListenerService must be exported=true for system binding")
            acts = [a.get(f"{{{ANDROID_NS}}}name") for a in listener.findall("intent-filter/action")]
            if "android.service.notification.NotificationListenerService" not in acts:
                fail("MediaListenerService missing NotificationListenerService intent-filter action")

        companion = services.get(".CompanionService")
        if companion is None:
            fail("CompanionService not declared")
        else:
            if companion.get(f"{{{ANDROID_NS}}}exported") != "false":
                fail("CompanionService must be exported=false")
            fst = companion.get(f"{{{ANDROID_NS}}}foregroundServiceType") or ""
            if "mediaPlayback" not in fst:
                fail("CompanionService must declare foregroundServiceType=mediaPlayback")
    ok("AndroidManifest: permissions/services checked")

# ───────────────────────── 4. Gradle ─────────────────────────

app_gradle = read("app/build.gradle.kts") if os.path.isfile(path("app/build.gradle.kts")) else ""
root_gradle = read("build.gradle.kts") if os.path.isfile(path("build.gradle.kts")) else ""
settings_gradle = read("settings.gradle.kts") if os.path.isfile(path("settings.gradle.kts")) else ""

expected_ns = "com.b2world.g2genielyrics.companion"
for needle, label in [
    (f'namespace = "{expected_ns}"', "namespace"),
    (f'applicationId = "{expected_ns}"', "applicationId"),
    ("compileSdk = 35", "compileSdk 35"),
    ("minSdk = 29", "minSdk 29"),
    ("targetSdk = 35", "targetSdk 35"),
    ('versionName = "0.1.0"', "versionName 0.1.0"),
    ('jvmTarget = "17"', "jvmTarget 17"),
]:
    if needle not in app_gradle:
        fail(f"app/build.gradle.kts missing {label} ({needle})")
if 'id("com.android.application") version "8.7.3"' not in root_gradle:
    fail("root build.gradle.kts must pin AGP 8.7.3")
if 'id("org.jetbrains.kotlin.android") version "2.0.21"' not in root_gradle:
    fail("root build.gradle.kts must pin Kotlin 2.0.21")
if 'include(":app")' not in settings_gradle:
    fail("settings.gradle.kts must include(:app)")
if 'rootProject.name = "G2GenieLyricsCompanion"' not in settings_gradle:
    fail("settings.gradle.kts rootProject.name mismatch")
if "android.useAndroidX=true" not in read("gradle.properties"):
    fail("gradle.properties must enable AndroidX")
ok("Gradle: settings/build/plugin versions checked")

# ───────────────────────── 5. Kotlin 소스 정적 검사 ─────────────────────────

def strip_kotlin(src: str) -> str:
    """문자열 리터럴·문자 리터럴·주석을 공백으로 바꾼다 (괄호 균형 검사용)."""
    out: list[str] = []
    i = 0
    n = len(src)
    while i < n:
        c = src[i]
        nxt = src[i + 1] if i + 1 < n else ""
        if c == "/" and nxt == "/":
            j = src.find("\n", i)
            if j == -1:
                break
            out.append("\n")
            i = j + 1
            continue
        if c == "/" and nxt == "*":
            j = src.find("*/", i + 2)
            if j == -1:
                out.append(" " * (n - i))
                break
            out.append(" " * (j + 2 - i))
            i = j + 2
            continue
        if src.startswith('"""', i):
            j = src.find('"""', i + 3)
            if j == -1:
                out.append(" " * (n - i))
                break
            out.append(" " * (j + 3 - i))
            i = j + 3
            continue
        if c == '"':
            j = i + 1
            while j < n:
                if src[j] == "\\":
                    j += 2
                    continue
                if src[j] == '"':
                    break
                j += 1
            out.append(" " * (min(j + 1, n) - i))
            i = j + 1
            continue
        if c == "'":
            j = i + 1
            while j < n:
                if src[j] == "\\":
                    j += 2
                    continue
                if src[j] == "'":
                    break
                j += 1
            out.append(" " * (min(j + 1, n) - i))
            i = j + 1
            continue
        out.append(c)
        i += 1
    return "".join(out)


for name, src in sorted(kt_files.items()):
    if "package com.b2world.g2genielyrics.companion" not in src.splitlines()[0:3].__str__():
        # 첫 패키지 선언 줄을 정확히 확인
        first_pkg = next((ln.strip() for ln in src.splitlines() if ln.strip().startswith("package ")), "")
        if first_pkg != "package com.b2world.g2genielyrics.companion":
            fail(f"{name}: unexpected package declaration: {first_pkg!r}")
    stripped = strip_kotlin(src)
    for open_ch, close_ch in [("{", "}"), ("(", ")"), ("[", "]")]:
        if stripped.count(open_ch) != stripped.count(close_ch):
            fail(
                f"{name}: unbalanced {open_ch}{close_ch} "
                f"({stripped.count(open_ch)} vs {stripped.count(close_ch)})"
            )
    if "\t" in src:
        fail(f"{name}: contains tab character")
ok(f"Kotlin files checked: {len(kt_files)}")

# 핵심 API 사용 확인
def has(name: str, needle: str, label: str | None = None) -> None:
    src = kt_files.get(name, "")
    if needle not in src:
        fail(f"{name} missing {label or needle}")


has("MediaListenerService.kt", "NotificationListenerService", "NotificationListenerService")
has("MediaListenerService.kt", "MediaSessionManager", "MediaSessionManager")
has("MediaListenerService.kt", "getActiveSessions(componentName)", "getActiveSessions(componentName)")
has("MediaListenerService.kt", "METADATA_KEY_TITLE")
has("MediaListenerService.kt", "METADATA_KEY_ARTIST")
has("MediaListenerService.kt", "METADATA_KEY_ALBUM)")
has("MediaListenerService.kt", "METADATA_KEY_DURATION")
has("MediaListenerService.kt", "lastPositionUpdateTime")
has("MediaListenerService.kt", "playbackSpeed")
has("MediaListenerService.kt", "isAllowedPackage")

has("LoopbackWebSocketServer.kt", "InetAddress.getByName(host)")
has("LoopbackWebSocketServer.kt", "ServerSocket()")
has("LoopbackWebSocketServer.kt", "Sec-WebSocket-Accept")
has("LoopbackWebSocketServer.kt", "258EAFA5-E914-47DA-95CA-C5AB0DC85B11")
has("LoopbackWebSocketServer.kt", "sendPong")

has("AppPrefs.kt", 'HOST = "127.0.0.1"', 'loopback host 127.0.0.1')
has("AppPrefs.kt", "PORT = 5288", "port 5288")
has("AppPrefs.kt", 'GENIE_PACKAGE = "com.ktmusic.geniemusic"', "Genie package")

has("CompanionService.kt", "startForeground(")
has("CompanionService.kt", "FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK")
has("CompanionService.kt", "TICK_MS = 500L", "500ms ticker")
has("CompanionService.kt", "while (isActive)")
has("CompanionService.kt", "srv.broadcast(stateJson())")

has("MainActivity.kt", "ACTION_NOTIFICATION_LISTENER_SETTINGS")
has("MainActivity.kt", "ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS")
has("MainActivity.kt", "isIgnoringBatteryOptimizations")
has("MainActivity.kt", "RequestPermission()")
has("MainActivity.kt", "CompanionService.start(this)")
has("MainActivity.kt", "CompanionService.stop(this)")

# 루프백 외의 주소가 없는지 (http://, https://, 0.0.0.0)
for name, src in kt_files.items():
    for bad in ["0.0.0.0", "http://", "https://"]:
        if bad in src:
            fail(f"{name} contains non-loopback address/scheme: {bad}")
ok("Kotlin core API usage checked")

# ───────────────────────── 6. 리소스 참조 ─────────────────────────

ids: set[str] = set()
layout = xml_trees.get("app/src/main/res/layout/activity_main.xml")
if layout is not None:
    for el in layout.iter():
        raw = el.get(f"{{{ANDROID_NS}}}id") or ""
        if raw.startswith("@+id/"):
            ids.add(raw[len("@+id/"):])

strings: set[str] = set()
strings_root = xml_trees.get("app/src/main/res/values/strings.xml")
if strings_root is not None:
    for el in strings_root.findall("string"):
        if el.get("name"):
            strings.add(el.get("name"))

colors: set[str] = set()
for rel in ["app/src/main/res/values/colors.xml", "app/src/main/res/values/ic_launcher_background.xml"]:
    r = xml_trees.get(rel)
    if r is not None:
        for el in r.findall("color"):
            if el.get("name"):
                colors.add(el.get("name"))

styles: set[str] = set()
themes_root = xml_trees.get("app/src/main/res/values/themes.xml")
if themes_root is not None:
    for el in themes_root.findall("style"):
        if el.get("name"):
            styles.add(el.get("name"))

drawables = {os.path.splitext(f)[0] for f in os.listdir(path("app/src/main/res/drawable"))}
mipmaps = {os.path.splitext(f)[0] for f in os.listdir(path("app/src/main/res/mipmap-anydpi-v26"))}

main_kt = kt_files.get("MainActivity.kt", "")
for rid in sorted(set(re.findall(r"R\.id\.([A-Za-z0-9_]+)", main_kt))):
    if rid not in ids:
        fail(f"MainActivity.kt references R.id.{rid} not present in activity_main.xml")
for rs in sorted(set(re.findall(r"R\.string\.([A-Za-z0-9_]+)", "\n".join(kt_files.values())))):
    if rs not in strings:
        fail(f"Kotlin references R.string.{rs} not present in strings.xml")
for rs in sorted(set(re.findall(r"R\.drawable\.([A-Za-z0-9_]+)", "\n".join(kt_files.values())))):
    if rs not in drawables:
        fail(f"Kotlin references R.drawable.{rs} not present in res/drawable")
for rs in sorted(set(re.findall(r"R\.color\.([A-Za-z0-9_]+)", "\n".join(kt_files.values())))):
    if rs not in colors:
        fail(f"Kotlin references R.color.{rs} not present in colors")

for rel, root in xml_trees.items():
    if "/res/layout/" in rel or "/res/values/" in rel or "/res/drawable/" in rel or "/res/mipmap" in rel:
        raw = read(rel)
        for s in sorted(set(re.findall(r"@string/([A-Za-z0-9_]+)", raw))):
            if s not in strings:
                fail(f"{rel}: @string/{s} missing in strings.xml")
        for c in sorted(set(re.findall(r"@color/([A-Za-z0-9_]+)", raw))):
            if c not in colors:
                fail(f"{rel}: @color/{c} missing")
        for d in sorted(set(re.findall(r"@drawable/([A-Za-z0-9_]+)", raw))):
            if d not in drawables:
                fail(f"{rel}: @drawable/{d} missing")
        for m in sorted(set(re.findall(r"@mipmap/([A-Za-z0-9_]+)", raw))):
            if m not in mipmaps:
                fail(f"{rel}: @mipmap/{m} missing")
        for st in sorted(set(re.findall(r"@style/([A-Za-z0-9_.]+)", raw))):
            if st not in styles:
                fail(f"{rel}: @style/{st} missing")

for name in ("activity_main.xml",):
    if not ids:
        fail("no ids found in activity_main.xml")
ok(f"resources: ids={len(ids)} strings={len(strings)} colors={len(colors)} styles={len(styles)} drawables={len(drawables)}")

# ───────────────────────── 7. GitHub Actions 워크플로 ─────────────────────────

wf = read(".github/workflows/build-apk.yml") if os.path.isfile(path(".github/workflows/build-apk.yml")) else ""
for needle, label in [
    ("gradle :app:assembleDebug", "assembleDebug step"),
    ("actions/setup-java@v4", "setup-java"),
    ("java-version: '17'", "JDK 17"),
    ("gradle/actions/setup-gradle@v4", "setup-gradle"),
    ("gradle-version: '8.9'", "Gradle 8.9"),
    ("actions/upload-artifact@v4", "upload-artifact"),
    ("app/build/outputs/apk/debug/app-debug.apk", "APK path"),
    ("g2-genie-lyrics-companion-debug-apk", "artifact name"),
    ("workflow_dispatch:", "manual trigger"),
]:
    if needle not in wf:
        fail(f"build-apk.yml missing {label}")
if "uses: actions/checkout@v4" not in wf:
    fail("build-apk.yml missing checkout")
if "\t" in wf:
    fail("build-apk.yml contains tab characters (YAML)")
if not wf.startswith("name:"):
    fail("build-apk.yml should start with name:")
ok("GitHub Actions workflow checked")

# ───────────────────────── 8. README ─────────────────────────

rd = read("README.md") if os.path.isfile(path("README.md")) else ""
for needle in ["GitHub Actions", "Android Studio", "127.0.0.1:5288", "알림 접근", "배터리 최적화", "app-debug.apk", "com.ktmusic.geniemusic"]:
    if needle not in rd:
        fail(f"README.md missing: {needle}")
ok("README checked")

# ───────────────────────── 결과 ─────────────────────────

for n in notes:
    print(f"  · {n}")

if errors:
    print("\nFAILED:")
    for e in errors:
        print("  -", e)
    sys.exit(1)

print("\nAndroid companion static verification: OK")
