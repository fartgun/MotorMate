"""Drives the release build on an emulator: add a car, log things, restart, update, and check nothing was lost."""
import base64
import io
import re
import subprocess
import sys
import time
import xml.etree.ElementTree as ET
from pathlib import Path

from PIL import Image, ImageDraw, ImageFont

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
    """Saves a picture, and puts a small copy in the log so it can be seen without downloading anything."""
    data = adb("exec-out", "screencap", "-p", binary=True)
    (OUT / f"{name}.png").write_bytes(data)
    im = Image.open(io.BytesIO(data)).convert("RGB")
    im.thumbnail((420, 1000))
    small = io.BytesIO()
    im.save(small, "JPEG", quality=60)
    print(f"PICTURE {name} {base64.b64encode(small.getvalue()).decode()}", flush=True)


def hide_keyboard():
    if "mInputShown=true" in adb("shell", "dumpsys", "input_method"):
        adb("shell", "input", "keyevent", "BACK")
        time.sleep(1)


def nodes():
    try:
        adb("shell", "uiautomator", "dump", "/sdcard/ui.xml")
        return list(ET.fromstring(adb("shell", "cat", "/sdcard/ui.xml")).iter("node"))
    except (RuntimeError, ET.ParseError):
        return []


def swipe_up():
    w, h = [int(n) for n in re.findall(r"\d+", adb("shell", "wm", "size"))][:2]
    adb("shell", "input", "swipe", str(w // 2), str(h * 13 // 20), str(w // 2), str(h * 8 // 20), "400")


def scroll_to(text):
    find(text, scroll=True)
    time.sleep(1)


def find(text, seconds=30, last=False, part=False, scroll=False):
    end = time.time() + seconds * (2 if scroll else 1)
    while time.time() < end:
        hits = [n for n in nodes() if any((text in v) if part else (text == v) for v in (n.get("text"), n.get("content-desc")) if v)]
        if hits:
            return hits[-1 if last else 0]
        if scroll:
            swipe_up()
        time.sleep(1)
    shot("failed")
    print(focus())
    print("CRASHES\n" + adb("logcat", "-d", "-b", "crash"))
    print("\n".join(adb("logcat", "-d", "-t", "4000").splitlines()[-120:]))
    raise SystemExit(f"Couldn't find {text!r}. On screen: {[n.get('text') for n in nodes() if n.get('text')]}")


def tap(text, **kw):
    x1, y1, x2, y2 = map(int, re.findall(r"\d+", find(text, **kw).get("bounds")))
    adb("shell", "input", "tap", str((x1 + x2) // 2), str((y1 + y2) // 2))
    time.sleep(1)


def type_text(text):
    adb("shell", "input", "text", text)
    time.sleep(1)


def focus():
    return "\n".join(line.strip() for line in adb("shell", "dumpsys", "window").splitlines() if "mCurrentFocus" in line)


def start():
    """Opens the app and waits until it has the screen and has stopped changing. A phone that has only just
    booted is still busy, and a tap sent before then can be lost."""
    adb("shell", "am", "start", "-W", "-n", f"{APP}/.MainActivity")
    before, end = None, time.time() + 60
    while time.time() < end:
        now = [(n.get("text"), n.get("bounds")) for n in nodes()] if APP in focus() else None
        if now and now == before:
            return
        before = now
        time.sleep(2)
    shot("failed")
    raise SystemExit(f"The app never settled. {focus()}")


adb("install", "-r", APK)
adb("logcat", "-c")
adb("shell", "settings", "put", "secure", "show_ime_with_hard_keyboard", "1")
start()
# A freshly started emulator is busy and can drop the first tap.
for _ in range(5):
    tap("Add a car")
    time.sleep(4)
    if any(n.get("text") == "Your car" for n in nodes()):
        break
find("Your car")
hide_keyboard()
adb("shell", "input", "keyevent", "BACK")
tap("Add a car")
tap("Name")
type_text("Testcar")
shot("1-keyboard-open")
hide_keyboard()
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
hide_keyboard()
adb("shell", "input", "keyevent", "BACK")
find("Look into P0016")
shot("5-garage")

print("Case file, and a PDF handed to another app")
tap("Look into P0016")
find("How far it gets before coming back")
shot("6-case")
scroll_to("Summary for a garage (PDF)")
tap("Summary for a garage (PDF)")
find("P0016 summary", part=True)
shot("7-share")
adb("shell", "input", "keyevent", "BACK")
time.sleep(1)
adb("shell", "input", "keyevent", "BACK")

print("Record a noise and play it back")
adb("shell", "pm", "grant", APP, "android.permission.RECORD_AUDIO")
start()
tap("Other")
scroll_to("Symptom")
tap("Symptom")
tap("What did you notice?")
type_text("Rattle")
hide_keyboard()
tap("Record sound")
time.sleep(3)
tap("Stop recording", part=True)
tap("Play sound")
shot("8-symptom")
tap("Save")
find("I noticed it again", scroll=True)
adb("shell", "input", "keyevent", "BACK")

print("Read a receipt from a photo")
receipt = Image.new("RGB", (900, 1200), "white")
ink = ImageDraw.Draw(receipt)
font = ImageFont.load_default(size=54)
for i, (left, right) in enumerate([("EXAMPLE FUELS", ""), ("Unleaded E10", ""), ("Litres", "31.52"), ("Price per litre", "1.329"), ("TOTAL", "41.89")]):
    ink.text((60, 120 + i * 130), left, "black", font=font)
    ink.text((640, 120 + i * 130), right, "black", font=font)
receipt.save(OUT / "receipt.jpg")
adb("push", str(OUT / "receipt.jpg"), "/sdcard/Pictures/receipt.jpg")
adb("shell", "content", "call", "--method", "scan_file", "--uri", "content://media", "--arg", "/sdcard/Pictures/receipt.jpg")
start()
tap("Fuel")
tap("Use a photo")
time.sleep(4)
shot("9-picker")
tap("Photo taken", part=True)
# Some versions of the picker want the choice confirmed.
if any(n.get("text") == "Done" for n in nodes()):
    tap("Done")
find("Read from the photo", part=True, seconds=60)
shot("10-receipt")
find("31.52")
find("41.89")
adb("shell", "am", "force-stop", APP)

print("Check the car over before an MOT")
start()
tap("Workshop")
tap("MOT")
tap("Pre-MOT check")
tap("Looks fine")
shot("11-driveway")
tap("Finish", scroll=True)
find("Type in a result")
shot("12-mot")
adb("shell", "am", "force-stop", APP)

print("Plan a mod, fit it in job mode, and print the history")
start()
tap("Workshop")
tap("Build")
tap("Add a mod")
tap("Mod", last=True)
type_text("Spoiler")
hide_keyboard()
tap("Save", scroll=True)
tap("Spoiler")
tap("Start this job")
find("Step 1 of 1")
shot("13-job-mode")
tap("Done")
tap("Finish the job")
tap("Write it to the timeline", scroll=True)
find("Joined to")
shot("14-fitted")
adb("shell", "input", "keyevent", "BACK")
find("What's next")
tap("Workshop")
tap("Build")
find("Fitted", part=True)
tap("More")
tap("History pack")
tap("Make the PDF")
find("Testcar history", part=True)
shot("15-history")
adb("shell", "am", "force-stop", APP)

print("Restart and update over the top")
adb("shell", "am", "force-stop", APP)
adb("install", "-r", APK)
start()
find("Look into P0016")

print("Is the daily check scheduled?")
jobs = [line.strip() for line in adb("shell", "dumpsys", "jobscheduler", APP).splitlines() if APP in line]
if not any("SystemJobService" in line for line in jobs):
    raise SystemExit("The daily check isn't scheduled:\n" + "\n".join(jobs[:40]))

crashes = adb("logcat", "-d", "-b", "crash")
(OUT / "crashes.txt").write_text(crashes)
if APP in crashes:
    raise SystemExit("The app crashed:\n" + crashes)
print("All good")
