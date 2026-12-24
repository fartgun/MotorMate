"""Drives the release build on an emulator: add a car, log things, restart, update, and check nothing was lost."""
import re
import subprocess
import sys
import time
import xml.etree.ElementTree as ET
from pathlib import Path

APK = sys.argv[1]
APP = "uk.motormate.app"
OUT = Path("smoke")
OUT.mkdir(exist_ok=True)


def adb(*args, binary=False):
    r = subprocess.run(["adb", *args], capture_output=True, timeout=120)
    if r.returncode:
        raise RuntimeError(f"adb {args}: {r.stderr.decode()}")
    return r.stdout if binary else r.stdout.decode()


def shot(name):
    (OUT / f"{name}.png").write_bytes(adb("exec-out", "screencap", "-p", binary=True))


def nodes():
    try:
        adb("shell", "uiautomator", "dump", "/sdcard/ui.xml")
        return list(ET.fromstring(adb("shell", "cat", "/sdcard/ui.xml")).iter("node"))
    except (RuntimeError, ET.ParseError):
        return []


def find(text, seconds=30, last=False):
    end = time.time() + seconds
    while time.time() < end:
        hits = [n for n in nodes() if n.get("text") == text or n.get("content-desc") == text]
        if hits:
            return hits[-1 if last else 0]
        time.sleep(1)
    shot("failed")
    raise SystemExit(f"Couldn't find {text!r}. On screen: {[n.get('text') for n in nodes() if n.get('text')]}")


def tap(text, **kw):
    x1, y1, x2, y2 = map(int, re.findall(r"\d+", find(text, **kw).get("bounds")))
    adb("shell", "input", "tap", str((x1 + x2) // 2), str((y1 + y2) // 2))
    time.sleep(1)


def type_text(text):
    adb("shell", "input", "text", text)
    time.sleep(1)


def start():
    adb("shell", "am", "start", "-W", "-n", f"{APP}/.MainActivity")


adb("install", "-r", APK)
adb("logcat", "-c")
start()
tap("Add a car")
tap("Name")
type_text("Testcar")
shot("1-keyboard-open")
adb("shell", "input", "keyevent", "BACK")
size = [int(n) for n in re.findall(r"\d+", adb("shell", "wm", "size"))][:2]
for _ in range(3):
    adb("shell", "input", "swipe", str(size[0] // 2), str(size[1] * 3 // 4), str(size[0] // 2), str(size[1] // 4), "200")
tap("Save")
find("What's next")
tap("Odometer")
type_text("60000")
shot("2-odometer-keyboard")
tap("Save")
find("What's next")
tap("Code")
type_text("P0016")
shot("3-code-keyboard")
tap("Save")
find("Joined to")
shot("4-code-saved")
adb("shell", "input", "keyevent", "BACK")
find("Look into P0016")
shot("5-garage")

print("Restart and update over the top")
adb("shell", "am", "force-stop", APP)
adb("install", "-r", APK)
start()
find("Look into P0016")

print("Run the daily job")
jobs = adb("shell", "dumpsys", "jobscheduler", APP)
ids = re.findall(rf"JOB #u?\w*/(\d+):.*{APP}", jobs)
assert ids, "The daily check isn't scheduled"
adb("shell", "cmd", "jobscheduler", "run", "-f", APP, ids[0])
time.sleep(8)
find("Look into P0016")

crashes = adb("logcat", "-d", "-b", "crash")
(OUT / "crashes.txt").write_text(crashes)
if APP in crashes:
    raise SystemExit("The app crashed:\n" + crashes)
print("All good")
