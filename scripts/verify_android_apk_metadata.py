"""Assert the actual Play Store APK manifest metadata for every output."""
import re
import subprocess
import sys
from pathlib import Path

aapt2, folder, version, code = sys.argv[1:]
apks = sorted(Path(folder).glob("*.apk"))
if not apks:
    raise SystemExit("No APKs to verify")
expected = {"name": "app.noraproxy", "versionName": version, "versionCode": code}
for apk in apks:
    data = subprocess.check_output([aapt2, "dump", "badging", str(apk)], text=True, encoding="utf-8")
    package = [line for line in data.splitlines() if line.startswith("package: ")]
    metadata = dict(re.findall(r"(\w+)='([^']*)'", package[0])) if len(package) == 1 else {}
    for key, value in expected.items():
        if metadata.get(key) != value:
            raise SystemExit(f"{apk.name}: {key} expected {value!r}, got {metadata.get(key)!r}")
    print(f"{apk.name}: Android package and version metadata verified")
