#!/usr/bin/env bash
# Turns one signed Android App Bundle into every installable release format, verifies each file and packs them
# into separately downloadable ZIP archives with SHA-256 checksums.
#
# Required environment:
#   AAB                  signed app bundle
#   BUNDLETOOL           bundletool-all jar
#   OUT                  output folder (created, must be empty or absent)
#   KEYSTORE_FILE KEYSTORE_PASSWORD KEY_ALIAS KEY_PASSWORD     release signing key (never printed)
#   EXPECTED_CERT_SHA256 certificate fingerprint every APK must be signed with
# Optional: APKSIGNER, ZIPALIGN (default: newest Android build-tools), SOURCE_DATE_EPOCH (archive timestamps)
set -euo pipefail

: "${AAB:?}" "${BUNDLETOOL:?}" "${OUT:?}" "${KEYSTORE_FILE:?}" "${KEYSTORE_PASSWORD:?}" "${KEY_ALIAS:?}" "${KEY_PASSWORD:?}" "${EXPECTED_CERT_SHA256:?}"
ABIS=(arm64-v8a armeabi-v7a x86_64 x86)
newest() { ls -d "${ANDROID_HOME:?ANDROID_HOME is not set}"/build-tools/*/"$1" | sort -V | tail -n 1; }
APKSIGNER=${APKSIGNER:-$(newest apksigner)}
ZIPALIGN=${ZIPALIGN:-$(newest zipalign)}
SCRIPTS=$(cd "$(dirname "$0")" && pwd)

fail() { echo "::error::$*" >&2; exit 1; }
[ -s "$AAB" ] || fail "App bundle not found: $AAB"
[ ! -e "$OUT" ] || [ -z "$(ls -A "$OUT")" ] || fail "$OUT is not empty"
mkdir -p "$OUT"
OUT=$(cd "$OUT" && pwd)
WORK=$(mktemp -d)
trap 'rm -rf "$WORK"' EXIT

# The same trimming Gradle applies to pasted secrets. Passwords go through 0600 files, never the command line.
trim() { printf '%s' "$1" | sed 's/^[[:space:]]*//;s/[[:space:]]*$//'; }
KS_PASS=$(trim "$KEYSTORE_PASSWORD"); K_ALIAS=$(trim "$KEY_ALIAS"); K_PASS=$(trim "$KEY_PASSWORD")
export KS_PASS K_PASS
(umask 077; printf '%s' "$KS_PASS" > "$WORK/ks.pass"; printf '%s' "$K_PASS" > "$WORK/key.pass")
EXPECTED=$(printf '%s' "$EXPECTED_CERT_SHA256" | tr -d ': \r\n\t' | tr 'A-F' 'a-f')

bundletool() { java -jar "$BUNDLETOOL" "$@"; }
manifest() { bundletool dump manifest --bundle="$AAB" --xpath="$1" | tr -d '\r\n'; }

sign_apk() { # in out
  "$APKSIGNER" sign --ks "$KEYSTORE_FILE" --ks-key-alias "$K_ALIAS" --ks-pass env:KS_PASS --key-pass env:K_PASS \
    --v1-signing-enabled true --v2-signing-enabled true --v3-signing-enabled true --v4-signing-enabled true \
    --out "$2" "$1"
}

check_cert() { # apksigner-output name
  local got
  got=$(printf '%s\n' "$1" | awk '/certificate SHA-256 digest/{print $NF}' | tr -d ':' | tr 'A-F' 'a-f' | sort -u)
  [ "$got" = "$EXPECTED" ] || fail "$2 is not signed with the release certificate"
}

verify_apk() { # apk (with its .idsig beside it)
  local out v1 name
  name=$(basename "$1")
  unzip -tqq "$1" || fail "$name is a damaged ZIP"
  "$ZIPALIGN" -c 4 "$1" > /dev/null || fail "$name is not zip-aligned"
  out=$("$APKSIGNER" verify --verbose --print-certs --v4-signature-file "$1.idsig" "$1") || fail "$name: signature does not verify"
  for scheme in "v2 scheme (APK Signature Scheme v2)" "v3 scheme (APK Signature Scheme v3)" "v4 scheme (APK Signature Scheme v4)"; do
    grep -qF "Verified using $scheme: true" <<<"$out" || fail "$name: $scheme missing"
  done
  # apksigner only checks V1 the way an Android 6 device would.
  v1=$("$APKSIGNER" verify --verbose --min-sdk-version 21 --max-sdk-version 23 "$1") || fail "$name: V1 signature does not verify"
  grep -qF "Verified using v1 scheme (JAR signing): true" <<<"$v1" || fail "$name: V1 scheme missing"
  check_cert "$out" "$name"
  echo "verified $name"
}

abis_in() { unzip -Z1 "$1" | awk -F/ '$1=="lib" && NF>2 {print $2}' | sort -u | tr '\n' ' ' | sed 's/ $//'; }

echo "== Validate the bundle"
bundletool validate --bundle="$AAB" > /dev/null || fail "bundletool validate failed"
PACKAGE=$(manifest '/manifest/@package')
VERSION_CODE=$(manifest '/manifest/@android:versionCode')
VERSION_NAME=$(manifest '/manifest/@android:versionName')
MIN_SDK=$(manifest '/manifest/uses-sdk/@android:minSdkVersion')
TARGET_SDK=$(manifest '/manifest/uses-sdk/@android:targetSdkVersion')
[ -n "$PACKAGE" ] && [ -n "$VERSION_CODE" ] || fail "Could not read package name and version from the bundle"
echo "$PACKAGE $VERSION_NAME ($VERSION_CODE), minSdk $MIN_SDK, targetSdk $TARGET_SDK"

SIGNING=(--ks="$KEYSTORE_FILE" --ks-key-alias="$K_ALIAS" --ks-pass="file:$WORK/ks.pass" --key-pass="file:$WORK/key.pass")

echo "== Universal APK"
bundletool build-apks --bundle="$AAB" --output="$WORK/universal.apks" --mode=universal "${SIGNING[@]}"
unzip -p "$WORK/universal.apks" universal.apk > "$WORK/universal-unsigned-layout.apk"
[ -s "$WORK/universal-unsigned-layout.apk" ] || fail "bundletool produced no universal APK"
"$ZIPALIGN" -f 4 "$WORK/universal-unsigned-layout.apk" "$WORK/universal.aligned.apk"
sign_apk "$WORK/universal.aligned.apk" "$WORK/universal.apk"
verify_apk "$WORK/universal.apk"
[ "$(abis_in "$WORK/universal.apk")" = "arm64-v8a armeabi-v7a x86 x86_64" ] || fail "universal APK has ABIs: $(abis_in "$WORK/universal.apk")"
"$SCRIPTS/verify-native.sh" "$WORK/universal.apk" "${ABIS[@]}"

echo "== One APK per architecture (the universal APK without the other architectures' libraries)"
for abi in "${ABIS[@]}"; do
  cp "$WORK/universal-unsigned-layout.apk" "$WORK/$abi.tmp.apk"
  others=()
  for other in "${ABIS[@]}"; do [ "$other" = "$abi" ] || others+=("lib/$other/*"); done
  zip -q -d "$WORK/$abi.tmp.apk" "${others[@]}"
  "$ZIPALIGN" -f 4 "$WORK/$abi.tmp.apk" "$WORK/$abi.aligned.apk"
  sign_apk "$WORK/$abi.aligned.apk" "$WORK/$abi.apk"
  verify_apk "$WORK/$abi.apk"
  [ "$(abis_in "$WORK/$abi.apk")" = "$abi" ] || fail "$abi APK contains: $(abis_in "$WORK/$abi.apk")"
  "$SCRIPTS/verify-native.sh" "$WORK/$abi.apk" "$abi"
done

echo "== APKS (split APK set for bundletool / SAI installers)"
bundletool build-apks --bundle="$AAB" --output="$WORK/app.apks" "${SIGNING[@]}"
unzip -tqq "$WORK/app.apks" || fail "APKS archive is damaged"
mkdir "$WORK/apks-check"
unzip -q "$WORK/app.apks" -d "$WORK/apks-check"
count=0
while IFS= read -r -d '' split; do
  out=$("$APKSIGNER" verify --print-certs "$split") || fail "APKS member $(basename "$split") does not verify"
  check_cert "$out" "$(basename "$split")"
  count=$((count + 1))
done < <(find "$WORK/apks-check" -name '*.apk' -print0)
[ "$count" -gt 0 ] || fail "APKS archive contains no APKs"
echo "verified $count APKs inside app.apks"

echo "== XAPK (third-party container: manifest.json + the signed universal APK)"
mkdir "$WORK/xapk"
cp "$WORK/universal.apk" "$WORK/xapk/$PACKAGE.apk"
python3 - "$WORK/xapk" "$PACKAGE" "$VERSION_CODE" "$VERSION_NAME" "$MIN_SDK" "$TARGET_SDK" <<'PY'
import json, os, sys
folder, package, code, name, min_sdk, target_sdk = sys.argv[1:7]
apk = f"{package}.apk"
json.dump({
    "xapk_version": 2, "package_name": package, "name": "Notes App", "version_code": code, "version_name": name,
    "min_sdk_version": min_sdk, "target_sdk_version": target_sdk,
    "total_size": os.path.getsize(os.path.join(folder, apk)),
    "split_apks": [{"file": apk, "id": "base"}],
}, open(os.path.join(folder, "manifest.json"), "w"), indent=2)
PY
(cd "$WORK/xapk" && zip -q -X -0 "$WORK/app.xapk" manifest.json "$PACKAGE.apk")
unzip -tqq "$WORK/app.xapk" || fail "XAPK is damaged"
[ "$(unzip -p "$WORK/app.xapk" "$PACKAGE.apk" | sha256sum)" = "$(sha256sum < "$WORK/universal.apk")" ] || fail "XAPK content does not match"

echo "== Release archives"
stamp=${SOURCE_DATE_EPOCH:-315532800}
pack() { # zip-name source=name-in-zip ...
  local zipname=$1 dir pair; shift
  dir="$WORK/pack-${zipname%.zip}"
  mkdir "$dir"
  for pair in "$@"; do cp "${pair%%=*}" "$dir/${pair#*=}"; done
  (cd "$dir" && sha256sum -- * > "$WORK/inner" && mv "$WORK/inner" SHA256SUMS && find . -type f -exec touch -d "@$stamp" {} + \
    && zip -q -X "$OUT/$zipname" $(ls | LC_ALL=C sort))
  unzip -tqq "$OUT/$zipname" || fail "$zipname is damaged"
  (cd "$dir" && rm -rf check && mkdir check && unzip -q "$OUT/$zipname" -d check && cd check && sha256sum --quiet -c SHA256SUMS) || fail "$zipname content check failed"
}
for abi in "${ABIS[@]}"; do
  pack "android-$abi.zip" "$WORK/$abi.apk=notes-app-$VERSION_NAME-$abi.apk" "$WORK/$abi.apk.idsig=notes-app-$VERSION_NAME-$abi.apk.idsig"
done
pack android-universal.zip "$WORK/universal.apk=notes-app-$VERSION_NAME-universal.apk" "$WORK/universal.apk.idsig=notes-app-$VERSION_NAME-universal.apk.idsig"
pack android-apks.zip "$WORK/app.apks=notes-app-$VERSION_NAME.apks"
pack android-xapk.zip "$WORK/app.xapk=notes-app-$VERSION_NAME.xapk"
(cd "$OUT" && sha256sum -- *.zip > SHA256SUMS.txt && sha256sum --quiet -c SHA256SUMS.txt)

expected=(android-arm64-v8a.zip android-armeabi-v7a.zip android-x86_64.zip android-x86.zip android-universal.zip android-apks.zip android-xapk.zip SHA256SUMS.txt)
for f in "${expected[@]}"; do [ -s "$OUT/$f" ] || fail "Missing release file: $f"; done
[ "$(ls -A "$OUT" | wc -l)" -eq "${#expected[@]}" ] || fail "Unexpected files in $OUT"
ls -l "$OUT"
