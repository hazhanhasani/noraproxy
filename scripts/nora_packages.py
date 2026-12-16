"""Stage the four already signed, standalone ABI APKs without repacking a byte."""
from hashlib import sha256
from pathlib import Path
import shutil
import sys
import zipfile

ABIS = ("arm64-v8a", "armeabi-v7a", "x86_64", "x86")


def packages(source):
    for abi in ("universal", *ABIS):
        matches = list(source.glob(f"NoraProxy_*_{abi}.apk"))
        if len(matches) != 1:
            raise ValueError(f"Expected exactly one {abi} APK")
        apk, = matches
        with zipfile.ZipFile(apk) as package:
            arch = {p.split("/")[1] for p in package.namelist()
                    if p.startswith("lib/") and p.endswith(".so")}
        if arch != (set(ABIS) if abi == "universal" else {abi}):
            raise ValueError(f"Unexpected native libraries in {apk.name}: {sorted(arch)}")
        size = apk.stat().st_size
        if abi == "universal":
            full = size
        elif size >= full:
            raise ValueError(f"{abi} is not smaller than universal")
        print(f"{abi}: {size} bytes, {1 - size / full:.1%} smaller than universal")
        yield abi, apk


def stage(source, destination, version):
    variants = dict(packages(source))
    for abi in ABIS:
        apk = destination / f"NoraLite-{version}-{abi}.apk"
        shutil.copyfile(variants[abi], apk)
        digest = sha256(apk.read_bytes()).hexdigest()
        apk.with_suffix(".apk.sha256").write_text(f"{digest}  {apk.name}\n", encoding="ascii")


if __name__ == "__main__":
    if sys.argv[2] == "--compare":
        list(packages(Path(sys.argv[1])))
    else:
        stage(Path(sys.argv[1]), Path(sys.argv[2]), sys.argv[3])
