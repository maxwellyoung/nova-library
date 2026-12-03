# Koma

**A fast, tiny, tactile Android 11+ handheld launcher built to make your handheld feel like a dedicated console.**

Written in plain Java directly on one Android `Canvas` (`javac` + `d8` + `aapt2` + `apksigner`, no Gradle, no Kotlin runtime, no third-party libraries, no ads, and no telemetry).

- **Live interactive preview (single-screen and dual-screen clamshell):** [nova-shell-lac.vercel.app](https://nova-shell-lac.vercel.app)
- **Latest signed APK (`244.5 KiB` / `250,412 B`, `v0.2.4`):** [koma.apk on GitHub Releases](https://github.com/maxwellyoung/nova-library/releases/latest/download/koma.apk)
- **Release signing certificate SHA-256 (`CN=Koma Release, O=Maxwell Young, C=NZ`):** `10:CB:D2:69:F4:5C:B0:91:75:51:1F:C3:DB:40:5D:A4:17:FB:E8:E8:4A:85:FF:1C:5E:E4:51:C8:11:90:76:48`
- **Automatic updates:** Built-in in-app updater (fail-closed SHA-256 + archive package/lineage certificate verification) or Obtainium ([`obtainium.json`](../obtainium.json))

*(The Android package ID stays `info.maxwellyoung.nova`. Releases from `v0.2.3` use APK Signature Scheme v3 key rotation from the early debug key to `CN=Koma Release`, so installs from `v0.1.0`, `v0.2.0`, `v0.2.1`, and `v0.2.2` all update cleanly in place on Android 11+ without uninstalling or losing notes, shelves, or history.)*

---

## Handhelds & Display Layouts

| Handheld / Class | Panel & Logical Canvas | Support Status |
| --- | --- | --- |
| **Retroid Pocket Nova / Mini** | `1280x960` 4:3 120Hz AMOLED (`W = 1280`) | Primary test hardware (tested daily on device as active Android Default Home) |
| **AYN Thor / Dual-Screen Clamshells** | `1920x1080` top + `1240x1080` (8:7) touch bottom | **Experimental (simulator-tested; pending physical AYN Thor hardware):** 4-workspace `Presentation` companion (`SHELF` touch cartridge cover grid + filters + filtered A-Z rail, `SAVES` captured save/screenshot frames + Field Notes quick-tags, `GUIDE` live route/play-log metadata + bottom-display guide/RetroAchievements launchers via `setLaunchDisplayId`, `DOCK` launcher brightness/volume sliders + telemetry + 7 skins + utilities) |
| **Retroid Pocket 6, RP5, Flip 2, AYN Odin 2** | `1920x1080` 16:9 120Hz AMOLED (`W = 1707`) | Edge-to-edge widescreen cover shelf, Nintendo/Xbox A-B button swap; host-tested |
| **Anbernic RG Cube / Pocket DMG / Pocket Micro** | `1:1` (`W = 960`) and `3:2` (`W = 1440`) | Responsive canvas layout; host-tested |

---

## Key Capabilities

- **Built-In In-App Updates (`SelfUpdate.java`):** Opt-in update checker inside the `R2` Command Palette and Dual-Screen Dock. Fetches GitHub Releases over HTTPS, requires exact `koma.apk` / `nova.apk` naming, checks exact byte size and fail-closed SHA-256 checksum, verifies archive package ID, `versionCode`, and signing certificate lineage fail-closed via `PackageManager`, checks `canRequestPackageInstalls()`, and hands off to Android's package installer.
- **Automatic Safe Mode Recovery (`CrashGuard.java`):** Tracks the last 3 crash timestamps atomically in app-private storage (triggering on 2 crashes within 30s or 3 crashes within a true rolling 2-minute window). Automatically boots into Safe Mode (pausing dual-screen presentation and forcing OLED Noir) with full gamepad recovery even when storage permissions are revoked, on-demand private cache clear (leaving user ROMs, saves, notes, and `/sdcard/Nova/boxart` untouched), update check, and an Android Home Settings escape hatch.
- **Integrated Emulator & DroidDeck Setup Hub (`SetupHub.java`):** Upstream project links inside Koma. Checks installed packages against your ROM folders across DroidDeck (`com.droiddeck.launcher`), Obtainium, Syncthing-Fork (`com.github.catfriend1.syncthingfork`), Winlator CMOD, GameHub, RetroArch, DuckStation (Google Play), Flycast, NetherSX2, Dolphin, PPSSPP, Azahar, melonDS, Cemu (Android fork), Eden, and Vita3K, plus a schema-valid Obtainium pack export (`koma-obtainium-pack.json`, stable releases with exact per-app APK filters for multi-variant repos).
- **3D Case Flip & Stopping Notes (`L2`, `LastFrame.java`):** Pull `L2` (or swipe horizontally on the dual-screen Saves workspace) to flip any game case over, check your latest captured save-state or screenshot frame alongside your short stopping note, and launch right back in (emulators manage save-slot loading inside their own menu).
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
# Runs 396 pure-Java host checks, compiles with -Xlint:all -Werror, outputs shell/outputs/koma.apk
# For signed release builds with v3 key-rotation lineage:
#   KOMA_RELEASE=1 bash build.sh  (reads KOMA_KEYSTORE / KOMA_LINEAGE from env or ~/.config/koma/release.env)
```

---

## Build Notes & Measurements

- **Host test suite:** `396/396` pure-Java checks pass under `-Xlint:all -Werror` covering WCAG AA contrast, responsive multi-aspect math, `AutoScan`, `ArtFetcher`, `DualScreenMath`, `SelfUpdate`, `CrashGuard`, `SetupHub`, `Overrides`, `LastFrame`, `Prefs`, `History`, `Shelves`, `Notebook`, and `StorageAudit`.
- **On-device testing (Retroid Pocket Nova, Android 13, QCS8550, `1280x960` 120Hz):** Tested daily as active Android Default Home (`type=home`, clean logcat), simulated `1240x1080` `DualScreenPresentation` crash-free.
- **Benchmark run (Retroid Pocket Nova, measured on the earlier `169 KiB` build):** `122 ms` median cold start, `24 ms` warm return, `93.1 MiB` PSS RAM on a 74-game shelf, `0 / 462` janky frames at `60 Hz` (`p99 9 ms`).
- **Open hardware work:** Physical verification on AYN Thor dual AMOLED and Retroid Pocket 6 once hardware is in hand.
