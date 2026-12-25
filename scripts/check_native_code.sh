#!/usr/bin/env bash
# Enforces the architecture rule (docs/SHRIMPL_SPEC.md R0): every APK runs natively on 64-bit ARM and
# x86 devices with no translation layer (no NativeBridge / Houdini / Rosetta-style emulation).
#
#   scripts/check_native_code.sh --none APK...       the APK must contain no native code at all
#                                                     (the template, and so every generated web app)
#   scripts/check_native_code.sh --both-abis APK...  native libraries are allowed only when each one
#                                                     ships for both ABIs (Shrimpl's third-party libs)
#
# The two ABIs: arm64-v8a and x86_64. A library present for only one of them would force the other to
# run it translated (or not at all). A library for any other ABI fails: 32-bit devices aren't supported,
# and one would let Android install Shrimpl there.
set -euo pipefail

ABIS=(arm64-v8a x86_64)
mode="${1:-}"
shift || true
if [[ "$mode" != "--none" && "$mode" != "--both-abis" ]] || [[ $# -eq 0 ]]; then
  echo "usage: $0 --none|--both-abis APK..." >&2
  exit 2
fi

fail=0
for apk in "$@"; do
  libs="$(unzip -Z1 "$apk" | grep -E '^lib/[^/]+/[^/]+\.so$' || true)"
  if [[ "$mode" == "--none" ]]; then
    if [[ -n "$libs" ]]; then
      echo "::error::$apk contains native code:"; echo "$libs"; fail=1
    else
      echo "$apk: no native code"
    fi
    continue
  fi
  # --both-abis: every library name must exist under each ABI, and no other ABI directories.
  others="$(echo "$libs" | grep -vE "^lib/($(IFS='|'; echo "${ABIS[*]}"))/" || true)"
  if [[ -n "$others" ]]; then
    echo "::error::$apk has libraries for unexpected ABIs:"; echo "$others"; fail=1
  fi
  names="$(echo "$libs" | sed -E 's|^lib/[^/]+/||' | sort -u)"
  for name in $names; do
    for abi in "${ABIS[@]}"; do
      if ! grep -qx "lib/$abi/$name" <<<"$libs"; then
        echo "::error::$apk: $name is missing for $abi (that ABI would need translation)"; fail=1
      fi
    done
  done
  echo "$apk: $(echo "$names" | grep -c . || true) native libraries, each for ${ABIS[*]}"
done
exit $fail
