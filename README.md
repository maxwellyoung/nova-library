# Koma

A controller-first home screen for Android handhelds, designed and built by [Maxwell Young](https://dev.maxwellyoung.info/).

[**Try the interactive demo**](https://koma-launcher.vercel.app/) · [**Download the APK**](https://github.com/maxwellyoung/nova-library/releases/latest/download/koma.apk) · [Release notes and checksums](https://github.com/maxwellyoung/nova-library/releases/latest)

[![Koma browser demo with a sample library](showcase/og-koma.png)](https://koma-launcher.vercel.app/)

Flip a case with **L2** to see where you stopped. Koma pairs your note with a matching screenshot or save preview when one is available. Launch the game and load your save in the emulator.

## Try the public beta

1. On an Android 11+ handheld, download and open `koma.apk`. If prompted, allow your browser to install this app. You can turn that permission off afterwards.
2. Open Koma like any other app. Grant **All files access** for library scanning. Bring your own games, BIOS files where required, and emulators.
3. Open **R2 → Emulator & DroidDeck Setup** to check the installed players. Try launching a game and returning to the shelf before changing your default launcher.
4. To switch to Koma or back to your previous launcher, go to **Settings → Apps → Default apps → Home app**. Names vary by device.

Use **R2 → Check for updates**, or import [the Obtainium configuration](obtainium.json). The package remains `info.maxwellyoung.nova` for existing installs. Back up important data before testing a beta. If an update fails, keep the existing installation and [report the issue](https://github.com/maxwellyoung/nova-library/issues).

## What runs where

- **Android** · Plain Java and Android Canvas, with no third-party runtime libraries. [How the case flip works](shell/DESIGN.md) · [Build instructions, signing certificate and hardware notes](shell/README.md).
- **Browser** · An interactive simulation with sample data. Use the arrow keys to browse, **L** to flip, **T** for skins and **C** for the clock. The demo cannot start emulators. Dual-screen Android support is experimental.
- **Earlier Nova project** · The [Pegasus theme and optional native patches](NOVA.md) live here for existing users. Koma runs independently of Pegasus.

## Privacy and feedback

Storage access lets Koma find games, artwork and previews. Package visibility lets it identify installed apps. Artwork lookup sends game names to Libretro’s thumbnail service, or Steam app numbers to Steam’s image server, and only when you ask for it. Update checks contact GitHub. Koma has no ads or analytics.

For bug reports, include the device, Android and Koma versions, emulator, steps, and what happened. Remove personal file paths and account details. Please keep games, BIOS files and saves out of reports.

[GPL-3.0-or-later](LICENSE.md) · [Credits and asset provenance](PROVENANCE.md)
