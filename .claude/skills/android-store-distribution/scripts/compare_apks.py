#!/usr/bin/env python3
"""Shows how two APKs differ outside their v2/v3 APK signing block.

`apksigcopier compare` is the authoritative reproducibility check: it is what F-Droid relies on, and it
handles v1 (JAR) signatures and metadata differences this script doesn't. Use this script when
apksigcopier fails, to see which entries differ, or as a quick check of two v2/v3-signed (or unsigned)
APKs. Either APK may be unsigned.

Usage: compare_apks.py <a.apk> <b.apk>
Exit status: 0 identical apart from the signing block, 1 different, 2 bad input.
"""
import hashlib
import struct
import sys
import zipfile

SIG_MAGIC = b"APK Sig Block 42"
EOCD_MAGIC = b"PK\x05\x06"
EOCD_SIZE = 22
# v1 (JAR) signature files differ between a signed and an unsigned APK; they aren't a build difference.
V1_SIGNATURE_SUFFIXES = (".SF", ".RSA", ".DSA", ".EC")

HINTS = {
    ".dex": "dex differs: usually R8 (a nondeterministic version, or different inputs); "
            "check the R8 version, keep rules and dependency versions",
    "baseline.prof": "baseline profile differs: usually follows a dex difference",
    "baseline.profm": "baseline profile metadata differs: usually follows a dex difference",
    "resources.arsc": "resources differ: resource shrinking, generated values, or a different AGP or aapt2",
    "AndroidManifest.xml": "manifest differs: version, application ID or a manifest placeholder",
    "version-control-info.textproto": "version control info differs: a different commit, local changes "
                                      "or no .git; consider vcsInfo.include = false",
}


def fail(message):
    print(f"ERROR: {message}", file=sys.stderr)
    sys.exit(2)


def find_eocd(data, path):
    """Finds the end of central directory record whose comment length matches the file's end."""
    floor = max(0, len(data) - EOCD_SIZE - 0xFFFF)
    pos = len(data)
    while True:
        eocd = data.rfind(EOCD_MAGIC, floor, pos)
        if eocd < 0:
            fail(f"{path} is not a zip file")
        if eocd + EOCD_SIZE <= len(data):
            comment_length = struct.unpack("<H", data[eocd + 20:eocd + 22])[0]
            if eocd + EOCD_SIZE + comment_length == len(data):
                return eocd
        pos = eocd


def strip_signing_block(path):
    """Returns the APK's bytes without its signing block, with the central directory offset fixed."""
    try:
        with open(path, "rb") as f:
            data = f.read()
    except OSError as e:
        fail(f"{path} can't be read: {e}")
    eocd = find_eocd(data, path)
    cd_offset = struct.unpack("<I", data[eocd + 16:eocd + 20])[0]
    if cd_offset == 0xFFFFFFFF:
        fail(f"{path} uses ZIP64, which this script doesn't support")
    if cd_offset > eocd:
        fail(f"{path} has a central directory offset past its end record")
    if cd_offset < 32 or data[cd_offset - 16:cd_offset] != SIG_MAGIC:
        return data, False
    size = struct.unpack("<Q", data[cd_offset - 24:cd_offset - 16])[0]
    start = cd_offset - size - 8
    # The smallest valid block is 24 bytes after its leading size field (trailing size and magic).
    if size < 24 or start < 0 or struct.unpack("<Q", data[start:start + 8])[0] != size:
        fail(f"{path} has a malformed APK signing block")
    new_eocd = data[eocd:eocd + 16] + struct.pack("<I", start) + data[eocd + 20:]
    return data[:start] + data[cd_offset:eocd] + new_eocd, True


def entries(path):
    try:
        with zipfile.ZipFile(path) as z:
            result = {}
            for info in z.infolist():
                name = info.filename
                if name.startswith("META-INF/") and (name.endswith(V1_SIGNATURE_SUFFIXES)
                                                     or name == "META-INF/MANIFEST.MF"):
                    continue
                digest = hashlib.sha256(z.read(info)).hexdigest()
                result[name] = (digest, info.compress_type, info.date_time, info.external_attr)
            return result, [i.filename for i in z.infolist()]
    except (zipfile.BadZipFile, OSError) as e:
        print(f"  can't list the entries of {path} ({e}); compare them with apksigcopier or unzip")
        return None


def hint(name):
    for key, text in HINTS.items():
        if name.endswith(key):
            return text
    return ""


def main():
    if len(sys.argv) != 3:
        print("Usage: compare_apks.py <a.apk> <b.apk>", file=sys.stderr)
        return 2
    a, b = sys.argv[1:]
    stripped_a, signed_a = strip_signing_block(a)
    stripped_b, signed_b = strip_signing_block(b)
    if stripped_a == stripped_b:
        print(f"identical apart from the signing block ({'signed' if signed_a else 'unsigned'} / "
              f"{'signed' if signed_b else 'unsigned'})")
        return 0

    print("DIFFERENT: the APKs differ outside the signing block")
    listed_a, listed_b = entries(a), entries(b)
    if listed_a is None or listed_b is None:
        return 1
    (ea, order_a), (eb, order_b) = listed_a, listed_b
    found = [f"only in {a}: {n}" for n in sorted(set(ea) - set(eb))]
    found += [f"only in {b}: {n}" for n in sorted(set(eb) - set(ea))]
    for name in sorted(set(ea) & set(eb)):
        if ea[name][0] != eb[name][0]:
            found.append(f"content: {name}" + (f"  ({hint(name)})" if hint(name) else ""))
        elif ea[name][1:] != eb[name][1:]:
            found.append(f"metadata (compression, timestamp or attributes): {name}")
    if [n for n in order_a if n in eb] != [n for n in order_b if n in ea]:
        found.append("entry order differs: sort whatever lists files into the APK")
    for line in found:
        print(f"  {line}")
    v1 = any(n.startswith("META-INF/") and n.endswith(V1_SIGNATURE_SUFFIXES) for n in order_a + order_b)
    if v1:
        print("  note: an APK has v1 (JAR) signature files, which this script ignores in the entry list "
              "but which still count as a difference; use apksigcopier compare for v1-signed APKs")
    if not found and not v1:
        print("  no entry differs, so the difference is in zip structure (alignment, extra fields, the "
              "zip comment): check zipalign, how the APK was signed, and the AGP version")
    return 1


if __name__ == "__main__":
    sys.exit(main())
