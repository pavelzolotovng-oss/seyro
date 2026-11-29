import re
import subprocess
import time
import xml.etree.ElementTree as ET

PACKAGES = {"com.google.android.packageinstaller", "com.android.packageinstaller"}
for _ in range(30):
    subprocess.run(["adb", "shell", "uiautomator", "dump", "/sdcard/seyro-ui.xml"], check=True)
    xml = subprocess.check_output(["adb", "shell", "cat", "/sdcard/seyro-ui.xml"])
    root = ET.fromstring(xml)
    for node in root.iter("node"):
        if (node.get("package") in PACKAGES
                and node.get("text", "").strip().lower() in {"update", "install", "обновить", "установить"}
                and node.get("enabled") == "true"):
            coords = list(map(int, re.findall(r"\d+", node.get("bounds", ""))))
            if len(coords) != 4:
                raise RuntimeError("Invalid installer button bounds")
            x1, y1, x2, y2 = coords
            subprocess.run(["adb", "shell", "input", "tap", str((x1+x2)//2), str((y1+y2)//2)], check=True)
            print("System installer confirmation tapped")
            raise SystemExit(0)
    time.sleep(2)
raise RuntimeError("System installer confirmation not found")
