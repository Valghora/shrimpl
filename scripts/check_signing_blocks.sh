#!/usr/bin/env bash
# Fails if an APK's signing block holds anything but APK signatures and padding (R12.3). F-Droid ships
# Shrimpl's release APK as it is, and its scanner rejects extra blocks such as the Android Gradle
# Plugin's encrypted dependency metadata.
# Usage: scripts/check_signing_blocks.sh <apk>...
set -euo pipefail

status=0
for apk in "$@"; do
  python3 -I - "$apk" <<'EOF' || status=1
import struct, sys

# APK Signature Scheme v2, v3 and v3.1, and the padding apksig adds to align the block.
ALLOWED = {0x7109871A: "v2 signature", 0xF05368C0: "v3 signature", 0x1B93AD61: "v3.1 signature",
           0x42726577: "padding"}
apk = sys.argv[1]
data = open(apk, "rb").read()
magic = data.rfind(b"APK Sig Block 42")
if magic < 8:
    sys.exit(f"ERROR: {apk} has no APK signing block")
size = struct.unpack("<Q", data[magic - 8:magic])[0]
pos, end, extra = magic + 16 - size, magic - 8, []
while pos < end:
    length, block = struct.unpack("<QI", data[pos:pos + 12])
    if block not in ALLOWED:
        extra.append(f"0x{block:08x}")
    pos += 8 + length
if extra:
    sys.exit(f"ERROR: {apk} has extra signing blocks: {', '.join(extra)}")
print(f"{apk}: signing block holds only signatures")
EOF
done
exit $status
