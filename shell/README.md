# Nova Shell

**A 217 KB zero-dependency native Android 11+ handheld launcher.**

Built in plain Java directly on one Android `Canvas` (`javac` + `d8` + `aapt2` + `apksigner`, no Gradle, no Kotlin, no Compose, no Qt, no third-party libraries, no ads, no telemetry).

- **Live interactive showcase (4:3 Nova / 16:9 Retroid Pocket 6 / Dual AMOLED AYN Thor):** [nova-shell-lac.vercel.app](https://nova-shell-lac.vercel.app)
- **Latest signed APK (`217 KB` / `221,740 B`):** [GitHub Releases](https://github.com/maxwellyoung/nova-library/releases/latest/download/nova.apk)
- **Automatic updates via Obtainium:** import [`obtainium.json`](../obtainium.json)

---

## Supported Handhelds & Display Modes

| Handheld / Class | Panel & Logical Canvas | Key Support |
| --- | --- | --- |
| **AYN Thor / Dual-Screen Clamshells** | `1920x1080` 120Hz top + `1240x1080` (8:7) touch bottom | Native `DisplayManager` + `Presentation` bottom console (`DECK` with box art & archival Time Machine Polaroids, `SYSTEMS` 3-column dock, `MONITOR` live telemetry & dual-screen skin cycler) |
| **Retroid Pocket 6, RP5, Flip 2, AYN Odin 2 / Portal** | `1920x1080` 16:9 120Hz AMOLED (`W = 1707`) | Edge-to-edge widescreen cover shelf, 5-column App grids, Nintendo/Xbox A-B swap, Switch / 3DS / Wii U / PC routes |
| **Retroid Pocket Nova / Mini** | `1280x960` 4:3 120Hz AMOLED (`W = 1280`) | Reference hardware: verified 110-122 ms cold start, 24 ms warm return, 0/462 jank (60Hz) |
| **Anbernic RG Cube / Pocket DMG / Pocket Micro** | `1:1` (`W = 960`) and `3:2` (`W = 1440`) | Responsive layout with zero stretching or clipping |

---

## Key Capabilities

- **Zero-Config 25-System microSD Auto-Discovery (`AutoScan.java`):** Automatically scans internal storage and mounted external microSD volumes (`/storage/<UUID>/ROMs`, `Roms`, `Games`) across 25 systems: SNES, NES, N64, GameCube, Wii, Wii U (Cemu), Switch (Eden / Sudachi / Citron / Yuzu), GB, GBC, GBA, NDS (melonDS / DraStic), 3DS (Azahar / Lime3DS / Citra), PS1 (DuckStation / RetroArch), PS2 (NetherSX2), PSP (PPSSPP), PS Vita (Vita3K), Dreamcast (Flycast / Redream), Saturn (Yaba Sanshiro 2 / Beetle), Mega Drive, Master System, Game Gear, PC Engine, Arcade (FBNeo / MAME), PICO-8, and PC / Windows (Winlator / Winlator CMOD / GameHub). Also reads existing ES-DE `gamelist.xml` metadata, ES-DE covers, RetroArch `Named_Boxarts`, and Pegasus `metadata.txt`.
- **Strictly Opt-In Zero-Key Box Art Fetcher (`ArtFetcher.java`):** Nova stays offline by default. Trigger **Fetch missing box art** from the `R2` Command Palette (or **Fetch art** on Details) to pull verified PNG box art straight from `thumbnails.libretro.com` into `/sdcard/Nova/boxart/<system>/` with zero API keys or PC setup.
- **7 Architectural Hardware Skins (`Themes.java`):** Instant live morph across 7 WCAG AA (`>= 4.5:1`) material skins: **OLED Noir**, **Field 01**, **PS2 Midnight**, **Archival Paper**, **PVM Broadcast**, **Pocket DMG**, and **Famicom Lacquer**.
- **6 Pure-`#000` OLED Desk Clocks & USB-C Dock Stand Mode:** **Split-Flap** (two-half hinged fold), **Field 01 Dial**, **PVM Timecode**, **DMG Matrix**, **Archival Serif**, and **Midnight Monolith** with burn-in-safe pixel orbit, optional auto-launch on USB-C power connect, and live hardware telemetry (`Hz / °C / % · W`).
- **3D Living Memory Cartridge & Time Machine Save-State Resume (`L2`, `LastFrame.java`):** Analog `L2` peeks smoothly around each console's physical case spine; pull past the detent to flip 180 degrees. Scrub up to 5 real save-state Polaroids across RetroArch, DuckStation, NetherSX2, Dolphin, and PPSSPP, press `A` on any RetroArch save-state Polaroid to jump straight into that slot, read your stopping note, or swap emulator/core routes per game (`Overrides.java`).
- **Mechanical Roulette, Play Log & Offline Posters:** `Select` opens a decelerating vernier drum wheel over ready games; Play Log renders ranked top-played bars + a perforated session ledger; **Save shelf poster** exports an offline `1280x960` PNG receipt to `/sdcard/Pictures/Nova/`.
- **Procedural 24 kHz Acoustics & Material Haptics (`Synth.java`):** Zero audio files. Synthesizes tiny per-console PCM voices and matching `VibrationEffect` waveforms at boot, with automatic 22:00-06:00 late-night softening.
- **True Android Default Home (`ROLE_HOME`):** Declares standard AOSP launcher flags (`clearTaskOnLaunch`, `stateNotNeeded`), snaps back to Home on `CATEGORY_HOME`, and offers a one-tap Android `RoleManager` prompt from Settings or Command Palette so Recents "Clear all" always stays in Nova.

---

## Install & Build

### Option 1: Obtainium (1-Click Auto-Updates)
Import [`obtainium.json`](../obtainium.json) into Obtainium on your handheld to track `nova.apk` releases automatically.

### Option 2: ADB Install
```sh
adb install -r nova.apk
adb shell appops set info.maxwellyoung.nova MANAGE_EXTERNAL_STORAGE allow
# Optional: set Nova as Android Default Home immediately
adb shell cmd package set-home-activity info.maxwellyoung.nova/.MainActivity
```

### Option 3: Build from Source (No Gradle)
Requires JDK 11+ and Android SDK (`build-tools` + `android-33` or newer):
```sh
cd shell && bash build.sh
# Runs 363 pure-Java host checks, compiles with -Xlint:all -Werror, outputs shell/outputs/nova.apk
```

---

## Verification Ledger

- **Host test suite:** `363/363` plain-Java logic, WCAG AA contrast, responsive multi-aspect, `AutoScan`, `ArtFetcher`, `DualScreenMath`, `Overrides`, `LastFrame`, `Prefs`, `History`, `Shelves`, `Notebook`, and `StorageAudit` checks pass under `-Xlint:all -Werror`.
- **Verified on physical Retroid Pocket Nova (Android 13, QCS8550, `1280x960` 120Hz):** Signed `221,740 B` (`217 KB`) APK installed and verified as active Default Home (`type=home`, clean logcat), simulated `1240x1080` `DualScreenPresentation` verified crash-free, 7 skins / 6 Desk Clocks / Roulette / Play Log / 3D Box Back / emulator launches verified on hardware; benchmark receipts (122 ms median cold start, 24 ms warm return, 93.1 MB PSS RAM, 0/462 jank at 60Hz) measured on the same device.
- **Open hardware tuning:** Physical Retroid Pocket 6 (16:9 120Hz) and physical AYN Thor dual AMOLED hands-on tuning are next once dev hardware is in hand.
