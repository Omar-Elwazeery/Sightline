# Sightline — Offline Photography Composition Coach

**Sightline** is a lightweight, **100% offline** Android photography composition overlay that floats over your phone's stock Camera app (or any camera app) so you keep **100% of your OEM HDR, Night Mode, and multi-lens image quality** while gaining live composition rules, automatic viewfinder alignment, a built-in IMU horizon level, and optional on-device AI scene suggestions.

---

## Why Sightline?

| Competitor Limitation | How Sightline Solves It |
| :--- | :--- |
| Dedicated camera apps (Open Camera, Aurea Cam) lose flagship OEM HDR & Night Mode | Floats over your **stock Camera** (`SYSTEM_ALERT_WINDOW`), preserving native ISP processing |
| Static overlay apps shift off-center when black toolbars/aspect ratios change | **Auto-Fit Viewfinder** detects dark camera chrome bars and snaps guides directly to the active preview (`4:3`, `16:9`, `1:1`, `Full`) |
| Overlays are lifeless static lines | **Live Alignment Coach** highlights active power points in emerald when your subject locks in, shows directional micro-nudges, and triggers an optional haptic lock tick |
| Cloud AI requires internet & slows down framing | **100% Offline** — zero `INTERNET` permission in `AndroidManifest.xml`, bundled on-device ML Kit + pure-Kotlin geometry at ~1.1 FPS |

---

## Key Features

- **7 Curated Composition Rules**:
  1. **Rule of Thirds** (`3rds`) — classic 3×3 grid with 4 power points
  2. **Golden Ratio / Phi Grid** (`Phi`) — harmonic `1 : 0.618 : 1` proportions
  3. **Golden Spiral** (`Spiral`) — Fibonacci curve rotatable & flippable across all 8 orientations
  4. **Center Symmetry** (`Sym`) — vertical/horizontal axes + live bilateral symmetry `%` badge
  5. **Dynamic Triangles** (`Tri`) — aspect-accurate main diagonal & perpendicular altitudes (flippable)
  6. **Leading Lines** (`Lines`) — horizon + radial perspective rays anchored to detected vanishing point
  7. **Frame in Frame** (`Frame`) — inner golden border + eye-line headroom guide
- **Built-In Live IMU Horizon Level**: Razor-thin center indicator using gravity/accelerometer sensors that snaps emerald within `±1.2°` (works even with AI Suggest turned OFF).
- **Floating Collapsible Control Pill**: Edge-docking translucent pill that collapses to a minimal handle while framing and expands to switch rules, flip/rotate, cycle colors, adjust opacity, resize frame bounds, or toggle AI Suggest.
- **Quick Settings Tile**: Pull down Quick Settings inside your stock Camera app and toggle Sightline on/off in 1 tap.
- **Strict Offline Privacy**: No `INTERNET` permission, no analytics, no ads, no cloud calls.

---

## Build & Install

### Requirements
- Android Studio / JDK 17–25 (tested with OpenJDK 25 + Gradle 9.4.1 + AGP 9.2.1)
- Android SDK Platform 36 (`minSdk 26` / Android 8.0+)

### Build from CLI (PowerShell)
```powershell
$env:JAVA_HOME = "C:\Program Files\Android\Android Studio\jbr"
$env:ANDROID_HOME = "$env:LOCALAPPDATA\Android\Sdk"
.\gradlew.bat testDebugUnitTest assembleDebug assembleRelease
```

### Install on Device
```powershell
# Recommended for modern 64-bit Android phones (smallest size):
adb install -r app\build\outputs\apk\debug\app-arm64-v8a-debug.apk

# Or universal APK (works across all ABIs):
adb install -r app\build\outputs\apk\debug\app-universal-debug.apk
```

---

## Quick Test Checklist

1. Open **Sightline** and grant **Display over other apps** (plus **Notifications** on Android 13+).
2. Tap **Start & Open Camera** (or add the **Sightline** Quick Settings tile).
3. Drag the floating pill to any screen edge; tap to collapse/expand, switch rules, cycle colors, or tap **Frame** to drag top/bottom viewfinder handles.
4. *(Offline AI Check)* Turn on **Airplane Mode**, tap **AI Off → AI On** on the pill, accept the one-tap screen-capture prompt, and point your camera at a face, a symmetrical doorway, angled stairs, or a close-up flower to see live offline rule suggestions and emerald power-point lock feedback.
