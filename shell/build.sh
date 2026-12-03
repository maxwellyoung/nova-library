#!/usr/bin/env bash
# Build the Nova shell with plain SDK tools (no Gradle, no downloads): javac -> d8 -> aapt2 ->
# zipalign -> apksigner, as Nova Links does. Runs the logic tests first.
# Output: shell/outputs/nova.apk, signed with a local throwaway key kept in shell/build/.
set -euo pipefail
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
BUILD="$ROOT/build"; OUT_APK="$ROOT/outputs/nova.apk"
PACKAGE=info.maxwellyoung.nova; MIN_SDK=30; TARGET_SDK=33
VERSION_CODE="${NOVA_VERSION_CODE:-2}"; VERSION_NAME="${NOVA_VERSION_NAME:-0.2.0}"
KEYSTORE="$BUILD/debug.keystore"; KEY_ALIAS=novadebug; KEY_PASS=android # local throwaway key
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
LOGIC=(Catalogue LaunchSpec Focus History Shelves Query Json SaveCopies Notebook Themes LastFrame AutoScan GamepadInput Hotkeys StorageAudit Parked Beaten Prefs SessionTags Overrides ArtFetcher DualScreenMath SelfUpdate CrashGuard SetupHub)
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

log "package, align, sign"
cp "$BUILD/resources.apk" "$BUILD/unaligned.apk"
(cd "$BUILD/dex" && zip -q -X "$BUILD/unaligned.apk" classes.dex)
"$BT/zipalign" -p -f 4 "$BUILD/unaligned.apk" "$BUILD/aligned.apk"
if [[ ! -f "$KEYSTORE" ]]; then
  keytool -genkeypair -noprompt -keystore "$KEYSTORE" -storetype PKCS12 -storepass "$KEY_PASS" -keypass "$KEY_PASS" \
    -alias "$KEY_ALIAS" -keyalg RSA -keysize 2048 -validity 3650 -dname "CN=Nova Debug, O=Local Debug Build" >/dev/null
fi
"$BT/apksigner" sign --ks "$KEYSTORE" --ks-key-alias "$KEY_ALIAS" --ks-pass "pass:$KEY_PASS" --key-pass "pass:$KEY_PASS" \
  --out "$BUILD/nova.apk" "$BUILD/aligned.apk"; rm -f "$BUILD/nova.apk.idsig"
"$BT/apksigner" verify --min-sdk-version "$MIN_SDK" "$BUILD/nova.apk" || die "signature verification failed"
"$BT/aapt2" dump badging "$BUILD/nova.apk" | grep -E "^(package|launchable-activity):"
mkdir -p "$(dirname "$OUT_APK")"; cp "$BUILD/nova.apk" "$OUT_APK"; log "APK $OUT_APK"; shasum -a 256 "$OUT_APK"
