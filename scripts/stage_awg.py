"""Build the pinned AmneziaWG userspace backend separately from stock WireGuard."""
import os
from pathlib import Path
import shutil
import subprocess
import tempfile

REV = "5c16489e2cd9ed3a0a7a27c7445bba5238132f86"
SOURCE = "https://github.com/amnezia-vpn/amneziawg-android.git"
TARGETS = {
    "arm64-v8a": ("arm64", "aarch64"),
    "armeabi-v7a": ("arm", "armv7a"),
    "x86": ("386", "i686"),
    "x86_64": ("amd64", "x86_64"),
}


def stage_java(repo, src):
    package = Path("org/amnezia/awg")
    java = src / "java" / package
    shutil.copytree(repo / "tunnel/src/main/java" / package, java,
                    ignore=shutil.ignore_patterns("AwgQuickBackend.java", "ToolsInstaller.java", "RootShell.java"),
                    dirs_exist_ok=True)
    backend = java / "backend/GoBackend.java"
    content = backend.read_text()
    old = 'SharedLibraryLoader.loadSharedLibrary(context, "wg-go");'
    if content.count(old) != 1:
        raise ValueError("Unexpected AWG library loader")
    backend.write_text("// NoraProxy uses a distinct library name alongside WireGuard.\n" +
                       content.replace(old, 'SharedLibraryLoader.loadSharedLibrary(context, "nora-awg");'))
    notices = src / "assets/licenses/amneziawg"
    notices.mkdir(parents=True, exist_ok=True)
    shutil.copyfile(repo / "COPYING", notices / "COPYING")
    (notices / "SOURCE.txt").write_text(f"{SOURCE} @ {REV}\nNoraProxy changes the shared library name.\n")


def stage(src):
    compiler = Path(os.environ["NDK_HOME"]) / "toolchains/llvm/prebuilt/linux-x86_64/bin"
    with tempfile.TemporaryDirectory() as work:
        repo = Path(work)
        def git(*args):
            subprocess.run(["git", *args], cwd=repo, check=True)
        git("init", "-q")
        git("fetch", "--depth=1", SOURCE, REV)
        git("checkout", "--detach", REV)
        stage_java(repo, src)
        module = repo / "tunnel/tools/libwg-go"
        for abi, (arch, triple) in TARGETS.items():
            dest = src / "jniLibs" / abi
            dest.mkdir(parents=True, exist_ok=True)
            env = dict(os.environ, GOARCH=arch, GOOS="android", CGO_ENABLED="1",
                       CC=str(compiler / f"{triple}-linux-android{'eabi' if arch == 'arm' else ''}24-clang"),
                       CGO_LDFLAGS="-Wl,-soname,libnora-awg.so -Wl,-z,max-page-size=16384")
            if arch == "arm":
                env["GOARM"] = "7"
            subprocess.run(["go", "build", "-mod=readonly", "-tags", "linux", "-trimpath",
                            "-buildvcs=false", "-buildmode=c-shared", "-o", str(dest / "libnora-awg.so"), "."],
                           cwd=module, env=env, check=True)
            (dest / "libnora-awg.h").unlink(missing_ok=True)
        subprocess.run(["go", "mod", "verify"], cwd=module, check=True)
        core = subprocess.check_output(["go", "list", "-m", "-f", "{{.Dir}}",
                                      "github.com/amnezia-vpn/amneziawg-go/v3"], cwd=module, text=True).strip()
        shutil.copyfile(Path(core) / "LICENSE", src / "assets/licenses/amneziawg/GO-LICENSE")
