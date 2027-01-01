"""Fresh hosted Android: simulate public API HTTP 403, then fetch the real official mirror over TLS."""
from pathlib import Path
import sys
from nora_ui_smoke import APP, adb


def run(debug, fixture):
    assert f"package:{APP}" not in adb("shell", "pm", "list", "packages").splitlines()
    adb("install", str(debug))
    adb("install", str(fixture))
    runners = [line.split()[0].removeprefix("instrumentation:")
               for line in adb("shell", "pm", "list", "instrumentation").splitlines()
               if line.startswith("instrumentation:") and line.endswith("(target=" + APP + ")")]
    assert len(runners) == 1, "Expected one isolated instrumentation runner"
    result = adb("shell", "am", "instrument", "-w", "-e", "class",
                 "com.v2ray.ang.ui.main.NoraReleaseMirrorFixtureTest#publicMirrorRepairsRateLimitedMetadataWithoutRelaxingSelection",
                 runners[0])
    print(result, flush=True)
    assert "OK (1 test)" in result and "FAILURES!!!" not in result, "Actual official metadata mirror validation failed"


if __name__ == "__main__":
    assert len(sys.argv) == 3 and all(Path(arg).is_file() for arg in sys.argv[1:])
    run(Path(sys.argv[1]), Path(sys.argv[2]))
