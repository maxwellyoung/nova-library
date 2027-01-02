#!/usr/bin/env bash
# Build Koma with plain SDK tools (no Gradle, no downloads): javac -> d8 -> aapt2 ->
# zipalign -> apksigner. Runs pure-Java logic tests first.
# Signing lives in sign.sh. KOMA_UNSIGNED=1 stops before it and leaves outputs/koma-unsigned.apk,
# which is what CI does: the keys never leave the machine that signs.
set -euo pipefail
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
BUILD="$ROOT/build"
MIN_SDK=30; TARGET_SDK=33
VERSION_CODE="${NOVA_VERSION_CODE:-10}"; VERSION_NAME="${NOVA_VERSION_NAME:-0.2.8}"
die() { echo "build: $*" >&2; exit 1; }; log() { echo "==> $*"; }

SDK=""
for c in "${ANDROID_HOME:-}" "${ANDROID_SDK_ROOT:-}" "$HOME/Library/Android/sdk"; do
  [[ -n "$c" && -d "$c/build-tools" && -d "$c/platforms" ]] && { SDK="$c"; break; }
done
[[ -n "$SDK" ]] || die "no Android SDK found (set ANDROID_HOME)"
BT=""; for d in $(ls "$SDK/build-tools" | sort -V -r); do
  [[ -x "$SDK/build-tools/$d/aapt2" && -x "$SDK/build-tools/$d/apksigner" && -x "$SDK/build-tools/$d/d8" ]] && { BT="$SDK/build-tools/$d"; break; }
done; [[ -n "$BT" ]] || die "no build-tools with aapt2/apksigner/d8"
JAR=""; for l in $(ls "$SDK/platforms" | sed -n 's/^android-\([0-9]*\)$/\1/p' | sort -n -r); do
  (( l >= TARGET_SDK )) && [[ -f "$SDK/platforms/android-$l/android.jar" ]] && { JAR="$SDK/platforms/android-$l/android.jar"; break; }
done; [[ -n "$JAR" ]] || die "need platform android-$TARGET_SDK or newer"

rm -rf "$BUILD/gen" "$BUILD/classes" "$BUILD/dex" "$BUILD/test" "$BUILD"/*.apk "$BUILD/res.zip"
mkdir -p "$BUILD/gen" "$BUILD/classes" "$BUILD/dex" "$BUILD/test"

log "logic tests"
LOGIC=(Catalogue LaunchSpec Focus History Shelves Query Json SaveCopies Notebook Themes LastFrame AutoScan GamepadInput Hotkeys StorageAudit Parked Beaten Prefs SessionTags Overrides ArtFetcher DualScreenMath SelfUpdate CrashGuard SetupHub DroidDeck)
javac -encoding UTF-8 --release 11 -d "$BUILD/test" $(printf "$ROOT/src/info/maxwellyoung/nova/%s.java " "${LOGIC[@]}") "$ROOT/test/LogicTests.java"
java -ea -cp "$BUILD/test" LogicTests

log aapt2
"$BT/aapt2" compile --dir "$ROOT/res" -o "$BUILD/res.zip"
"$BT/aapt2" link -o "$BUILD/resources.apk" -I "$JAR" --manifest "$ROOT/AndroidManifest.xml" \
  --java "$BUILD/gen" --min-sdk-version "$MIN_SDK" --target-sdk-version "$TARGET_SDK" \
  --version-code "$VERSION_CODE" --version-name "$VERSION_NAME" "$BUILD/res.zip"
log javac
SRCS=(); while IFS= read -r f; do SRCS+=("$f"); done < <(find "$ROOT/src" "$BUILD/gen" -name '*.java' | sort)
javac -encoding UTF-8 --release 11 -Xlint:all -Xlint:-options -Werror -classpath "$JAR" -d "$BUILD/classes" "${SRCS[@]}"
log d8
CLS=(); while IFS= read -r f; do CLS+=("$f"); done < <(find "$BUILD/classes" -name '*.class' | sort)
"$BT/d8" --min-api "$MIN_SDK" --lib "$JAR" --output "$BUILD/dex" "${CLS[@]}"

log "package, align"
cp "$BUILD/resources.apk" "$BUILD/unaligned.apk"
(cd "$BUILD/dex" && zip -q -X "$BUILD/unaligned.apk" classes.dex)
"$BT/zipalign" -p -f 4 "$BUILD/unaligned.apk" "$BUILD/aligned.apk"
"$BT/aapt2" dump badging "$BUILD/aligned.apk" | grep -E "^(package|launchable-activity):"
mkdir -p "$ROOT/outputs"
if [[ "${KOMA_UNSIGNED:-0}" == "1" ]]; then
  # Koma's classes plus the clock renderer in test/, runnable with app_process (see test/ClockSheet.java).
  mkdir -p "$BUILD/sheet"
  javac -encoding UTF-8 --release 11 -Xlint:-options -classpath "$JAR:$BUILD/classes" -d "$BUILD/sheet" "$ROOT/test/ClockSheet.java"
  "$BT/d8" --min-api "$MIN_SDK" --lib "$JAR" --output "$ROOT/outputs/clocksheet.jar" "${CLS[@]}" "$BUILD"/sheet/info/maxwellyoung/nova/*.class
  cp "$BUILD/aligned.apk" "$ROOT/outputs/koma-unsigned.apk"; log "APK (unsigned) $ROOT/outputs/koma-unsigned.apk"; exit 0
fi
KOMA_APKSIGNER="$BT/apksigner" exec "$ROOT/sign.sh" "$BUILD/aligned.apk"
