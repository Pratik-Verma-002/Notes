#!/usr/bin/env bash
# Checks that every supported ABI in an APK or AAB contains libnotes_engine.so, built for the right CPU and with
# segments aligned for 16 KB memory pages. Usage: scripts/verify-native.sh <app.apk|app.aab> [abi ...]
set -euo pipefail

archive=${1:?usage: verify-native.sh <apk-or-aab> [abi ...]}
shift
abis=("$@")
[ ${#abis[@]} -gt 0 ] || abis=(arm64-v8a armeabi-v7a x86_64 x86)

work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
prefix=lib
[[ $archive == *.aab ]] && prefix=base/lib

fail=0
for abi in "${abis[@]}"; do
  case $abi in
    arm64-v8a) machine="AArch64" ;;
    armeabi-v7a) machine="ARM" ;;
    x86_64) machine="X86-64" ;;
    x86) machine="Intel 80386" ;;
    *) echo "unknown ABI $abi" >&2; exit 2 ;;
  esac
  entry="$prefix/$abi/libnotes_engine.so"
  if ! unzip -p "$archive" "$entry" > "$work/lib.so" 2>/dev/null || [ ! -s "$work/lib.so" ]; then
    echo "FAIL $abi: $entry is missing"; fail=1; continue
  fi
  header=$(readelf -h "$work/lib.so")
  if ! grep -E "Machine:.*$machine" <<<"$header" >/dev/null; then
    echo "FAIL $abi: wrong CPU type: $(grep Machine <<<"$header")"; fail=1; continue
  fi
  # Every loadable segment must be aligned to at least 16 KB (0x4000).
  bad=""
  while read -r align; do
    (( align >= 0x4000 )) || bad="$align"
  done < <(readelf -lW "$work/lib.so" | awk '$1=="LOAD"{print $NF}')
  if [ -n "$bad" ]; then echo "FAIL $abi: segment alignment $bad is below 16 KB"; fail=1; continue; fi
  # The UniFFI entry points must be exported.
  # (Captured first: `grep -q` on a pipe would close it early and fail the script under pipefail.)
  symbols=$(readelf --dyn-syms -W "$work/lib.so")
  if ! grep -q 'uniffi_notes_engine_' <<<"$symbols"; then
    echo "FAIL $abi: UniFFI symbols are not exported"; fail=1; continue
  fi
  echo "OK   $abi ($(stat -c %s "$work/lib.so") bytes)"
done
exit $fail
