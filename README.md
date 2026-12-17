<div align="center">

# Sightline

### A photography coach that sits on top of your camera.

Point your phone. Sightline tells you where to aim, how to frame, and when the shot is right.<br/>
Then edit it like film — all on your phone, with no internet.

[![Version](https://img.shields.io/badge/version-2.1.5-E8A838?style=flat-square)](https://github.com/Omar-Elwazeery/Sightline/releases/latest)
![Android](https://img.shields.io/badge/Android-8.0%2B-3DDC84?style=flat-square&logo=android&logoColor=white)
![Offline](https://img.shields.io/badge/works-100%25%20offline-090908?style=flat-square)
![Kotlin](https://img.shields.io/badge/Kotlin-Jetpack%20Compose-7F52FF?style=flat-square&logo=kotlin&logoColor=white)

[**Download the latest APK**](https://github.com/Omar-Elwazeery/Sightline/releases/latest)

<br/>

<img src="docs/screenshots/01_coach_home.png" width="240" alt="Sightline home screen" />&nbsp;&nbsp;
<img src="docs/screenshots/02_darkroom.png" width="240" alt="Darkroom photo editor" />&nbsp;&nbsp;
<img src="docs/screenshots/04_pro_cam.png" width="240" alt="Pro Cam viewfinder" />

</div>

---

## Why Sightline?

Your phone's own camera app already takes great photos — its HDR, Night Mode and multiple lenses are hard to beat. What it doesn't do is help you **compose** a good photo.

Sightline doesn't replace your camera. It floats a small coach **on top of it**, so you keep every bit of your phone's image quality and get a second pair of eyes on framing.

## Features

### 🎯 Live framing coach
- **Works over any camera app** — Pixel, Samsung, Xiaomi, GCam and others.
- **Hunt** scans the whole scene and points you to the strongest shot.
- **Box** lets you draw the frame you want, then guides you into it.
- **Locks onto your target** — once it's found, the guide stays put as you move the phone.
- **Zoom advice** — tells you which lens to switch to, or to step closer.
- **Horizon level**, composition grids, and a gentle vibration when you're lined up.
- Six modes: **Auto, Portrait, Landscape, Center, Object** and **Pose**.

### 🧍 Pose coach
- 22 ready-made poses, suggested to match the scene.
- Tracks the person in frame and shows green / amber limbs as they get closer to the pose.

### 🎞️ Darkroom — film-style editor
- **16 film looks** (warm, cinematic, pastel, black & white and more), plus your own `.cube` LUTs.
- Full controls: exposure, contrast, highlights, shadows, temperature, colour mixer, tone curves and colour grading wheels.
- Analog effects: grain, halation, bloom, light leaks, dust & scratches, vignette.
- **10 frames & borders** — including a camera-specs card and a retro date stamp.
- Edits are non-destructive, and your photo's original camera info (EXIF) is kept.
- Opens RAW (DNG) files and photos shared from your gallery.

### 📷 Pro Cam (optional)
- A built-in manual camera with a live film-look preview.
- Lens switching, exposure dial, tap to focus, and **RAW + JPEG** capture.
- One tap sends the shot to the Darkroom.

## Private by design

Sightline **cannot** connect to the internet — the network permission is removed from the app entirely, and every release is checked for this automatically.

- No account, no sign-in
- No ads, analytics or tracking
- Nothing is uploaded — all processing happens on your phone
- Works in Airplane Mode

## Install

1. Go to the [latest release](https://github.com/Omar-Elwazeery/Sightline/releases/latest) and download the APK.
2. Open it on your phone and allow installing from your browser / file manager if asked.
3. Launch Sightline and follow the setup steps.

**Requirements:** Android 8.0 or newer, 64-bit (arm64) phone.

### Permissions it asks for

| Permission | Why |
| --- | --- |
| Display over other apps | To show the coach on top of your camera |
| Screen capture | So the coach can see what your camera sees (stays on the phone) |
| Notifications | To keep the coach running and let you stop it |
| Photos | To open pictures in the Darkroom |
| Camera | Only for Pro Cam — everything else works without it |

## Build from source

You'll need **Android Studio** (or JDK 17+) and the Android SDK.

```bash
git clone https://github.com/Omar-Elwazeery/Sightline.git
cd Sightline
./gradlew assembleDebug
```

The APK is written to `app/build/outputs/apk/debug/`. Run the tests with `./gradlew testDebugUnitTest`.

Pushing a `v*` tag builds, tests and publishes a release on GitHub automatically.

## Built with

Kotlin · Jetpack Compose · CameraX · OpenGL ES 3.0 · on-device ML Kit (pose, faces, objects, segmentation)

---

<div align="center">
Made by <a href="https://github.com/Omar-Elwazeery">Omar Elwazeery</a>
</div>
