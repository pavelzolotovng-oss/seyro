import re
import sys
import subprocess

expected = sys.argv[1]
logs = subprocess.check_output(["adb", "logcat", "-d", "-s", "System.out:I"], text=True)
matches = re.findall(r"\bSEYRO_INSTALLER_READY (\d+) (\d+)\s*$", logs, re.MULTILINE)
if not matches:
    raise RuntimeError("Verified installer button coordinates missing")
x, y = matches[-1]
package = subprocess.check_output(["adb", "shell", "dumpsys", "package", "com.seyro.vpn"], text=True)
if re.search(r"\bversionCode=" + re.escape(expected) + r"\b", package):
    raise RuntimeError("Expected version installed before confirmation")
window = subprocess.check_output(["adb", "shell", "dumpsys", "window"], text=True)
focused = [line for line in window.splitlines() if "mCurrentFocus=" in line]
if not any(re.search(r"\bcom\.(?:google\.android|android)\.packageinstaller/", line) for line in focused):
    raise RuntimeError("System installer not focused: " + str(focused))
subprocess.run(["adb", "shell", "input", "tap", x, y], check=True)
print("System installer confirmation tapped")
