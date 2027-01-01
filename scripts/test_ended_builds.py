#!/usr/bin/env python3
"""Ends Shrimpl's process while Android asks about an install, on the booted emulator (docs/SHRIMPL_SPEC.md R11.13).

The instrumented tests run inside Shrimpl's process, so they can't outlive its end. This drives the debug build from
outside instead, with adb. Android can end a process at any time; `kill -9` as the app's own user does the same, while
Force stop would also stop its receivers and close its question.

  1. The user selects Install after Shrimpl's end: the app is installed, and is in the list with nothing said but the
     reminder to back up the key (R5.3).
  2. Shrimpl opens again while the question is open: the build shows as interrupted, also when Shrimpl ends once more
     before that is closed, and Try again installs the app.
  3. Shrimpl ends right after the user selected Install, and opens again at once: the build ends as installed, and
     nothing says that it failed. An emulator installs within a second, about as long as Shrimpl takes to open, so this
     rarely shows Shrimpl waiting for the install (InterruptedInstallTest does).
  4. Shrimpl ends while Android asks to uninstall an app for Fix (R11.7), and the user agrees: the build says that the
     app is uninstalled, and Try again installs it.

  scripts/test_ended_builds.py <shrimpl debug apk> [rounds]

With [rounds] it does all of them that many times, each time with a new Shrimpl, as what they test depends on timing.
"""

import os
import re
import subprocess
import sys
import time
import xml.etree.ElementTree as ET

SHRIMPL = "com.valghora.shrimpl.debug"
WEB_APP = "com.valghora.shrimpl.app."
INSTALLER = "packageinstaller"
ADB = os.path.join(os.environ.get("ANDROID_HOME", "/opt/android-sdk"), "platform-tools", "adb")
OUT = os.environ.get("EMULATOR_DIR", os.path.join(os.getcwd(), "emulator-out"))


def adb(*args, check=True):
    result = subprocess.run([ADB, *args], capture_output=True, text=True, timeout=120)
    if check and result.returncode != 0:
        raise AssertionError(f"adb {' '.join(args)} failed: {result.stdout}{result.stderr}")
    return result.stdout


def shell(command, check=True):
    return adb("shell", command, check=check)


def screen():
    """What the front window shows, as (text, package, center) of each node; empty while it can't be read."""
    shell("rm -f /sdcard/ended.xml; uiautomator dump /sdcard/ended.xml", check=False)
    try:
        root = ET.fromstring(shell("cat /sdcard/ended.xml", check=False))
    except ET.ParseError:
        return []
    nodes = []
    for node in root.iter("node"):
        left, top, right, bottom = map(int, re.findall(r"-?\d+", node.get("bounds")))
        center = ((left + right) // 2, (top + bottom) // 2)
        nodes.append((node.get("text") or node.get("content-desc") or "", node.get("package"), center, node.get("class")))
    return nodes


def wait_for(what, find, seconds=90):
    """Returns what `find` makes of the screen once that is something."""
    end = time.monotonic() + seconds
    while time.monotonic() < end:
        nodes = screen()
        dismiss_not_responding(nodes)
        found = find(nodes)
        if found:
            return found
        time.sleep(0.5)
    raise AssertionError(f"waited {seconds} s for {what}; on screen: {[n[0] for n in screen() if n[0]]}")


def dismiss_not_responding(nodes):
    """A system app that is slow to answer can put its own dialog over everything."""
    if any(text == "Close app" for text, *_ in nodes):
        tap(next((center for text, _, center, _ in nodes if text == "Wait"), None))


def tap(center):
    if center:
        shell(f"input tap {center[0]} {center[1]}")


def button(text, package=SHRIMPL):
    return lambda nodes: next((center for t, p, center, _ in reversed(nodes) if t == text and package in p), None)


def shows(text):
    return lambda nodes: any(text in t for t, *_ in nodes)


def tap_on(text, package=SHRIMPL):
    tap(wait_for(f"“{text}”", button(text, package)))


def wait_until(what, done, seconds=60):
    end = time.monotonic() + seconds
    while not done():
        if time.monotonic() > end:
            raise AssertionError(f"waited {seconds} s for {what}")
        time.sleep(0.5)


def installed(app_id):
    return WEB_APP + app_id in shell(f"pm list packages {WEB_APP}{app_id}", check=False)


def pid():
    return shell(f"pidof {SHRIMPL}", check=False).strip()


def open_shrimpl():
    """Opens Shrimpl. Android can take a second to notice that a process has ended, and hands a start in that time to the
    dead one, which opens nothing."""
    def runs():
        shell(f"am start -W -n {SHRIMPL}/com.valghora.shrimpl.MainActivity")
        return pid()

    wait_until("Shrimpl to open", runs)
    # A start that crashed could otherwise pass as one that went to the dead process, once a later one works.
    assert_no_crash()


def assert_no_crash():
    log = shell("logcat -d -b crash -v brief", check=False)
    crash = [line for line in log.splitlines() if "AndroidRuntime" in line]
    # Android names the process in the line after "FATAL EXCEPTION"; its web apps' names begin like Shrimpl's own.
    assert not any(re.search(rf"Process: {re.escape(SHRIMPL)}(:\S+)?,", line) for line in crash), "Shrimpl crashed:\n" + "\n".join(crash[-40:])


def end_process():
    before = pid()
    assert before, "Shrimpl isn't running"
    shell(f"run-as {SHRIMPL} kill -9 {before}")
    wait_until("Shrimpl's process to end", lambda: pid() != before, 20)


def enter_address(address):
    """Types [address] and looks for its site. A busy emulator can repeat a key, so what the field has is checked."""
    def entered(nodes):
        field = next(((text, center) for text, package, center, kind in nodes if package == SHRIMPL and kind.endswith("EditText")), None)
        if not field or field[0] == address:
            return bool(field)
        tap(field[1])
        shell("input keycombination KEYCODE_CTRL_LEFT KEYCODE_A")
        shell(f"input text {address}")
        return False

    wait_for("the address to be entered", entered)
    shell("input keyevent KEYCODE_ENTER")


def create(name):
    """Creates an app for an address that doesn't exist, as far as Android's question."""
    tap_on("New app")
    enter_address(f"{name}.invalid")
    tap_on("Continue")
    tap_on("Create")
    wait_for("Android's question", button("Install", INSTALLER), 180)


def installed_after_the_end():
    create("recipes")
    end_process()
    tap_on("Install", INSTALLER)
    wait_until("the app to be installed", lambda: installed("recipes"))
    open_shrimpl()
    wait_for("the reminder to back up the key", shows("Back up your signing key"))
    tap_on("Not now")
    nodes = wait_for("the app in the list", lambda nodes: nodes if shows("Recipes")(nodes) else None)
    assert not shows("Something went wrong")(nodes), "an app that is installed is said to have failed"


def interrupted_at_the_question():
    create("soup")
    end_process()
    open_shrimpl()
    wait_for("the interrupted build", shows("Shrimpl closed before the build was done"))
    end_process()
    open_shrimpl()
    wait_for("the interrupted build again", shows("Shrimpl closed before the build was done"))
    assert not installed("soup"), "the app is installed without an answer"
    tap_on("Try again")
    tap_on("Install", INSTALLER)
    wait_until("the app to be installed", lambda: installed("soup"))
    tap_on("Done")
    wait_for("the app in the list", shows("Soup"))


def ended_after_install():
    create("stew")
    x, y = wait_for("Android's question", button("Install", INSTALLER))
    before = pid()
    assert before, "Shrimpl isn't running"
    # In one command: between two, Android would have finished.
    shell(f"input tap {x} {y}; run-as {SHRIMPL} kill -9 {before}")
    wait_until("Shrimpl's process to end", lambda: pid() != before, 20)
    open_shrimpl()

    def listed(nodes):
        assert not shows("Something went wrong")(nodes), "an install that goes on is said to have failed"
        done = button("Done")(nodes)
        tap(done)
        return not done and shows("Stew")(nodes) and button("New app")(nodes)

    wait_for("the app in the list", listed)
    assert installed("stew"), "the list has an app that isn't installed"


def ended_while_fix_uninstalls():
    create("broth")
    tap_on("Install", INSTALLER)
    # A new app that is installed is back in the list, with nothing to close (R3.4).
    wait_for("the app in the list", lambda nodes: shows("Broth")(nodes) and button("New app")(nodes))
    assert installed("broth"), "the list has an app that isn't installed"
    # A new Shrimpl has another key, and finds the app that the old one's key signed (R11.6).
    clean(SHRIMPL)
    install_shrimpl()
    open_shrimpl()
    tap_on("Fix Broth")
    # It can't tell that a Shrimpl made the app, so it asks first.
    tap_on("Rebuild")
    x, y = wait_for("Android's question", lambda nodes: button("OK", INSTALLER)(nodes) or button("Uninstall", INSTALLER)(nodes))
    end_process()
    tap((x, y))
    wait_until("the app to be uninstalled", lambda: not installed("broth"))
    open_shrimpl()
    wait_for("the app said to be uninstalled", shows("The app is uninstalled"))
    tap_on("Try again")
    tap_on("Install", INSTALLER)
    wait_until("the app to be installed again", lambda: installed("broth"))
    tap_on("Done")
    wait_for("the app in the list", shows("Broth"))


def install_shrimpl():
    adb("install", sys.argv[1])
    shell(f"appops set {SHRIMPL} REQUEST_INSTALL_PACKAGES allow")


def clean(package):
    adb("uninstall", package, check=False)


def main():
    if len(sys.argv) not in (2, 3):
        sys.exit(__doc__)
    os.makedirs(OUT, exist_ok=True)
    rounds = int(sys.argv[2]) if len(sys.argv) == 3 else 1
    for number in range(1, rounds + 1):
        print(f"[test_ended_builds] round {number} of {rounds}", flush=True)
        if not passes():
            sys.exit(1)


def passes():
    """Runs each test once, up to the first that fails."""
    apps = [SHRIMPL, *(WEB_APP + name for name in ("recipes", "soup", "stew", "broth"))]
    for package in apps:
        clean(package)
    install_shrimpl()
    # What crashed before this has nothing to do with it.
    shell("logcat -b crash -c", check=False)
    failed = False
    try:
        for test in (installed_after_the_end, interrupted_at_the_question, ended_after_install, ended_while_fix_uninstalls):
            open_shrimpl()
            started = time.monotonic()
            try:
                test()
                assert_no_crash()
                print(f"[test_ended_builds] {test.__name__} passed in {time.monotonic() - started:.0f} s", flush=True)
            except (AssertionError, subprocess.TimeoutExpired) as e:
                failed = True
                print(f"::error::{test.__name__}: {e}")
                with open(os.path.join(OUT, f"{test.__name__}.png"), "wb") as picture:
                    picture.write(subprocess.run([ADB, "exec-out", "screencap", "-p"], capture_output=True, timeout=60).stdout)
                with open(os.path.join(OUT, f"{test.__name__}-logcat.txt"), "w", encoding="utf-8") as log:
                    log.write(adb("logcat", "-d", "-v", "threadtime", check=False))
                break
    finally:
        for package in apps:
            clean(package)
    return not failed


if __name__ == "__main__":
    main()
