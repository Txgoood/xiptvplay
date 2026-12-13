"""Fail closed on package/version regressions before build and after signing."""
import re
import sys
from pathlib import Path

def version(path):
    source = Path(path).read_text()
    package = re.search(r'applicationId\s+"([^"]+)"', source)[1]
    code = int(re.search(r'versionCode\s+(\d+)', source)[1])
    name = re.search(r'versionName\s+"(\d+\.\d+\.\d+)"', source)[1]
    if package != "com.xiptvplay.app":
        sys.exit("Unexpected applicationId")
    return code, tuple(map(int, name.split(".")))

old, new = map(version, sys.argv[1:3])
if new[0] <= max(old[0], 90) or new[1] <= max(old[1], (1,5,37)):
    sys.exit("Android update must increase versionCode and versionName")
if len(sys.argv) == 4:
    name = ".".join(map(str, new[1]))
    expected = f"package: name='com.xiptvplay.app' versionCode='{new[0]}' versionName='{name}'"
    if not Path(sys.argv[3]).read_text().startswith(expected):
        sys.exit("Signed APK does not match Gradle")
    print(expected)
