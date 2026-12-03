# Koma

**A fast, tiny, tactile Android 11+ handheld launcher built to make your handheld feel like a dedicated console.**

Written in plain Java directly on one Android `Canvas` (`javac` + `d8` + `aapt2` + `apksigner`, no Gradle, no Kotlin runtime, no third-party libraries, no ads, and no telemetry).

- **Live interactive preview (single-screen and dual-screen clamshell):** [nova-shell-lac.vercel.app](https://nova-shell-lac.vercel.app)
- **Latest signed APK (`232.5 KiB` / `238,124 B`, `v0.2.1`):** [koma.apk on GitHub Releases](https://github.com/maxwellyoung/nova-library/releases/latest/download/koma.apk)
- **Automatic updates:** Built-in in-app updater (fail-closed SHA-256 verification) or Obtainium ([`obtainium.json`](../obtainium.json))

*(The Android package ID stays `info.maxwellyoung.nova` and releases attach both `koma.apk` and `nova.apk` so existing installs update cleanly in place.)*

---

## Handhelds & Display Layouts

| Handheld / Class | Panel & Logical Canvas | Support Status |
| --- | --- | --- |
| **Retroid Pocket Nova / Mini** | `1280x960` 4:3 120Hz AMOLED (`W = 1280`) | Primary test hardware (tested daily on device as active Android Default Home) |
| **AYN Thor / Dual-Screen Clamshells** | `1920x1080` top + `1240x1080` (8:7) touch bottom | Native 4-surface `Presentation` companion (`DECK` 3D case scrub + save-state thumbnails, `JUMP` paginated console drawer + A-Z jump, `WHEEL` Roulette, `SYSTEM` telemetry + 7-skin faceplates + updates + emulator setup); simulator-tested, physical Thor hardware pending |
| **Retroid Pocket 6, RP5, Flip 2, AYN Odin 2** | `1920x1080` 16:9 120Hz AMOLED (`W = 1707`) | Edge-to-edge widescreen cover shelf, Nintendo/Xbox A-B button swap; host-tested |
| **Anbernic RG Cube / Pocket DMG / Pocket Micro** | `1:1` (`W = 960`) and `3:2` (`W = 1440`) | Responsive canvas layout; host-tested |

---

## Key Capabilities

- **Built-In In-App Updates (`SelfUpdate.java`):** Opt-in update checker inside the `R2` Command Palette and Dual-Screen System deck. Fetches GitHub Releases over HTTPS, checks exact byte size, requires a matching SHA-256 checksum (failing closed if missing or mismatched), checks `canRequestPackageInstalls()`, and hands off to Android's package installer.
- **Automatic Safe Mode Recovery (`CrashGuard.java`):** Tracks rapid crashes (2 within 30s) and rolling crashes (3 within 2 minutes) atomically in app-private storage. Automatically boots into Safe Mode (pausing dual-screen presentation and forcing OLED Noir) with one-tap app-cache clear (leaving user ROMs, saves, notes, and `/sdcard/Nova/boxart` untouched), update check, and an Android Home Settings escape hatch.
- **Integrated Emulator & DroidDeck Setup Hub (`SetupHub.java`):** Upstream project links inside Koma. Checks installed packages against your ROM folders across DroidDeck (`com.droiddeck.launcher`), Obtainium, Syncthing-Fork, Winlator CMOD, GameHub, RetroArch, DuckStation, Flycast, NetherSX2, Dolphin, PPSSPP, Azahar, melonDS, Cemu (Android fork), Eden, and Vita3K, plus a schema-valid Obtainium pack export (`koma-obtainium-pack.json`) for direct GitHub-APK releases.
- **3D Case Flip & Save-State Memory (`L2`, `LastFrame.java`):** Pull `L2` (or swipe horizontally on a dual-screen lower display) to flip any game case over and browse recent save-state thumbnails plus your short stopping note.
- **Seven Hardware Skins & Six Pure-`#000` OLED Desk Clocks (`Themes.java`):** Instant 180 ms morph across 7 palettes (OLED Noir, Field 01, PS2 Midnight, Archival Paper, PVM Broadcast, Pocket DMG, Famicom Lacquer) plus burn-in-safe USB-C stand clocks.
- **Zero-Config 25-System microSD Scan & Opt-In Box Art (`AutoScan.java`, `ArtFetcher.java`):** Scans internal + external SD ROMs automatically and pulls missing covers on request from `thumbnails.libretro.com` with no API keys.

---

## Install & Build

### On Your Handheld
1. Download `koma.apk` from [GitHub Releases](https://github.com/maxwellyoung/nova-library/releases/latest/download/koma.apk) and open it on Android 11+.
2. Launch **Koma** and grant **All Files Access** so it can scan your ROM folders and box art.
3. Open **R2 -> Emulator & DroidDeck Setup** if any emulators are missing, and **R2 -> Check for updates** anytime.

### Via ADB
```sh
adb install -r koma.apk
adb shell appops set info.maxwellyoung.nova MANAGE_EXTERNAL_STORAGE allow
# Optional: set Koma as Android Default Home immediately
adb shell cmd package set-home-activity info.maxwellyoung.nova/.MainActivity
```

### Build from Source (No Gradle)
Requires JDK 11+ and Android SDK (`build-tools` + `android-33` or newer):
```sh
cd shell && bash build.sh
# Runs 386 pure-Java host checks, compiles with -Xlint:all -Werror, outputs shell/outputs/nova.apk
```

---

## Build Notes & Measurements

- **Host test suite:** `386/386` pure-Java checks pass under `-Xlint:all -Werror` covering WCAG AA contrast, responsive multi-aspect math, `AutoScan`, `ArtFetcher`, `DualScreenMath`, `SelfUpdate`, `CrashGuard`, `SetupHub`, `Overrides`, `LastFrame`, `Prefs`, `History`, `Shelves`, `Notebook`, and `StorageAudit`.
- **On-device testing (Retroid Pocket Nova, Android 13, QCS8550, `1280x960` 120Hz):** Tested daily as active Android Default Home (`type=home`, clean logcat), simulated `1240x1080` `DualScreenPresentation` crash-free.
- **Benchmark run (Retroid Pocket Nova, measured on the earlier `169 KiB` build):** `122 ms` median cold start, `24 ms` warm return, `93.1 MiB` PSS RAM on a 74-game shelf, `0 / 462` janky frames at `60 Hz` (`p99 9 ms`).
- **Open hardware work:** Hands-on tuning on physical Retroid Pocket 6 and physical AYN Thor dual AMOLED hardware once devices are in hand.
