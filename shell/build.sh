#!/usr/bin/env bash
# Build Koma with plain SDK tools (no Gradle, no downloads): javac -> d8 -> aapt2 ->
# zipalign -> apksigner. Runs pure-Java logic tests first.
# Signing: uses KOMA_KEYSTORE (or ~/.config/koma/release.env when present). Set KOMA_RELEASE=1
# to fail loudly if the release keystore is missing instead of falling back to a local debug key.
set -euo pipefail
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
BUILD="$ROOT/build"; OUT_APK="$ROOT/outputs/koma.apk"; COMPAT_APK="$ROOT/outputs/nova.apk"
PACKAGE=info.maxwellyoung.nova; MIN_SDK=30; TARGET_SDK=33
VERSION_CODE="${NOVA_VERSION_CODE:-9}"; VERSION_NAME="${NOVA_VERSION_NAME:-0.2.7}"
if [[ -z "${KOMA_KEYSTORE:-}" && -f "$HOME/.config/koma/release.env" ]]; then
  # shellcheck disable=SC1091
  source "$HOME/.config/koma/release.env"
fi
if [[ -n "${KOMA_KEYSTORE:-}" ]]; then
  KEYSTORE="$KOMA_KEYSTORE"; KEY_ALIAS="${KOMA_KEY_ALIAS:-koma}"; KEY_PASS="${KOMA_KEY_PASS:-}"
  [[ -f "$KEYSTORE" ]] || { echo "build: KOMA_KEYSTORE not found: $KEYSTORE" >&2; exit 1; }
  [[ -n "$KEY_PASS" ]] || { echo "build: KOMA_KEY_PASS is required for $KEYSTORE" >&2; exit 1; }
  SIGN_MODE="release"
else
  if [[ "${KOMA_RELEASE:-0}" == "1" ]]; then
    echo "build: KOMA_RELEASE=1 requires KOMA_KEYSTORE / ~/.config/koma/release.env" >&2
    exit 1
  fi
  KEYSTORE="$BUILD/debug.keystore"; KEY_ALIAS=novadebug; KEY_PASS=android # local contributor debug fallback
  SIGN_MODE="debug"
fi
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

log "package, align, sign"
cp "$BUILD/resources.apk" "$BUILD/unaligned.apk"
(cd "$BUILD/dex" && zip -q -X "$BUILD/unaligned.apk" classes.dex)
"$BT/zipalign" -p -f 4 "$BUILD/unaligned.apk" "$BUILD/aligned.apk"
export KOMA_SIGN_PASS="$KEY_PASS"
if [[ ! -f "$KEYSTORE" && "$SIGN_MODE" == "debug" ]]; then
  keytool -genkeypair -noprompt -keystore "$KEYSTORE" -storetype PKCS12 -storepass:env KOMA_SIGN_PASS -keypass:env KOMA_SIGN_PASS \
    -alias "$KEY_ALIAS" -keyalg RSA -keysize 2048 -validity 3650 -dname "CN=Koma Local Debug, O=Local Build" >/dev/null
fi
if [[ "$SIGN_MODE" == "release" ]]; then
  [[ -n "${KOMA_LINEAGE:-}" && -f "${KOMA_LINEAGE:-}" ]] || die "release build requires KOMA_LINEAGE signing lineage file"
  [[ -n "${KOMA_OLD_KEYSTORE:-}" && -f "${KOMA_OLD_KEYSTORE:-}" ]] || die "release build requires KOMA_OLD_KEYSTORE for v3 rotation"
  export KOMA_OLD_SIGN_PASS="${KOMA_OLD_PASS:-android}"
  "$BT/apksigner" sign \
    --ks "$KOMA_OLD_KEYSTORE" --ks-key-alias "${KOMA_OLD_ALIAS:-novadebug}" --ks-pass env:KOMA_OLD_SIGN_PASS --key-pass env:KOMA_OLD_SIGN_PASS \
    --next-signer \
    --ks "$KEYSTORE" --ks-key-alias "$KEY_ALIAS" --ks-pass env:KOMA_SIGN_PASS --key-pass env:KOMA_SIGN_PASS \
    --lineage "$KOMA_LINEAGE" --v3-signing-enabled true --rotation-min-sdk-version "$MIN_SDK" \
    --out "$BUILD/koma.apk" "$BUILD/aligned.apk"
else
  "$BT/apksigner" sign --ks "$KEYSTORE" --ks-key-alias "$KEY_ALIAS" --ks-pass env:KOMA_SIGN_PASS --key-pass env:KOMA_SIGN_PASS \
    --out "$BUILD/koma.apk" "$BUILD/aligned.apk"
fi
rm -f "$BUILD/koma.apk.idsig"
"$BT/apksigner" verify --min-sdk-version "$MIN_SDK" --print-certs "$BUILD/koma.apk" | grep -E "certificate (DN|SHA-256)|Signer" || die "signature verification failed"
if [[ "$SIGN_MODE" == "release" ]]; then
  "$BT/apksigner" verify --min-sdk-version "$MIN_SDK" --verbose "$BUILD/koma.apk" | grep -q "Verified using v3 scheme (APK Signature Scheme v3): true" || die "missing v3 signature"
  "$BT/apksigner" lineage --in "$KOMA_LINEAGE" --print-certs | grep -q "CN=Koma Release" || die "lineage missing CN=Koma Release"
fi
"$BT/aapt2" dump badging "$BUILD/koma.apk" | grep -E "^(package|launchable-activity):"
mkdir -p "$(dirname "$OUT_APK")"; cp "$BUILD/koma.apk" "$OUT_APK"; cp "$BUILD/koma.apk" "$COMPAT_APK"; log "APK ($SIGN_MODE) $OUT_APK"; shasum -a 256 "$OUT_APK"
