#!/usr/bin/env python3
"""Fails when the Google Play release bundle holds what only the standard build may have.

    scripts/check_play_bundle.py [<bundle.aab>]     default: the one of :shrimpl:bundlePlayRelease

docs/SHRIMPL_SPEC.md R12.8: Play allows no app that installs others or updates itself, and its reviewers read the bundle, not
the source. `PlayBuildTest` checks the debug build's classes, permissions, queries and texts; this looks at what is uploaded,
after R8: its permissions, assets, the classes R8 kept (their names before R8 renamed them, from the map in the bundle) and the
addresses in its code.
"""
import re
import sys
import zipfile

DEFAULT = "shrimpl/build/outputs/bundle/playRelease/shrimpl-play-release.aab"
MAP = "BUNDLE-METADATA/com.android.tools.build.obfuscation/proguard.map"
PERMISSIONS = (
    "android.permission.REQUEST_INSTALL_PACKAGES",
    "android.permission.REQUEST_DELETE_PACKAGES",
    "android.permission.UPDATE_PACKAGES_WITHOUT_USER_ACTION",
    "android.permission.QUERY_ALL_PACKAGES",
    "android.permission.ACCESS_LOCAL_NETWORK",
    "com.hamondev.shevery",
)
OURS = (
    r"(com\.valghora\.shrimpl\.(apkbuilder|core\.build|install)\."
    r"|com\.valghora\.shrimpl\.backend\.(ApkBackend|Installers)\b"
    r"|com\.valghora\.shrimpl\.update\.(Updates|UpdateCheckWorker|UpdateSchedule|UpdateNotification|UpdateActionActivity)\b"
    r"|com\.valghora\.shrimpl\.core\.discovery\.SimpleIcons\b"
    r"|com\.android\.apksig\.|com\.hamondev\.shevery\.)"
)
CLASSES = re.compile(rf"^{OURS}\S* -> ", re.MULTILINE)
# A class that R8 inlined or merged has no line of its own, but the methods that took its code name it as their owner.
METHODS = re.compile(rf"^ +(?:\d+:\d+:)?\S+ {OURS}[\w$.<>-]*\(", re.MULTILINE)
# What no text may name (PlayBuildTest reads the texts of the debug build).
WORDS = re.compile(rb"\b(apks?|github|f-droid|obtainium|shizuku|shevery|root)\b", re.IGNORECASE)
# The project's own address. Its classes are in com/valghora/shrimpl, which isn't one.
PROJECT = re.compile(rb"(?<!com/)valghora/shrimpl")
# Other names in the code. SHEVERY alone is no sign: the settings of both builds share the names of the install methods.
ADDRESSES = (b"api.github.com", b"simpleicons.org", b"hamondev", b"apksig", b"manage_unknown_app_sources", b"canrequestpackageinstalls",
             # Code from outside the package, and our own plugin: this build treats all plugins alike (R17.2).
             b"dexclassloader", b"pathclassloader", b"delegatelastclassloader", b"createpackagecontext", b"com.valghora.shrimpl.plugin.apk",
             # Every way to have Android install or uninstall something.
             b"packageinstaller", b"android.intent.action.delete", b"android.intent.action.uninstall_package",
             b"android.intent.action.install_package", b"application/vnd.android.package-archive")


def problems(bundle):
    names = bundle.namelist()
    manifest = bundle.read("base/manifest/AndroidManifest.xml")
    for name in PERMISSIONS:
        if name.encode() in manifest:
            yield f"its manifest names {name}"
    for name in names:
        if name.startswith("base/assets/template/") or name.endswith(".apk"):
            yield f"it holds {name}"
    if MAP not in names:
        yield f"it has no {MAP}, so its classes can't be checked"
    else:
        classes = bundle.read(MAP).decode()
        for found in CLASSES.finditer(classes):
            yield f"it has the class {found.group(0).split(' ')[0]}"
        for found in METHODS.finditer(classes):
            yield f"it has code of {found.group(0).split(' ')[-1].rstrip('(')}"
    code = [name for name in names if name.endswith(".dex")]
    if not code:
        yield "it has no code"
    for name in code:
        content = bundle.read(name).lower()
        for address in ADDRESSES:
            if address in content:
                yield f"{name} names {address.decode()}"
    for name in ("base/assets/CHANGELOG.md", "base/resources.pb"):
        for word in WORDS.findall(bundle.read(name)):
            yield f"a text in {name} names {word.decode()}"
    for name in names:
        if not name.startswith("BUNDLE-METADATA/") and PROJECT.search(bundle.read(name).lower()):
            yield f"{name} names the project's address"


def main():
    path = sys.argv[1] if len(sys.argv) > 1 else DEFAULT
    try:
        with zipfile.ZipFile(path) as bundle:
            found = sorted(set(problems(bundle)))
    except (OSError, KeyError, zipfile.BadZipFile) as error:
        sys.exit(f"check_play_bundle: can't read {path}: {error}")
    for problem in found:
        print(f"check_play_bundle: {problem} (docs/SHRIMPL_SPEC.md R12.8)")
    if found:
        sys.exit(1)
    print(f"{path}: nothing of the standard build's")


if __name__ == "__main__":
    main()
