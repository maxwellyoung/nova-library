# Koma

**A fast, tiny, tactile Android 11+ handheld launcher built to make your handheld feel like a dedicated console.**

Written in plain Java directly on one Android `Canvas` (`javac` + `d8` + `aapt2` + `apksigner`, no Gradle, no Kotlin runtime, no third-party libraries, no ads, and no telemetry).

- **Live interactive showcase (single-screen and dual-screen clamshell):** [nova-shell-lac.vercel.app](https://nova-shell-lac.vercel.app)
- **Latest signed APK (`232.5 KiB` / `238,124 B`, `v0.2.0`):** [GitHub Releases](https://github.com/maxwellyoung/nova-library/releases/latest/download/nova.apk)
- **Automatic updates:** Built-in in-app updater (SHA-256 verified) or Obtainium ([`obtainium.json`](../obtainium.json))

*(The Android package ID stays `info.maxwellyoung.nova` so existing installs update cleanly in place.)*

---

## Handhelds & Display Layouts

| Handheld / Class | Panel & Logical Canvas | Support Status |
| --- | --- | --- |
| **Retroid Pocket Nova / Mini** | `1280x960` 4:3 120Hz AMOLED (`W = 1280`) | Primary test hardware (tested daily on device as active Android Default Home) |
| **AYN Thor / Dual-Screen Clamshells** | `1920x1080` top + `1240x1080` (8:7) touch bottom | Native 4-surface `Presentation` companion OS (`DECK` 3D case scrub + Polaroids, `JUMP` console drawer + A-Z scrubber, `WHEEL` touch-spinnable Roulette, `SYSTEM` telemetry + 7-skin faceplates + updates + 2026 setup); tested on Android 13 simulated secondary display |
| **Retroid Pocket 6, RP5, Flip 2, AYN Odin 2** | `1920x1080` 16:9 120Hz AMOLED (`W = 1707`) | Edge-to-edge widescreen cover shelf, Nintendo/Xbox A-B button swap; layout host-tested |
| **Anbernic RG Cube / Pocket DMG / Pocket Micro** | `1:1` (`W = 960`) and `3:2` (`W = 1440`) | Responsive canvas layout; host-tested |

---

## Built-In Quality of Life & Launch Ecosystem

- **Built-In In-App Updates (`SelfUpdate.java`):** Opt-in update checker right inside the `R2` Command Palette and Dual-Screen System deck. Fetches GitHub Releases over HTTPS, verifies SHA-256 digests, and hands verified APKs straight to Android's package installer.
- **Automatic Self-Heal Safe Mode (`CrashGuard.java`):** Tracks rapid startup crashes in app-private storage. If Koma crashes twice within 30 seconds, the next boot automatically opens Safe Mode (pausing dual-screen presentation and custom art decodes) with one-tap art cache reset, update check, and an instant Android Home Settings escape hatch.
- **Integrated Late-2026 Emulator & DroidDeck Setup Hub (`SetupHub.java`):** Built right into Koma using 100% official upstream links. Inspects what is installed vs what your microSD ROMs need across **DroidDeck** (native ARM64 Steam/Proton/FEX), **Obtainium**, **Syncthing-Fork**, **Winlator CMOD**, **GameHub**, **RetroArch**, **DuckStation**, **Flycast**, **NetherSX2**, **Dolphin**, **PPSSPP**, **Azahar (3DS)**, **melonDS**, **Cemu (Wii U)**, **Eden (Switch)**, and **Vita3K**, plus one-tap **Export Obtainium 2026 Pack (`koma-2026-pack.json`)**.
- **3D Case Flip & Save-State Memory (`L2`, `LastFrame.java`):** Pull `L2` (or swipe across the lower touchscreen on dual-screen handhelds) to flip any game case over and browse up to 5 real save-state Polaroids plus your short stopping note.
- **7 Tactile Hardware Skins & 6 Pure-`#000` OLED Desk Clocks (`Themes.java`):** Instant 180 ms morph across 7 WCAG AA material skins (OLED Noir, Field 01, PS2 Midnight, Archival Paper, PVM Broadcast, Pocket DMG, Famicom Lacquer) plus burn-in-safe USB-C stand clocks.
- **Zero-Config 25-System microSD Scan & Opt-In Box Art (`AutoScan.java`, `ArtFetcher.java`):** Scans internal + external SD ROMs automatically and pulls missing covers on request from `thumbnails.libretro.com` with zero API keys.

---

## Install & Build

### On Your Handheld (Easiest)
1. Download `nova.apk` from [GitHub Releases](https://github.com/maxwellyoung/nova-library/releases/latest/download/nova.apk) and open it on Android 11+.
2. Launch **Koma** and grant **All Files Access** so it can scan your ROM folders and box art.
3. Open **R2 -> 2026 Emulators & DroidDeck** to install missing emulators or export the Obtainium 2026 pack, and **R2 -> Check for updates** anytime.

### Via ADB
```sh
adb install -r nova.apk
adb shell appops set info.maxwellyoung.nova MANAGE_EXTERNAL_STORAGE allow
# Optional: set Koma as Android Default Home immediately
adb shell cmd package set-home-activity info.maxwellyoung.nova/.MainActivity
```

### Build from Source (No Gradle)
Requires JDK 11+ and Android SDK (`build-tools` + `android-33` or newer):
```sh
cd shell && bash build.sh
# Runs pure-Java host checks, compiles with -Xlint:all -Werror, outputs shell/outputs/nova.apk
```

---

## Build Notes & Measurements

- **Host test suite:** Pure-Java logic tests cover WCAG AA contrast, responsive multi-aspect math, `AutoScan`, `ArtFetcher`, `DualScreenMath`, `SelfUpdate`, `CrashGuard`, `SetupHub`, `Overrides`, `LastFrame`, `Prefs`, `History`, `Shelves`, `Notebook`, and `StorageAudit` under `-Xlint:all -Werror`.
- **On-device testing (Retroid Pocket Nova, Android 13, QCS8550, `1280x960` 120Hz):** Tested daily as active Android Default Home (`type=home`, clean logcat), simulated `1240x1080` `DualScreenPresentation` crash-free.
- **Benchmark run (Retroid Pocket Nova, measured on the earlier `169 KiB` reference build):** `122 ms` median cold start, `24 ms` warm return, `93.1 MiB` PSS RAM on a 74-game shelf, `0 / 462` janky frames at `60 Hz` (`p99 9 ms`).
- **Open hardware work:** Hands-on tuning on physical Retroid Pocket 6 and physical AYN Thor dual AMOLED hardware once devices are in hand.
