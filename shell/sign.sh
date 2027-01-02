#!/usr/bin/env bash
# Sign an aligned Koma APK: ./sign.sh outputs/koma-unsigned.apk -> outputs/koma.apk
# Needs only a JDK and apksigner (KOMA_APKSIGNER may point at it, or at apksigner.jar), so a CI
# build can be signed without an Android SDK. Uses KOMA_KEYSTORE (or ~/.config/koma/release.env
# when present). Set KOMA_RELEASE=1 to fail loudly if the release keystore is missing instead of
# falling back to a local debug key.
set -euo pipefail
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
BUILD="$ROOT/build"; OUT_APK="$ROOT/outputs/koma.apk"; COMPAT_APK="$ROOT/outputs/nova.apk"; MIN_SDK=30
IN="${1:?usage: sign.sh aligned.apk}"
die() { echo "sign: $*" >&2; exit 1; }; log() { echo "==> $*"; }
[[ -f "$IN" ]] || die "no such APK: $IN"
if [[ -z "${KOMA_KEYSTORE:-}" && -f "$HOME/.config/koma/release.env" ]]; then
  # shellcheck disable=SC1091
  source "$HOME/.config/koma/release.env"
fi
if [[ -n "${KOMA_KEYSTORE:-}" ]]; then
  KEYSTORE="$KOMA_KEYSTORE"; KEY_ALIAS="${KOMA_KEY_ALIAS:-koma}"; KEY_PASS="${KOMA_KEY_PASS:-}"
  [[ -f "$KEYSTORE" ]] || { echo "sign: KOMA_KEYSTORE not found: $KEYSTORE" >&2; exit 1; }
  [[ -n "$KEY_PASS" ]] || { echo "sign: KOMA_KEY_PASS is required for $KEYSTORE" >&2; exit 1; }
  SIGN_MODE="release"
else
  if [[ "${KOMA_RELEASE:-0}" == "1" ]]; then
    echo "sign: KOMA_RELEASE=1 requires KOMA_KEYSTORE / ~/.config/koma/release.env" >&2
    exit 1
  fi
  KEYSTORE="$BUILD/debug.keystore"; KEY_ALIAS=novadebug; KEY_PASS=android # local contributor debug fallback
  SIGN_MODE="debug"
fi

APKSIGNER="${KOMA_APKSIGNER:-}"
if [[ -z "$APKSIGNER" ]]; then
  for c in "${ANDROID_HOME:-}" "${ANDROID_SDK_ROOT:-}" "$HOME/Library/Android/sdk"; do
    [[ -n "$c" && -d "$c/build-tools" ]] || continue
    APKSIGNER="$(ls -d "$c"/build-tools/*/apksigner 2>/dev/null | sort -V | tail -1)"; [[ -n "$APKSIGNER" ]] && break
  done
fi
[[ -f "$APKSIGNER" ]] || die "no apksigner (set KOMA_APKSIGNER)"
apksigner() { if [[ "$APKSIGNER" == *.jar ]]; then java -jar "$APKSIGNER" "$@"; else "$APKSIGNER" "$@"; fi; }
mkdir -p "$BUILD" "$ROOT/outputs"

log sign
export KOMA_SIGN_PASS="$KEY_PASS"
if [[ ! -f "$KEYSTORE" && "$SIGN_MODE" == "debug" ]]; then
  keytool -genkeypair -noprompt -keystore "$KEYSTORE" -storetype PKCS12 -storepass:env KOMA_SIGN_PASS -keypass:env KOMA_SIGN_PASS \
    -alias "$KEY_ALIAS" -keyalg RSA -keysize 2048 -validity 3650 -dname "CN=Koma Local Debug, O=Local Build" >/dev/null
fi
if [[ "$SIGN_MODE" == "release" ]]; then
  [[ -n "${KOMA_LINEAGE:-}" && -f "${KOMA_LINEAGE:-}" ]] || die "release build requires KOMA_LINEAGE signing lineage file"
  [[ -n "${KOMA_OLD_KEYSTORE:-}" && -f "${KOMA_OLD_KEYSTORE:-}" ]] || die "release build requires KOMA_OLD_KEYSTORE for v3 rotation"
  export KOMA_OLD_SIGN_PASS="${KOMA_OLD_PASS:-android}"
  apksigner sign \
    --ks "$KOMA_OLD_KEYSTORE" --ks-key-alias "${KOMA_OLD_ALIAS:-novadebug}" --ks-pass env:KOMA_OLD_SIGN_PASS --key-pass env:KOMA_OLD_SIGN_PASS \
    --next-signer \
    --ks "$KEYSTORE" --ks-key-alias "$KEY_ALIAS" --ks-pass env:KOMA_SIGN_PASS --key-pass env:KOMA_SIGN_PASS \
    --lineage "$KOMA_LINEAGE" --v3-signing-enabled true --rotation-min-sdk-version "$MIN_SDK" \
    --out "$BUILD/koma.apk" "$IN"
else
  apksigner sign --ks "$KEYSTORE" --ks-key-alias "$KEY_ALIAS" --ks-pass env:KOMA_SIGN_PASS --key-pass env:KOMA_SIGN_PASS \
    --out "$BUILD/koma.apk" "$IN"
fi
rm -f "$BUILD/koma.apk.idsig"
apksigner verify --min-sdk-version "$MIN_SDK" --print-certs "$BUILD/koma.apk" | grep -E "certificate (DN|SHA-256)|Signer" || die "signature verification failed"
if [[ "$SIGN_MODE" == "release" ]]; then
  apksigner verify --min-sdk-version "$MIN_SDK" --verbose "$BUILD/koma.apk" | grep -q "Verified using v3 scheme (APK Signature Scheme v3): true" || die "missing v3 signature"
  apksigner lineage --in "$KOMA_LINEAGE" --print-certs | grep -q "CN=Koma Release" || die "lineage missing CN=Koma Release"
fi
cp "$BUILD/koma.apk" "$OUT_APK"; cp "$BUILD/koma.apk" "$COMPAT_APK"; log "APK ($SIGN_MODE) $OUT_APK"; shasum -a 256 "$OUT_APK"
