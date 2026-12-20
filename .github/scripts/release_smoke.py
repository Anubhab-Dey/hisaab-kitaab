#!/usr/bin/env python3
"""
Runs the real release APK (shrunk and optimised by R8) on the emulator and walks through the
app the way a person would: every tab, the main More screens, adding an account (a write through
the ledger), the Add sheet and the calculator keys. Fails if the app crashes or a screen never
shows. Device tests run the debug build, which R8 never touches, so this is the only check that
the build people install actually works (decision 0013).

Usage: release_smoke.py <apk>
"""
import re
import subprocess
import sys
import time
import xml.etree.ElementTree as ET

PKG = "com.hisaabkitaab"


def adb(*args, check=True):
    return subprocess.run(["adb", *args], check=check, capture_output=True, text=True).stdout


def nodes():
    adb("shell", "uiautomator", "dump", "/sdcard/ui.xml", check=False)
    xml = adb("shell", "cat", "/sdcard/ui.xml", check=False)
    try:
        root = ET.fromstring(xml[xml.find("<?xml"):] if "<?xml" in xml else xml)
    except ET.ParseError:
        return []
    return list(root.iter("node"))


def labels(n):
    return (n.get("text") or "", n.get("content-desc") or "")


def crashed():
    log = adb("logcat", "-d", "-b", "crash", check=False)
    return PKG in log and ("FATAL EXCEPTION" in log or "AndroidRuntime" in log), log


SIZE = []


def swipe(up):
    """Scrolls the screen: uiautomator only sees what is on screen, and More is longer than it."""
    if not SIZE:
        w, h = map(int, re.findall(r"(\d+)x(\d+)", adb("shell", "wm", "size"))[-1])
        SIZE.extend([w, h])
    w, h = SIZE
    low, high = int(h * 0.65), int(h * 0.35)
    y1, y2 = (low, high) if up else (high, low)
    adb("shell", "input", "swipe", str(w // 2), str(y1), str(w // 2), str(y2), "300", check=False)
    time.sleep(1)


def find(text, exact=True, timeout=20, scroll=True):
    """Waits for a node whose text or description is [text] (or contains it), scrolling down
    then up to look for it; returns its centre."""
    end = time.time() + timeout
    tries = 0
    while time.time() < end:
        if scroll and tries >= 2:  # not there yet: look further down, then back up
            swipe(up=(tries // 4) % 2 == 0)
        tries += 1
        bad, log = crashed()
        if bad:
            fail(f"the app crashed while waiting for “{text}”", log)
        for n in nodes():
            if any((l == text) if exact else (text in l) for l in labels(n)):
                x1, y1, x2, y2 = map(int, re.findall(r"\d+", n.get("bounds")))
                return (x1 + x2) // 2, (y1 + y2) // 2
        time.sleep(1)
    seen = sorted({l for n in nodes() for l in labels(n) if l})
    fail(f"“{text}” never showed", "On screen: " + " | ".join(seen))


def tap(text, exact=True, scroll=True):
    x, y = find(text, exact, scroll=scroll)
    adb("shell", "input", "tap", str(x), str(y))
    time.sleep(1)


def back():
    adb("shell", "input", "keyevent", "KEYCODE_BACK")
    time.sleep(1)


def fail(why, detail=""):
    print(f"::error::Release smoke test: {why}")
    print(detail[-6000:])
    print(adb("logcat", "-d", "-t", "300", check=False)[-12000:])
    sys.exit(1)


def step(name):
    print(f"- {name}", flush=True)


def main(apk):
    adb("uninstall", PKG, check=False)
    adb("install", "-r", apk)
    adb("logcat", "-c", check=False)
    adb("logcat", "-b", "crash", "-c", check=False)
    adb("shell", "am", "start", "-W", "-n", f"{PKG}/.MainActivity")

    step("opens to Home")
    find("Home")
    step("Transactions tab")
    tap("Transactions")
    find("No transactions yet")
    step("People tab")
    tap("People")
    step("More tab")
    tap("More")
    for row, shows in [
        ("Categories and tags", "Categories"),
        ("Your calendar and number style", "Month starts on the"),
        ("App lock", "Set a PIN"),
        ("Back up to a file", "Choose where to save"),
        ("Bin", "The bin is empty"),
    ]:
        step(f"More > {row}")
        tap(row)
        find(shows, exact=False)
        back()
        find("Accounts")

    step("adds an account (writes through the ledger)")
    tap("Accounts")
    tap("Add account")
    tap("Name")
    adb("shell", "input", "text", "Smoke")
    time.sleep(1)
    if "mInputShown=true" in adb("shell", "dumpsys", "input_method", check=False):
        back()  # put the keyboard away; it may cover the button
    tap("Add account")
    find("Smoke")
    back()

    step("Add sheet with the calculator")
    tap("Home")
    tap("Add")
    # The 0 key sits below the fold of the sheet on the small API 35 emulator; 1 and 2 are enough.
    for key in ["1", "2"]:
        tap(key, scroll=False)  # a swipe would close the sheet
    find("Amount, 12", scroll=False)
    back()

    time.sleep(2)
    bad, log = crashed()
    if bad:
        fail("the app crashed", log)
    if not adb("shell", "pidof", PKG, check=False).strip():
        fail("the app is no longer running")
    print("Release smoke test passed")


if __name__ == "__main__":
    main(sys.argv[1])
