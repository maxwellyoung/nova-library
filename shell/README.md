# Nova shell (native successor)

Product truth: the Nova's library as its own Android app, built from first principles. No Pegasus, Qt, Gradle, Kotlin or third-party libraries: plain Java on the Android framework, every screen drawn on one Canvas, and a focus engine we own. It reads the same catalogue as the Pegasus build and keeps the honesty rules (Play only when it can start; unknown stays unknown).
Design basis: the Nova theme's palette and type at 1280×960, controller first, covers keep their shape.
Avoid: settings changes, network services, inferred progress, autoplay or anything that writes outside Nova's own folder.

Decision (2026-12-01): leaving Pegasus became the primary direction, with a first-principles build. It's dependency-free rather than the Kotlin/Compose candidate in [the foundation decision](../docs/decisions/2026-11-08-frontend-foundation.md). It installs beside the Pegasus build (`info.maxwellyoung.library`), which stays available as a rollback until parity is shown on the device.

## Feel (council round 1, 2026-12-02)

After the first hands-on pass rolled back to Pegasus as Home, a multi-model review round (Opus 3/10, Sol 3.5, Neon 3.5) agreed the gap was feel, not features. Round 1 changed:

- Return from a game keeps the library and decoded covers (reload only when `metadata.txt` changes); readiness is rechecked on a worker; covers decode off the UI thread and fade in. Measured warm return: 78 ms (`am start -W`, HOT).
- Focus, scroll and the focused cover's lift ease toward their targets (one time constant); screens slide 36 px with a fade instead of a black veil. 12 rapid D-pad moves: 0 janky frames, p99 7 ms (`dumpsys gfxinfo`).
- Home: covers at one height in their own shape, the focused one lifts; the focused game's art washes the background; time and battery in the header (immersive mode hides the status bar); hints are key caps and only list what works.
- Back from a game, Home focuses it and offers **Start: write where you stopped**.
- Disc sets (`x-disc-set-id`) are one row ("2 discs") with Play Disc 1 / Disc 2 on Details; console lists put games that can start first.
- Haptics (tick, confirm, edge) and system click sounds follow the device's own touch-feedback settings. Holding the stick repeats on a timer and speeds up.

Round 2 (Opus 5.5, Sol 5.5, Neon 6.5) found correctness cracks, fixed after: focus follows the item by id when a list reorders, and input waits for the new screen's first draw; disc sets are one game for readiness, notes (`noteKey`), history, search and the return prompt, and Details plays the disc it was opened on first; readiness is never checked on the UI thread ("Checking…" until the worker lands; Play always rechecks); cover shapes load off the UI thread and ease in; the edge haptic fires once per push; the launched game survives Nova being killed (saved in preferences); the clock ticks; the Library row slides back when you leave it; Home's A says Details when the game can't start.

Rounds 3–5 (Opus 8.0 → 8.5 → 8.5, Sol 6.5 → 7.5 → 8.0, Neon 8.0 → 8.8 → 9.3) upgraded craft and closed lifecycle/persistence/input cracks:
- **Visual craft & 4:3 layout:** ported the repo's monochrome console marks into zero-dependency cached Android `Path`s (`PlatformMarks.java`); area-balanced Home covers keeping exact native ratios with 1px hairline rims, uniform 26 px gaps, flush `x = 64` spine, and `DST_OUT` transparent edge fades (zero ambient seam); flush `x = 812` list previews with metadata immediately below the art; raised `FAINT`/`QUIET` contrast; pinned top-right tabular clock/battery cluster.
- **Cold return & PS2 launch verified on the Nova:** fixed a cold-return NPE where `onResume()` wrote `nova-away` before `load()` initialized `history`. Verified PS2 (`SSX 3` via NetherSX2 `{file.uri}` warm-up) + `am kill` + cold return (**110 ms**, zero crashes). Delayed NetherSX2 launches now record history only after Android accepts the game intent and cancel cleanly on destroy. Measured fast D-pad navigation: **0 janky frames across 462 frames**, p99 = 9 ms.
- **Touch, keyboard & atomic saves:** added Home touch tap/swipe with focus-in-place, keyboard tail-scrolling (`fitTail`), Shift/CAPS + punctuation + `Y` Space + exact 1070 px grid, atomic `IOException` rollback + `fsync` before rename in both `Notebook` and `Shelves`, and unified multi-disc favourites/picker handling.

Still unverified by hand: physical button feel and A/B mapping (including Home A=Play vs list A=Details), left stick feel, haptic motor strength, and pocket sleep/wake.

## 100x hardware OS features

Built dependency-free on the same single-Canvas architecture (**129 KB APK**, 147 logic checks, `-Xlint:all -Werror`):

- **Zero-Config Drop-In Auto-Discovery & Showcase Mode (`AutoScan.java`):** Works out of the box on any Android handheld (Retroid, Odin, Anbernic, etc.). If `personal-library/metadata.txt` exists, Nova uses it untouched. Otherwise it scans `/sdcard/ROMs` (and `Roms`/`Games`) across 14 consoles, links existing ES-DE/local box art, and generates launch intents only for emulators actually installed (`RetroArch`, `Dolphin`, `NetherSX2`, `DuckStation`, `PPSSPP`, `melonDS`). On a device with zero ROMs, opens a curated 8-game **Showcase Mode** so anyone can feel the skins, 3D flip, Roulette, and synth in 3 seconds.
- **Procedural Console Acoustics & Material Haptics (`Synth.java`):** Zero audio files. Pre-synthesises tiny 24 kHz PCM voices (`AudioTrack MODE_STATIC`) tuned per console (SNES SPC wood pluck, PS1/PS2 crystal chime, GBC/GBA 2-bit square blip, N64/GameCube snap, Dreamcast VMU chirp, Xbox warm sub-click), a two-stage mechanical **cartridge-seat** launch thump + `VibrationEffect` waveform, and automatic late-night gain softening (22:00–06:00). Respects silent mode and Android haptic settings; toggleable live from the Command Palette.
- **3D Extruded Box Flip & Living Last-Frame Memory Cartridge (`L2`, `LastFrame.java`):** Flips the focused cover 180° in 3D perspective (`android.graphics.Camera`) with physical case spine thickness. Reads real RetroArch save-state thumbnails (`states/**/<rom>.state*.png`) and screenshots off the UI thread, renders your stopping note slip, and reads optional local field manuals from `Android/data/info.maxwellyoung.nova/files/manuals/<title-or-basename>.txt`.
- **Adaptive Cover Aura, Gyro Foil, Surface Grain & Launch Bloom:** Extracts a restrained chromatic accent color from each cover off the UI thread to subtly tint the focus aura on dark skins; foreground-only tilt drives subtle physical parallax + material-matched specular foil sheen; **Analogue Paper**/**Famicom Cream** draw a procedural archival paper micro-grain and **DMG Olive** draws a 4×4 Game Boy LCD dot-matrix grid; fast shelf scrolling tilts covers gently in 3D (`rotateY`), and pressing `A Play` triggers a 140 ms cover launch bloom.
- **Live Hardware Skins (`Themes.java`):** Instant 180 ms ARGB morph across 5 WCAG-checked skins — **Obsidian**, **Analogue Paper**, **DMG Olive**, **Famicom Cream**, and **OLED Stealth** — persisted in Nova's own preferences.
- **Omarchy-Style Command Palette (`L1 + R1` or `R2`, or tap the top-right clock/battery):** Global floating command launcher to cycle skins live, launch Roulette, flip the focused box, mute/unmute hardware acoustics, or jump straight to Search, Collections, Apps, or any console.
- **Mechanical Roulette (`Select` on Home, or Shake while open):** Decelerating mechanical wheel with escalating ratchet ticks & haptics over ready games (toggling *Your Rotation* vs *All ready* with `Y`).
- **1-Tap Goodnight Bookmark Chips:** Stopping-note keyboard includes 4 instant chips (`Before boss`, `New area`, `Need to grind`, `Mid-stage`) above the number row.

All changes are compiled into `shell/outputs/nova.apk` (129 KB); on-device verification of these 100x features is pending a charge + `adb install -r shell/outputs/nova.apk`.

## What it reads and writes

| | Path | Access |
| --- | --- | --- |
| Catalogue | `/sdcard/pegasus-frontend/personal-library/metadata.txt` and `art/` | read-only, shared with the Pegasus build |
| History | `Android/data/info.maxwellyoung.nova/files/history.tsv` | Nova's own, append-only |
| Pins | `…/files/pins.txt` | Nova's own |
| Pegasus import | `…/files/import/pegasus-plays.tsv` → renamed `.imported.tsv` | once |

History sources: `pegasus-launch` (imported; Pegasus's 0–5 s "durations" aren't kept, because it can't see play on Android), `nova-launch`, and `nova-away` (time until Nova was back in front: not play time).

## Launching

Routes are the catalogue's `am start` lines. `LaunchSpec` parses only what it understands and refuses anything else with a reason. It expands `{file.path}`, `{file.uri}`, `{file.dir}`, `{file.name}` and `{file.basename}`, where `{file.uri}` is served read-only by Nova's own non-exported `FilesProvider` with a per-launch grant. NetherSX2 gets the same warm-up Pegasus used. Play is offered only when the route is validated in the catalogue, parses, its app is installed and resolves, and the file exists.

## Build, install, verify

```sh
shell/build.sh                         # logic tests, then javac/d8/aapt2/apksigner -> shell/outputs/nova.apk
adb install -r shell/outputs/nova.apk
adb shell appops set info.maxwellyoung.nova MANAGE_EXTERNAL_STORAGE allow
python3 shell/tools/export_pegasus_state.py stats.db personal-library.json OUT   # then push OUT/* to …/files/
```

Verified on the physical Nova, 2026-12-01:

- Home shows Continue from the imported 127 Pegasus launches, with real covers.
- Library tiles show honest ready counts, for example PS1 "2 of 4 ready".
- With the D-pad: Down to SNES, A opens the list, focus moves, and the cover and status follow.
- Details → Play started Chrono Trigger in RetroArch (62.8 fps). Coming back reopened the same Details with focus on Play, and history gained `nova-launch` and `nova-away` (13 s).
- 101 of 101 catalogue launch routes parse (logic test against the real catalogue).

Not yet verified:

- physical buttons (the checks used `adb input keyevent`; the Nova's own A/B mapping is untested)
- the left stick
- PS2/NetherSX2 and GameCube launches through `{file.uri}`
- sleep and wake
- running as the Home app

## Home app

Nova has been the Nova's default Home since 2026-12-01 (set with `cmd package set-home-activity`; Home verified to open it). Rollback:

```sh
adb shell cmd package set-home-activity info.maxwellyoung.library/org.pegasus_frontend.android.MainActivity
```

## Parity with the Pegasus build

Nova Shell carries over the four core local groups: search/filters/sort, shelves and favourites, saves and notes, and the foundation for an optional cloud library.

| Pegasus-build feature | Nova shell | Device check |
| --- | --- | --- |
| Home: recent, Home picks, pins | Continue from history; pins and picks when there's no history | Yes |
| Library by console, Details, Play | Yes | Yes (Chrono Trigger via RetroArch) |
| Apps, Steam → Open DroidDeck | Yes | Apps not yet clicked through |
| Search, console/status filters, sort | All games: accent-insensitive, every word must match; Everything/Ready/Not ready/Favourites; A–Z/Recent/Console | Yes ("mario", Ready: 11) |
| Favourites (Y anywhere), pins, Your rotation (12), named shelves (8 × 24), rename/kind/order/delete-when-empty, edit order | `Shelves` (`shelves.tsv`), rules from ROTATION.md and DISCOVERY-SHELVES.md | Yes (created, edited, removed, deleted) |
| Stopping notes | `Notebook` per edition: text notes, reversible clear, stopping note on Home and Details | Logic tests only; screenshots and image marks not carried over |
| Save copies (read-only list, Check copy) | `SaveCopies`, the real bundle copied to `…/files/save-copies-v1` | The real bundle verifies (2 of 2 intact) on host; on-device screen pending |
| Failure reports | Not carried over: the Pegasus module only reports save-copy/theme/Cloud failures inside that build | — |
| Cloud library (RomM) and download queue | Not yet: the Pegasus enrollment is encrypted with that app's Keystore key, so sign-in has to be entered again | — |
| Optional external progress sync (`DeviceLibrary`) | Not yet migrated; existing Pegasus build remains installed alongside Nova Shell until reconciled | — |
| Multi-disc picker, Checks/Controls cards, controller check, HakuX guide, PC runtime choice, phone audio | Not carried over | — |
