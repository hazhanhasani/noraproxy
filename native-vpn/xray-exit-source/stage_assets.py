"""Copy only verified, exact official AAR geodata into a disposable source checkout."""
import argparse
import hashlib
from pathlib import Path
import re
from zipfile import ZipFile

OFFICIAL_SHA = 'bb419960ebfc29fb876b533d8e2f232cb5b85c087bfe52fd22a4a5f57d45f99e'

def stage(aar: Path, checkout: Path) -> None:
    with aar.open('rb') as stream:
        if hashlib.file_digest(stream, 'sha256').hexdigest() != OFFICIAL_SHA:
            raise ValueError('official AAR checksum mismatch')
    with ZipFile(aar) as source:
        assets = [m for m in source.infolist() if not m.is_dir() and m.filename.startswith('assets/')]
        names = {m.filename for m in assets}
        if len(assets) != len(names) or not {'assets/geoip.dat', 'assets/geosite.dat'} <= names:
            raise ValueError('missing or duplicate actual geo assets')
        if any(not re.fullmatch(r'assets/[a-zA-Z0-9._-]+', m.filename) or not 1 <= m.file_size <= 64 * 1024 * 1024 for m in assets):
            raise ValueError('unexpected archive asset')
        output = checkout / 'assets'
        if not output.is_dir() or output.is_symlink():
            raise ValueError('expected disposable upstream asset directory')
        for path in output.iterdir():
            if not path.is_file() or path.is_symlink():
                raise ValueError('unexpected asset directory member')
            path.unlink()
        for member in assets:
            data = source.read(member)
            (output / Path(member.filename).name).write_bytes(data)
            print(member.filename, hashlib.sha256(data).hexdigest())

def verify_rebuilt(original: Path, candidate: Path) -> None:
    with ZipFile(original) as src, ZipFile(candidate) as dst:
        original_assets = {m.filename: hashlib.sha256(src.read(m)).digest() for m in src.infolist() if not m.is_dir() and m.filename.startswith('assets/')}
        rebuilt_assets = {m.filename: hashlib.sha256(dst.read(m)).digest() for m in dst.infolist() if not m.is_dir() and m.filename.startswith('assets/')}
        # Gomobile may add its standard assets/ placeholder but no data changes.
        if original_assets != rebuilt_assets or 'classes.jar' not in dst.namelist() or 'jni/x86_64/libgojni.so' not in dst.namelist() or dst.testzip() is not None:
            raise ValueError('rebuilt AAR has changed assets or invalid JNI package')

if __name__ == '__main__':
    parser = argparse.ArgumentParser()
    parser.add_argument('official', type=Path)
    parser.add_argument('checkout', type=Path)
    parser.add_argument('--rebuilt', type=Path)
    args = parser.parse_args()
    if args.rebuilt:
        verify_rebuilt(args.official, args.rebuilt)
    else:
        stage(args.official, args.checkout)
