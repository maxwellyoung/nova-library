# The back of the case

**How Koma fits an Android handheld launcher into 256.5 KiB**
[Maxwell Young](https://dev.maxwellyoung.info/) · [Try the browser demo](https://koma-launcher.vercel.app/) · [Download v0.2.8](https://github.com/maxwellyoung/nova-library/releases/tag/v0.2.8)

A save file can put you back in the right room. It can’t tell you why you went there.

Koma gives each game a second surface. Pull L2 on the cover and the case turns over. On the back, a short note sits beside the latest matching screenshot or save preview Koma can find. A reminder as small as “go back for the key” can be enough.

## Drawing the turn

The main interface is a custom Android View. In [NovaView.java](src/info/maxwellyoung/nova/NovaView.java), `drawFlippedCover` turns a single animation value into an angle from 0 to 180 degrees. After 90 degrees, it switches faces and subtracts 180 degrees from the rotation so the text on the back reads forwards.

At the midpoint the cover is almost edge-on. A flat image would practically disappear. Koma draws an offset layer whose displacement follows the sine of the angle. It peaks halfway through the turn and falls to zero when either face is flat. A PlayStation jewel case gets a pale edge. A DVD case gets a darker, thicker one.

Drawing directly gives the launcher control over those details. It also means taking responsibility for text fitting, touch targets, controller focus and redraw timing. The view schedules another animation frame while the shelf is moving. Two worker threads decode images, and the artwork cache has a 56 MiB limit. The tiny download tells you very little about memory use.

## Finding a frame without opening a save

[LastFrame.java](src/info/maxwellyoung/nova/LastFrame.java) looks for files such as RetroArch state thumbnails and screenshots using the game filename. An image can be missing, stale or unrelated to the slot you plan to load. The launcher presents the image as a clue. The emulator still owns the save and loads it.

This boundary also makes the lookup testable. The matching code runs on an ordinary JVM, so [the test suite](test/LogicTests.java) can exercise filenames and directories without booting Android.

## Telling the time through a game

Left alone on a charger, Koma becomes a clock. [DeskClock.java](src/info/maxwellyoung/nova/DeskClock.java) uses the numerals as a window onto the last game you played. When the minute turns, the figures roll and the picture behind them stays still.

Game frames are often dark, and a dark picture makes an unreadable clock. Koma trims the black bars, finds the busiest part of the frame, then lifts the shadows until every part of a numeral stands clear of black. Old consoles drew few pixels, so those scale by whole numbers and stay square. Box art is a last resort: cut into digits it turns to scraps of lettering, so only its colours are used.

## Where the bytes go

The [build script](build.sh) compiles Java with javac, converts it to DEX with D8, packages resources with AAPT2, then aligns and signs the APK. No bundled box art or sound library ships in the app. [Synth.java](src/info/maxwellyoung/nova/Synth.java) generates short 24 kHz PCM buffers for button sounds.

| Signed v0.2.8 APK | Bytes |
| --- | ---: |
| Compressed classes.dex | 248,068 |
| Android manifest, resources and icon entries | 3,158 |
| Signature entries, signing block, alignment and ZIP overhead | 11,474 |
| **Download** | **262,700** |

To check the breakdown, run `unzip -lv koma.apk` and `wc -c < koma.apk` on the release. The last row before the total is the file size minus the code and resource entries. A different SDK or signing configuration can change it.

## What the demo proves

The browser version simulates the interaction with sample games. It lets you try the shelf, the case flip and the experimental second screen. It cannot measure Android frame pacing, input latency, emulator compatibility or battery use. The [hardware notes](README.md) distinguish earlier measurements from this release.
