"""Copy license/notice texts in the exact locked module graph, never arbitrary module content."""
import hashlib
import json
from pathlib import Path
import re
import sys
import shutil


def notices(modules, output):
    decoder = json.JSONDecoder()
    data = modules.read_text()
    i = 0
    catalog = []
    output.mkdir(parents=True, exist_ok=True)
    while data[i:].strip():
        i += len(data[i:]) - len(data[i:].lstrip())
        entry, length = decoder.raw_decode(data, i)
        i = length
        if entry.get("Main"):
            continue
        name, version, directory = entry["Path"], entry["Version"], Path(entry["Dir"])
        assert directory.is_dir() and entry.get("Replace") is None
        # The module source itself is pinned by go.sum, no private paths in catalog.
        slug = re.sub(r"[^a-zA-Z0-9._-]", "_", name) + "-" + hashlib.sha256(name.encode()).hexdigest()[:12]
        files = []
        root_license = False
        for file in sorted(directory.rglob("*")):
            if (file.is_file() and not file.is_symlink()
                    and file.resolve().is_relative_to(directory.resolve())
                    and file.stat().st_size <= 1024 * 1024
                    and re.match(r"^(LICEN[CS]E|COPYING|NOTICE|PATENTS|AUTHORS)(?:[._-].*)?$", file.name, re.I)):
                relative = file.relative_to(directory).as_posix()
                if file.parent == directory:
                    dest = f"{slug}-{file.name}"
                    root_license |= bool(re.match(r"^(LICEN[CS]E|COPYING)(?:[._-].*)?$", file.name, re.I))
                else:
                    # Preserve nested third-party licenses by exact relative identity.
                    # Do not expose private paths or overwrite identical basenames.
                    digest = hashlib.sha256(relative.encode()).hexdigest()[:16]
                    dest = f"{slug}-nested-{digest}-{file.name}"
                shutil.copyfile(file, output / dest)
                files.append(dest)
        # A missing root license is a review blocker, not silently omitted.
        if not root_license:
            raise ValueError(f"License review required for {name}@{version}")
        catalog.append({"module": name, "version": version, "license_files": files})
    (output / "module-licenses.json").write_text(json.dumps(catalog, indent=2, sort_keys=True) + "\n")


def runtime_notices(goroot, output):
    # Go's compiled runtime includes standard-library vendored code. Retain the
    # actual toolchain license and vendored third-party notices, not compiler files.
    output.mkdir(parents=True, exist_ok=True)
    license_file = goroot / "LICENSE"
    if not license_file.is_file() or license_file.is_symlink():
        raise ValueError("Go runtime license missing")
    for name in ("LICENSE", "PATENTS", "AUTHORS", "CONTRIBUTORS"):
        file = goroot / name
        if file.is_file() and not file.is_symlink():
            shutil.copyfile(file, output / f"Go-runtime-{name}.txt")
    vendor = goroot / "src/vendor"
    if vendor.is_dir():
        for file in sorted(vendor.rglob("*")):
            if (file.is_file() and not file.is_symlink() and file.resolve().is_relative_to(vendor.resolve())
                    and file.stat().st_size <= 1024 * 1024
                    and re.match(r"^(LICEN[CS]E|COPYING|NOTICE|PATENTS|AUTHORS)(?:[._-].*)?$", file.name, re.I)):
                relative = file.relative_to(vendor).as_posix()
                slug = re.sub(r"[^a-zA-Z0-9._-]", "_", relative)
                digest = hashlib.sha256(relative.encode()).hexdigest()[:12]
                shutil.copyfile(file, output / f"Go-stdlib-vendor-{digest}-{slug}")


if __name__ == "__main__":
    notices(Path(sys.argv[1]), Path(sys.argv[2]))
    if len(sys.argv) == 4:
        runtime_notices(Path(sys.argv[3]), Path(sys.argv[2]))
