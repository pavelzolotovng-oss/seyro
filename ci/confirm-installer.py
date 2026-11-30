import re
import sys
import subprocess
import time
import xml.etree.ElementTree as ET

PACKAGES = {"com.google.android.packageinstaller", "com.android.packageinstaller"}
expected = sys.argv[1]
for _ in range(60):
    package = subprocess.check_output(["adb", "shell", "dumpsys", "package", "com.seyro.vpn"], text=True)
    if re.search(r"\bversionCode=" + re.escape(expected) + r"\b", package):
        print("Expected version already installed")
        raise SystemExit(0)
    subprocess.run(["adb", "shell", "input", "keyevent", "KEYCODE_WAKEUP"], check=True)
    subprocess.run(["adb", "shell", "wm", "dismiss-keyguard"], check=True)
    subprocess.run(["adb", "shell", "uiautomator", "dump", "/sdcard/seyro-ui.xml"], check=True)
    xml = subprocess.check_output(["adb", "shell", "cat", "/sdcard/seyro-ui.xml"])
    root = ET.fromstring(xml)
    ET.ElementTree(root).write("emulator-results/installer-window.xml", encoding="utf-8")
    for node in root.iter("node"):
        if (node.get("package") in PACKAGES
                and (node.get("text", "").strip().lower() in {"update", "install", "обновить", "установить"} or node.get("resource-id", "").split(":id/")[-1] in {"install_button", "button1", "update_button"})
                and node.get("enabled") == "true"):
            coords = list(map(int, re.findall(r"\d+", node.get("bounds", ""))))
            if len(coords) != 4:
                raise RuntimeError("Invalid installer button bounds")
            x1, y1, x2, y2 = coords
            subprocess.run(["adb", "shell", "input", "tap", str((x1+x2)//2), str((y1+y2)//2)], check=True)
            print("System installer confirmation tapped")
            raise SystemExit(0)
    time.sleep(2)
print("Last visible nodes:", [(n.get("package"), n.get("resource-id"), n.get("text")) for n in root.iter("node")])
raise RuntimeError("System installer confirmation not found")
