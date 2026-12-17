#!/usr/bin/env python3
"""Rasterize the pinned flag-icons checkout (Inkscape 1.2+; no network)."""
import concurrent.futures
import subprocess
import sys
import tempfile
import zipfile
from pathlib import Path

REVISION = "0d7e1dc47b147f33201fcc745cf741c55d9973ac"
root = Path(__file__).resolve().parents[1]
upstream = Path(sys.argv[1]).resolve(strict=True)
head = subprocess.check_output(["git", "-C", upstream, "rev-parse", "HEAD"], text=True).strip()
if head != REVISION:
    raise SystemExit("Incorrect flag-icons checkout")
assets = root / "desktop/windows/NoraProxy.Windows"
sources = sorted((upstream / "flags/4x3").glob("*.svg"))
if not sources:
    raise SystemExit("No flag SVGs found")
with tempfile.TemporaryDirectory() as tmp:
    def render(svg):
        dst = Path(tmp) / (svg.stem + ".png")
        subprocess.run(["inkscape", str(svg), "--export-width=64", "--export-height=48",
                        "--export-filename=" + str(dst)], check=True, stdout=subprocess.DEVNULL)
        return dst
    with concurrent.futures.ThreadPoolExecutor(max_workers=12) as pool:
        images = list(pool.map(render, sources))
    with zipfile.ZipFile(assets / "Assets/Flags.zip", "w", zipfile.ZIP_DEFLATED) as pack:
        for path in images:
            info = zipfile.ZipInfo(path.name)
            info.compress_type = zipfile.ZIP_DEFLATED
            pack.writestr(info, path.read_bytes(), compresslevel=9)
(assets / "FlagIcons.LICENSE.txt").write_bytes((upstream / "LICENSE").read_bytes())
