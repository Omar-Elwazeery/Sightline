# Sightline — 100% Offline Photography Coach, Film Darkroom & Pro Cam

**Sightline v2.0.0** is an **entirely offline** Android photography suite styled with a **Leica / Analog Film Editorial** darkroom aesthetic (`#090908` warm obsidian, film-amber `#E8A838`, editorial serif headings, tabular monospace EXIF telemetry, custom uniform-stroke vector icons, and precision 41-tick dial sliders).

Sightline floats over your stock OEM Camera so you keep **100% of native Xiaomi / GCam / Pixel HDR, Night Mode, and multi-lens ISP quality** — and pairs it with a unified **OpenGL ES 3.0 Offline Film Lab**, **EXIF-preserving gallery borders**, **offline composition assignments**, and an optional **CameraX Pro Cam**.

---

## Strict 100% Offline Privacy

- **Zero network permissions:** `android.permission.INTERNET` and `android.permission.ACCESS_NETWORK_STATE` are explicitly stripped via `tools:node="remove"` in [AndroidManifest.xml](app/src/main/AndroidManifest.xml) and automatically verified in CI on every release build.
- No cloud proxy, no accounts, no telemetry, no analytics SDKs, and no Play Services model downloads — everything runs on-device in Airplane Mode.

---

## Screenshots

| Coach Home | Darkroom Lab | Assignments | Pro Cam (`3:4`) |
| :---: | :---: | :---: | :---: |
| <img src="docs/screenshots/01_coach_home.png" width="210" alt="Coach Home" /> | <img src="docs/screenshots/02_darkroom.png" width="210" alt="Darkroom Film Lab" /> | <img src="docs/screenshots/03_assignments.png" width="210" alt="Composition Assignments" /> | <img src="docs/screenshots/04_pro_cam.png" width="210" alt="Pro Cam 3:4 Viewfinder" /> |

---

## What’s New in v2.0.0

### 1. Next-Level Overlay Camera Coach
- **60 Hz Gyro + ~2.2 FPS ZNCC Hybrid Tracking:** Smooth gyroscope inertial prediction fused with RGB + ZNCC visual anchors (`HybridSubjectPredictor` + `GyroMotionTracker`) that smoothly follows moving subjects over any stock camera app.
- **Whole-Frame `Hunt` Mode:** Evaluates a `5×7` scene grid (faces, objects, contrast pop, chromatic saliency, and vanishing-point proximity) to lock onto the strongest composition and guide zoom + framing.
- **`ManualFrame` (`Box`-to-Guide):** Draggable, pinch/corner-resizable yellow `#FFD60A` target box inside the active viewfinder bounds with optical zoom suggestions.
- **Offline 33-Joint Body-Pose Coach:** Bundled on-device ML Kit Pose Detection (`18.0.0-beta5`) driving 12 vector pose silhouettes with torso-scale-invariant limb-angle scoring (real-time green/amber limb feedback).
- **6 Shooting Modes & HUD Utilities:** `Auto`, `Portrait`, `Landscape` (`±1.5°` spirit horizon level), `Center`, `Object`, and `Pose`, controlled from a draggable 2-row **warm-obsidian HUD capsule** (`Hunt`, `Box`, `Next Pose`, `Lab`, `Grid`, `Frame`, `Pause`) plus a **Quick Settings Tile**.

### 2. Offline Darkroom (Visual Film Lab & Borders)
- **Visual Contact-Sheet Gallery:** 2-column grid rendering live LUT-graded thumbnails, stock film codes, active borders, and non-destructive JSON recipe persistence (`filesDir/recipes/`). Supports picking from Gallery or sharing (`ACTION_SEND` `image/*`) straight from your camera/gallery.
- **Unified OpenGL ES 3.0 Develop + Optical FX Pipeline (`GlLabRenderer`):**
  - **16 Built-In `33×33×33` Film Looks + `.cube` Import:** `Original` (`RAW`), `Daylight 400` (`D400`), `Warm Gold` (`G200`), `Tungsten` (`800T`), `Soft Pastel` (`P160`), `Editorial` (`ED01`), `Crisp Clean` (`CLN`), `Dusk` (`DSK`), `Cine 500` (`C500`), `Honey` (`HNY`), `Sienna` (`SNA`), `Archive '74` (`A74`), `Chrome 100` (`E100`), `Bleach` (`BLC`), `Mono 400` (`M400`), and `Bright Mono` (`HP5`) — rendered as live photo swatches in the editor, plus custom Adobe `.cube` LUT import.
  - **Precision Develop Controls:** 41-tick `PrecisionDialSlider` rulers (with double-tap reset) for Exposure, Contrast, Highlights, Shadows, Whites, Blacks, Temp, Tint, Vibrance, Saturation, and an 8-band **HSL Color Mixer**.
  - **4-Channel Monotonic Tone Curves:** Fritsch-Carlson cubic Hermite spline editor across `RGB`, `R`, `G`, and `B`.
  - **9 Optical & Analog FX:** Film Grain, Grain Size, Halation, Highlight Bloom, 35mm Back-Door **Light Leak**, Procedural **Dust & Scratches**, Directional **Motion Blur**, Chromatic Aberration, and Vignette.
- **10 EXIF-Preserving Borders & Share Cards:** `None`, `White`, `Black`, `Paper` (rag fibers + deckled edge), `Mat` (museum bevel frame), `Specs` (serif model header + red dot divider + monospace EXIF telemetry), `Instant`, `Film`, `Negative` (horizontal 35mm sprockets & amber frame rebate), and `Date` (authentic glowing **7-segment LED matrix** date stamp) — with full EXIF metadata preservation and **"See vs. Take"** before/after comparison export.

### 3. Composition Assignments
- **10 Offline Field Studies:** Guided framing assignments (*Doorway Frame*, *Leading Lines*, *High-Contrast Shadow*, *Symmetry Reflection*, *Negative Space*, *Diagonal Stairs*, *Architecture Corner*, *Scale & Hand*, *Repetition Row*, *Subject in Scene*) tracked with a 10-frame progress strip and evaluated offline inside the Coach.

### 4. Built-In Pro Rangefinder Cam (`Pro Cam`)
- Runtime-gated optional `CAMERA` permission (Coach overlay and Darkroom work without it).
- True **`3:4` WYSIWYG aspect-locked** OpenGL ES 3.0 live 3D LUT preview (`uCropScale` center-crop transform + unified `4:3` CameraX streams + upright `ImageAnalysis` rotation).
- Multi-lens **optical zoom stops**, collapsible EV dial slider, `HDR` / `RAW` capability badges, tap-to-focus, `Hunt` (toggleable `Exit` / `1×` zoom reset), `Box`, `Pose`, Leica-style double-ring shutter button, and 1-tap Darkroom handoff.

---

## Automated GitHub Releases (`.github/workflows/release-apk.yml`)

Pushing a version tag (`v*`, e.g., `v2.0.0`) or triggering **Actions → Build & Release Android APK** automatically:
1. Runs `./gradlew testDebugUnitTest assembleRelease --no-daemon`.
2. Verifies zero network permissions in the merged release manifest.
3. Packages `arm64-v8a`, `armeabi-v7a`, `x86_64`, and `universal` release APKs plus `SHA256SUMS.txt`.
4. Uploads artifacts and creates/updates the **GitHub Release** with all APKs attached.

> **Optional Release Signing Secrets:** Add `KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, and `KEY_PASSWORD` in *Settings → Secrets and variables → Actions* to sign CI releases with your own keystore; otherwise CI automatically uses the debug-signed release fallback so APKs remain directly installable.

---

## Build & Install Locally (PowerShell)

```powershell
$env:JAVA_HOME = "C:\Program Files\Android\Android Studio\jbr"
$env:ANDROID_HOME = "$env:LOCALAPPDATA\Android\Sdk"
.\gradlew.bat testDebugUnitTest assembleDebug assembleRelease --no-daemon

# Install onto a connected 64-bit Android phone:
adb install -r app\build\outputs\apk\debug\app-arm64-v8a-debug.apk
```
