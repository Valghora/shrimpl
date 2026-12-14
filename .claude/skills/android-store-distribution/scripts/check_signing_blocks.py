#!/usr/bin/env python3
"""Fails if an APK's signing block holds anything but APK signatures and padding.

F-Droid's scanner rejects extra blocks in an APK it ships, such as the Android Gradle Plugin's
encrypted dependency metadata (fix: dependenciesInfo { includeInApk = false }).

Usage: check_signing_blocks.py <apk>...
Exit status: 0 every APK passes, 1 an APK has extra blocks or no valid signing block.
"""
import struct
import sys

SIG_MAGIC = b"APK Sig Block 42"
EOCD_MAGIC = b"PK\x05\x06"
EOCD_SIZE = 22

SIGNATURES = {
    0x7109871A: "v2 signature",
    0xF05368C0: "v3 signature",
    0x1B93AD61: "v3.1 signature",
}
ALLOWED = {
    **SIGNATURES,
    0x6DFF800D: "source stamp",
    0x42726577: "padding",
}
KNOWN_EXTRA = {
    0x504B4453: "AGP dependency metadata (dependenciesInfo)",
    0x2146444E: "Google Play metadata",
    0x71777777: "Meituan payload",
}


def find_eocd(data):
    """Finds the end of central directory record whose comment length matches the file's end."""
    floor = max(0, len(data) - EOCD_SIZE - 0xFFFF)
    pos = len(data)
    while True:
        eocd = data.rfind(EOCD_MAGIC, floor, pos)
        if eocd < 0:
            return -1
        if eocd + EOCD_SIZE <= len(data):
            comment_length = struct.unpack("<H", data[eocd + 20:eocd + 22])[0]
            if eocd + EOCD_SIZE + comment_length == len(data):
                return eocd
        pos = eocd


def problem(apk):
    """Returns what's wrong with the APK's signing block, or None if it holds only signatures."""
    with open(apk, "rb") as f:
        data = f.read()
    eocd = find_eocd(data)
    if eocd < 0:
        return "is not a zip file"
    cd_offset = struct.unpack("<I", data[eocd + 16:eocd + 20])[0]
    if cd_offset == 0xFFFFFFFF:
        return "uses ZIP64, which this script doesn't support"
    if cd_offset > eocd:
        return "has a central directory offset past its end record"
    if cd_offset < 32 or data[cd_offset - 16:cd_offset] != SIG_MAGIC:
        return "has no APK signing block (unsigned, or signed with v1 only)"
    size = struct.unpack("<Q", data[cd_offset - 24:cd_offset - 16])[0]
    start = cd_offset - size - 8
    # The smallest valid block is 24 bytes after its leading size field (trailing size and magic).
    if size < 24 or start < 0 or struct.unpack("<Q", data[start:start + 8])[0] != size:
        return "has a malformed APK signing block"
    pos, end, extra, signed = start + 8, cd_offset - 24, [], False
    while pos < end:
        if pos + 12 > end:
            return "has a truncated signing block entry"
        length, block = struct.unpack("<QI", data[pos:pos + 12])
        if length < 4 or pos + 8 + length > end:
            return "has a signing block entry with an invalid length"
        if block in SIGNATURES:
            signed = True
        elif block not in ALLOWED:
            extra.append(f"0x{block:08x}" + (f" ({KNOWN_EXTRA[block]})" if block in KNOWN_EXTRA else ""))
        pos += 8 + length
    if extra:
        return f"has extra signing blocks: {', '.join(extra)}"
    if not signed:
        return "has no v2 or v3 signature in its signing block"
    return None


def main():
    if len(sys.argv) < 2:
        print("Usage: check_signing_blocks.py <apk>...", file=sys.stderr)
        return 1
    ok = True
    for apk in sys.argv[1:]:
        try:
            issue = problem(apk)
        except OSError as e:
            issue = f"can't be read: {e}"
        if issue:
            print(f"ERROR: {apk} {issue}")
            ok = False
        else:
            print(f"{apk}: signing block holds only signatures")
    return 0 if ok else 1


if __name__ == "__main__":
    sys.exit(main())
