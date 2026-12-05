# Flymouse 1.0.0

[简体中文](README.md) | **English**

An air mouse for Android TV boxes: the D-pad drives a cursor, and once the cursor is pushed against a screen edge, pressing the same direction starts scrolling. One single mode, no switching between "mouse" and "scroll".

## How to use

- After installing, grant the accessibility service and the overlay permission; an arrow cursor appears on screen.
- The air-mouse key is yours to define: tap "Boss Key" in the app, then hold the key you want on the remote for 3 seconds and release (mute is the factory default). That key toggles between D-pad and mouse.
- In mouse mode the D-pad moves the cursor. Push it against an edge and keep pressing the same direction to scroll.
- The arrow stays fully visible when pinned to an edge, and pressing the opposite direction returns to moving immediately.

## Install

`adb install flymouse-1.0.0.apk`, or copy the APK to a USB stick, plug it into the box and open it with a file manager. The APK is available on this repository's Releases page.

Then open the app and grant the accessibility service and overlay permission when prompted. If another air-mouse app (including the original MATVT) is still installed, uninstall it first so two cursors do not fight over the D-pad.

## Build

JDK 17, Gradle 7.6.4, AGP 7.4.2, compileSdk 29, buildTools 30.0.3, minSdk 24.

```bash
export JAVA_HOME=/path/to/jdk-17
export ANDROID_SDK_ROOT=/path/to/android-sdk
./gradlew assembleRelease -x lintVitalRelease
```

Output goes to `app/build/outputs/apk/release/` (the exact file name depends on whether signing is configured).

## Known limitations

- Leanback-based system screens (for example the "Apps" list in Settings) ignore synthetic gestures and will not scroll; web pages and lists inside apps are fine.
- Very short lists do nothing at the boundary, which is expected.
- Verified on an Amlogic S905X3 / Android 9 TV box; other devices are untested.

## About

This project comes from [virresh/matvt](https://github.com/virresh/matvt): the idea of driving a remote as a mouse, the accessibility-service framework, the cursor and the settings UI are all the original author's work. This repository only changes when scrolling should happen. Both are released under GPLv3.

- 2026-12-05, 1.0.0: merged the old three-state toggle (D-pad / mouse / scroll) into two states, made scrolling depend on whether the cursor is pinned to an edge, kept the arrow inside the screen at the edge, and gave a single press a visible step. The changes touch the mouse engine, the cursor clamping, the accessibility-service initialisation and the preference reader.