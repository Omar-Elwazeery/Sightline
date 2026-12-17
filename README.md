<div align="center">

# Sightline

### A photography coach that sits on top of your camera.

Point your phone. Sightline tells you where to aim, how to frame, when the shot is right, and scores the result.<br/>
Then review the critique and edit like film — all on your phone, with no internet.

[![Version](https://img.shields.io/badge/version-2.2.1-E8A838?style=flat-square)](https://github.com/Omar-Elwazeery/Sightline/releases/latest)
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

Your phone's own camera app already takes great photos — its HDR, Night Mode and multiple lenses are hard to beat. What it doesn't do is help you **compose** a good photo or tell you **why** a shot works.

Sightline sits quietly on top of your camera (or runs in its own Pro Cam) so you keep every bit of your phone's image quality while getting a second pair of eyes — powered by fast, on-device vision models that understand framing, lighting, subject separation and visual appeal without ever sending your photos to the cloud.

## What's new in 2.2

Version 2.2 replaces simple pixel-only heuristics with a **built-in offline neural photo engine** (~17 MB of memory-mapped models) that changes how Live Coach, Hunt and Darkroom work together:

- **Finds any subject, not just people** — isolates everyday focal subjects (coffee cups, pets, buildings, silhouettes, objects) from their background and catches edge clutter or clipped borders automatically.
- **Calibrated 0–100 photo scoring** — combines learned human aesthetic & technical quality models with Sightline's exact gyro level and composition geometry, so scores reflect real framing and light rather than generic guesses.
- **Clutter-free lock score & live hints** — stays quiet while you pan, reveals your shot score right when you lock on, and flags harsh backlight, clipped highlights or distracting edge clutter before you press the shutter.
- **Smarter Hunt rankings** — scores and ranks every framing idea by visual appeal and shows each idea's predicted score right on the chip.
- **Post-shot critique & 1-tap Auto-Develop** — tap the score pill in the Darkroom for a full breakdown (**Composition, Aesthetics, Light & Color, Technical**), clear notes on what works or what to fix, a **SEE → TAKE** score jump on comparison cards, and a 1-tap film look + exposure fix (fully undoable).
- **Quick first-launch walkthrough** — a 4-card intro explaining **Auto**, **Scan**, **Box**, **Pose**, and **Darkroom Critique** (replayable anytime via `? Guide`).
- **Smooth on any phone** — live neural scoring runs asynchronously off the camera thread with memory-mapped models (~17 MB total) so tracking stays instant without lag.

## Features

### 🎯 Live framing coach
- **Works over any camera app** — Pixel, Samsung, Xiaomi, GCam and others.
- **Neural Hunt** scans the whole scene, isolates real subjects and ranks the strongest framing ideas with predicted scores.
- **Box** lets you draw the frame you want, then guides you into it.
- **Locks onto your target** — once it's found, the guide stays put as you move the phone and reveals your calibrated shot score on lock.
- **Zoom advice** — tells you which lens to switch to, or to step closer.
- **Horizon level**, composition grids, subtle lighting/clutter warnings, and a gentle vibration when you're lined up.
- Six modes: **Auto, Portrait, Landscape, Center, Object** and **Pose**.

### 🧍 Pose coach
- 22 ready-made poses, suggested to match the scene.
- Tracks the person in frame and shows green / amber limbs as they get closer to the pose.

### 🎞️ Darkroom — film-style editor & post-shot critique
- **Instant photo score & critique** — calibrated `0–100` score across Composition, Aesthetics, Light & Color, and Technical sharpness, updating live as you edit.
- **1-tap Auto-Develop** — suggests a matched film look plus highlight, shadow and exposure recovery in a single tap.
- **See vs. Take cards** — pair your wide pre-framing scan with the final shot, stamped with your **SEE → TAKE** score gain.
- **16 film looks** (warm, cinematic, pastel, black & white and more), plus your own `.cube` LUTs.
- Full controls: exposure, contrast, highlights, shadows, temperature, colour mixer, tone curves and colour grading wheels.
- Analog effects: grain, halation, bloom, light leaks, dust & scratches, vignette.
- **10 frames & borders** — including a camera-specs card and a retro date stamp.
- Edits are non-destructive, and your photo's original camera info (EXIF) is kept.
- Opens RAW (DNG) files and photos shared from your gallery.

### 📷 Pro Cam (optional)
- A built-in manual camera with a live film-look preview, Hunt idea scores and lock-on shot scores.
- Lens switching, exposure dial, tap to focus, and **RAW + JPEG** capture.
- One tap sends the shot straight to the Darkroom with its full critique ready.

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

Kotlin · Jetpack Compose · CameraX · OpenGL ES 3.0 · Google LiteRT (NIMA aesthetic/technical & U²-Netp saliency) · on-device ML Kit (pose, faces, objects, segmentation)

---

<div align="center">
Made by <a href="https://github.com/Omar-Elwazeery">Omar Elwazeery</a>
</div>
