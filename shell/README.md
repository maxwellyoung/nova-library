# Flipside

**A fast, tiny, tactile Android 11+ launcher built to make your handheld feel like a dedicated console.**

Written in plain Java directly on one Android `Canvas` (`javac` + `d8` + `aapt2` + `apksigner`, no Gradle, no Kotlin runtime, no third-party libraries, no ads, and no telemetry).

- **Live interactive showcase (single-screen and dual-screen clamshell):** [nova-shell-lac.vercel.app](https://nova-shell-lac.vercel.app)
- **Latest signed APK (`217 KiB` / `221,740 B`):** [GitHub Releases](https://github.com/maxwellyoung/nova-library/releases/latest/download/nova.apk)
- **Automatic updates via Obtainium:** import [`obtainium.json`](../obtainium.json)

*(The Android package ID stays `info.maxwellyoung.nova` so existing installs update cleanly in place.)*

---

## Handhelds & Display Layouts

| Handheld / Class | Panel & Logical Canvas | Support Status |
| --- | --- | --- |
| **Retroid Pocket Nova / Mini** | `1280x960` 4:3 120Hz AMOLED (`W = 1280`) | Primary test hardware (tested directly on device as active Android Default Home) |
| **AYN Thor / Dual-Screen Clamshells** | `1920x1080` top + `1240x1080` (8:7) touch bottom | Native `DisplayManager` + `Presentation` bottom console (`DECK` with box art & Polaroid save states, `SYSTEMS` console drawer, `MONITOR` live telemetry & 7-skin faceplate switcher); tested on Android 13 simulated secondary display |
| **Retroid Pocket 6, RP5, Flip 2, AYN Odin 2** | `1920x1080` 16:9 120Hz AMOLED (`W = 1707`) | Edge-to-edge widescreen cover shelf, Nintendo/Xbox A-B button swap; layout host-tested |
| **Anbernic RG Cube / Pocket DMG / Pocket Micro** | `1:1` (`W = 960`) and `3:2` (`W = 1440`) | Responsive canvas layout; host-tested |

---

## What Makes Flipside Feel Different

- **3D Case Flip & Save-State Memory (`L2`, `LastFrame.java`):** Pull `L2` to flip any game case over and see up to 5 real save-state Polaroids (RetroArch, DuckStation, NetherSX2, Dolphin, PPSSPP), read your short stopping note, or jump straight back into a saved slot.
- **Native Dual-Screen Companion (`DualScreenPresentation.java`):** Stays completely dormant on single-screen handhelds. On dual-screen clamshells, the lower touchscreen wakes up as a live touch deck with cover art, tap-to-resume save states, a grouped console drawer, hardware telemetry, and direct 7-skin faceplate switching.
- **7 Tactile Hardware Skins (`Themes.java`):** Instant 180 ms morph across 7 WCAG AA (`>= 4.5:1`) material systems: **OLED Noir**, **Field 01**, **PS2 Midnight**, **Archival Paper**, **PVM Broadcast**, **Pocket DMG**, and **Famicom Lacquer**.
- **6 Pure-`#000` OLED Desk Clocks:** **Split-Flap**, **Field 01 Dial**, **PVM Timecode**, **DMG Matrix**, **Archival Serif**, and **Midnight Monolith** with burn-in-safe pixel orbit and optional USB-C dock stand mode.
- **Zero-Config 25-System microSD Auto-Scan (`AutoScan.java`):** Reads internal storage and external microSD ROM folders across 25 consoles, plus existing ES-DE `gamelist.xml`, RetroArch `Named_Boxarts`, and Pegasus `metadata.txt`.
- **Opt-In Zero-Key Box Art (`ArtFetcher.java`):** Offline by default. Trigger **Fetch missing box art** from the `R2` Command Palette to pull covers directly from `thumbnails.libretro.com` with no API keys or PC setup.
- **Procedural 24 kHz Acoustics & Haptics (`Synth.java`):** Zero bundled audio files. Tiny per-console clicks and matching vibration waveforms synthesized at boot, automatically softened late at night.
- **True Android Default Home (`ROLE_HOME`):** Uses standard AOSP launcher flags so clearing Recents always returns cleanly to Flipside.

---

## Install & Build

### On Your Handheld (Easiest)
1. Download `nova.apk` from [GitHub Releases](https://github.com/maxwellyoung/nova-library/releases/latest/download/nova.apk) and open it on Android 11+.
2. Launch **Flipside** and tap **Allow All Files Access** so it can scan your ROM folders and box art.
3. Optional: import [`obtainium.json`](../obtainium.json) in Obtainium for one-tap updates.

### Via ADB
```sh
adb install -r nova.apk
adb shell appops set info.maxwellyoung.nova MANAGE_EXTERNAL_STORAGE allow
# Optional: set Flipside as Android Default Home immediately
adb shell cmd package set-home-activity info.maxwellyoung.nova/.MainActivity
```

### Build from Source (No Gradle)
Requires JDK 11+ and Android SDK (`build-tools` + `android-33` or newer):
```sh
cd shell && bash build.sh
# Runs 363 pure-Java host checks, compiles with -Xlint:all -Werror, outputs shell/outputs/nova.apk
```

---

## Build Notes & Measurements

- **Host test suite:** `363/363` pure-Java checks pass under `-Xlint:all -Werror` (WCAG AA contrast, responsive multi-aspect math, `AutoScan`, `ArtFetcher`, `DualScreenMath`, `Overrides`, `LastFrame`, `Prefs`, `History`, `Shelves`, `Notebook`, `StorageAudit`).
- **On-device testing (Retroid Pocket Nova, Android 13, QCS8550, `1280x960` 120Hz):** Installed and tested as active Android Default Home (`type=home`, clean logcat), simulated `1240x1080` `DualScreenPresentation` crash-free, 7 skins / 6 Desk Clocks / Roulette / Play Log / 3D Case Flip / emulator launches checked on device.
- **Benchmark run (Retroid Pocket Nova, measured on the earlier `169 KiB` reference build):** `122 ms` median cold start, `24 ms` warm return, `93.1 MiB` PSS RAM on a 74-game shelf, `0 / 462` janky frames at `60 Hz` (`p99 9 ms`).
- **Open hardware work:** Hands-on tuning on physical Retroid Pocket 6 and physical AYN Thor dual AMOLED hardware once devices are in hand.
