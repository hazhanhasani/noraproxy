import re
import unittest
from pathlib import Path
from xml.etree import ElementTree

ROOT = Path(__file__).resolve().parents[1]
WIN = ROOT / "desktop/windows"


class WindowsReleaseTests(unittest.TestCase):
    def test_version_matches_packaging(self):
        version = ElementTree.parse(WIN / "NoraProxy.Windows/NoraProxy.Windows.csproj").findtext(".//Version")
        self.assertRegex(version, r"^[0-9]+\.[0-9]\.[0-9]$")
        setup = (WIN / "installer/NoraTunnelRuntime.iss").read_text(encoding="utf-8")
        self.assertIn(f"AppVersion={version}\n", setup)
        self.assertIn(f'#define MyAppVersion "{version}"', (WIN / "installer/NoraProxy.iss").read_text())
        workflow = (ROOT / ".github/workflows/windows.yml").read_text(encoding="utf-8")
        self.assertEqual(set(re.findall(r"NoraProxy-(?:Xray-)?Setup-([0-9.]+)-win-x64", workflow)), {version})
        name = f"NoraProxy-Xray-Setup-{version}-win-x64"
        self.assertIn(f'#define ReviewFile "{name}"', setup)
        notes = (ROOT / f"release-notes/windows-preview-v{version}.md").read_text(encoding="utf-8")
        self.assertIn(name + ".exe", notes)
        self.assertIn("Unsigned", notes)

    def test_unsigned_preview_is_separate_and_explicit(self):
        workflow = (ROOT / ".github/workflows/windows.yml").read_text(encoding="utf-8")
        signed, preview = workflow.split("\n  unsigned-preview:\n")
        self.assertIn("verify_windows_publisher.ps1", signed)
        self.assertIn("needs: [tested-runtime, native-loopback, windows-preview]", preview)
        self.assertIn("github.ref == 'refs/heads/main' && success()", preview)
        self.assertIn("contains(github.event.head_commit.message", preview)
        self.assertIn("!inputs.publish_windows_preview", preview)
        self.assertIn('sha256sum "$file"', preview)
        self.assertIn("--prerelease --latest=false", preview)
        self.assertNotIn("NoraProxy-Setup-", preview)
        self.assertNotIn("id-token", preview)
