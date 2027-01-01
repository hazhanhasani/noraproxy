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
        for file in sorted(directory.iterdir()):
            if (file.is_file() and not file.is_symlink() and file.stat().st_size <= 1024 * 1024
                    and re.match(r"^(LICEN[CS]E|COPYING|NOTICE|PATENTS|AUTHORS)(?:[._-].*)?$", file.name, re.I)):
                dest = f"{slug}-{file.name}"
                shutil.copyfile(file, output / dest)
                files.append(dest)
        # A missing notice is a review blocker, not silently omitted.
        if not any(re.search(r"LICEN[CS]E|COPYING", f, re.I) for f in files):
            raise ValueError(f"License review required for {name}@{version}")
        catalog.append({"module": name, "version": version, "license_files": files})
    (output / "module-licenses.json").write_text(json.dumps(catalog, indent=2, sort_keys=True) + "\n")


if __name__ == "__main__":
    notices(Path(sys.argv[1]), Path(sys.argv[2]))
