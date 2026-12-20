"""Exercise the published baseline and an in-place upgrade on an empty CI emulator."""
import re
import subprocess
import sys
import time
import xml.etree.ElementTree as ET

PACKAGE = "com.moustafamagdi.zrvhealth"


def adb(*args):
    return subprocess.check_output(["adb", *args], timeout=90).decode("utf-8").strip()


def open_app(code):
    info = adb("shell", "dumpsys", "package", PACKAGE)
    if not re.search(r"\bversionCode=" + re.escape(code) + r"\b", info):
        raise RuntimeError("Wrong package or version " + code)
    launcher = adb("shell", "cmd", "package", "resolve-activity", "--brief", PACKAGE).splitlines()[-1]
    if not launcher.startswith(PACKAGE + "/"):
        raise RuntimeError("No launcher for " + PACKAGE)
    result = adb("shell", "am", "start", "-W", "-n", launcher)
    if "Status: ok" not in result:
        raise RuntimeError(result)
    print(code, launcher, "launched", flush=True)


def find(view, expected=""):
    for _ in range(6):
        time.sleep(1)
        path = "/sdcard/zrv-" + str(time.monotonic_ns()) + ".xml"
        try:
            adb("shell", "uiautomator", "dump", path)
            tree = ET.fromstring(adb("shell", "cat", path))
        except (ET.ParseError, subprocess.CalledProcessError):
            continue
        for node in tree.iter("node"):
            if node.get("resource-id") == PACKAGE + ":id/" + view and expected in node.get("text", ""):
                return node
    raise RuntimeError("Missing view " + view + " or wrong language")


def tap(view):
    x1, y1, x2, y2 = map(int, re.findall(r"\d+", find(view).get("bounds")))
    adb("shell", "input", "tap", str((x1 + x2) // 2), str((y1 + y2) // 2))


if __name__ == "__main__":
    old, new, code = sys.argv[1:]
    if adb("shell", "getprop", "ro.kernel.qemu") != "1":
        raise RuntimeError("Requires an isolated emulator")
    if "package:" + PACKAGE in adb("shell", "pm", "list", "packages", PACKAGE):
        raise RuntimeError("Requires a clean emulator")
    if "Success" not in adb("install", old):
        raise RuntimeError("Baseline install failed")
    open_app("21609")
    find("advancedToggleDash", "متقدم")
    tap("languageToggleButton")
    find("advancedToggleDash", "Advanced")
    if "Success" not in adb("install", "-r", new):
        raise RuntimeError("In-place update failed")
    open_app(code)
    find("advancedToggleDash", "Advanced")
    find("telemetryToggleStrip", "Sharing off")
    tap("telemetryToggleStrip")
    time.sleep(1)
    adb("shell", "uiautomator", "dump", "/sdcard/consent.xml")
    dialog = ET.fromstring(adb("shell", "cat", "/sdcard/consent.xml"))
    options = [n for n in dialog.iter("node") if n.get("class") == "android.widget.CheckBox"]
    if len(options) != 1 or options[0].get("checked") != "false":
        raise RuntimeError("Optional records must be unchecked")
    adb("shell", "input", "keyevent", "KEYCODE_BACK")
    find("telemetryToggleStrip", "Sharing off")
    print("Upgrade preserved language and sharing is off")
    if "Success" not in adb("uninstall", PACKAGE):
        raise RuntimeError("Could not prepare for clean installation")
