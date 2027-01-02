"""Compare exactly the named synthetic fixture protobuf digests, not core log timestamps."""
import hashlib
import json
from pathlib import Path
import re
import sys


def compare(fixtures, before, after):
    names = [entry["name"] for entry in json.loads(fixtures.read_text())]

    def read(path):
        result = {}
        for line in path.read_text().splitlines():
            match = re.fullmatch(r"([a-z-]+) (xray\.proxy\.[a-z.]+\.\w+) ([a-f0-9]{64})", line)
            if match:
                if match[1] in result:
                    raise ValueError("duplicate proof")
                result[match[1]] = {"type": match[2], "sha256": match[3]}
            elif not re.fullmatch(r"\d{4}/\d\d/\d\d \d\d:\d\d:\d\d\.\d+ \[Warning\] common/errors: The feature (VMess|Shadowsocks|Trojan) .*", line):
                raise ValueError("unexpected core output")
        if list(result) != names:
            raise ValueError("missing or reordered fixture")
        return result

    old, new = read(before), read(after)
    if old != new:
        raise ValueError("compiled outbound configuration changed")
    return {"old": "676eaf66f8f0", "new": "b1ed35bdafa1",
            "fixtures": hashlib.sha256(fixtures.read_bytes()).hexdigest(),
            "compiled_proxy_configs": new}


if __name__ == "__main__":
    print(json.dumps(compare(*map(Path, sys.argv[1:])), indent=2))
