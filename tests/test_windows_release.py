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
        defaults = re.findall(r'^\s*#define NoraCombinedVersion "([^"]+)"$', setup, re.MULTILINE)
        self.assertEqual(defaults, [version])
        self.assertRegex(setup, r'(?m)^#ifndef NoraCombinedVersion\n[ \t]+#define NoraCombinedVersion "[^"]+"\n#endif$')
        self.assertEqual(re.findall(r"^AppVersion=(.+)$", setup, re.MULTILINE), ["{#NoraCombinedVersion}"])
        self.assertIn(f'#define MyAppVersion "{version}"', (WIN / "installer/NoraProxy.iss").read_text())
        workflow = (ROOT / ".github/workflows/windows.yml").read_text(encoding="utf-8")
        versions = set(re.findall(r"NoraProxy-(?:Xray-)?Setup-([0-9.]+)-win-x64", workflow))
        self.assertEqual(versions, {version, "0.2.1"})  # pinned upgrade baseline
        name = f"NoraProxy-Xray-Setup-{version}-win-x64"
        self.assertRegex(
            setup,
            r'(?m)^    #define ReviewFile "NoraProxy-Xray-Setup-" \+ NoraCombinedVersion \+ "-win-x64"$',
        )
        notes = (WIN / f"windows-preview-v{version}.md").read_text(encoding="utf-8")
        self.assertIn(name + ".exe", notes)
        self.assertIn(f"NoraProxy-Setup-{version}-win-x64.exe", notes)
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
        self.assertIn('for file in "$bundle" "$desktop"', preview)
        self.assertIn('if cmp -s "$bundle" "$desktop"', preview)
        self.assertIn('"candidate/$desktop" "candidate/$desktop.sha256"', preview)
        self.assertIn('LegacyUpdate.Tests', signed)
        self.assertIn('--live', preview)
        self.assertNotIn("id-token", preview)

    def test_per_user_upgrade_requires_explicit_runtime_consent(self):
        setup = (WIN / "installer/NoraProxy.iss").read_text()
        self.assertIn("PrivilegesRequired=lowest", setup)
        self.assertIn("AppId={{C1816051-D2AF-4AB6-8BCE-78EAD417DF3D}", setup)
        self.assertIn("Flags: dontcopy nocompression", setup)
        guards = ["if WizardSilent then Exit", "MB_DEFBUTTON2) <> IDYES then Exit",
                  "ExtractTemporaryFile(", "TFileStream.Create(", "GetSHA256OfFile(",
                  "ShellExec(", "LockedFile.Free;"]
        positions = [setup.index(guard) for guard in guards]
        self.assertEqual(positions, sorted(positions))
        self.assertNotIn("/VERYSILENT", setup)
        self.assertIn("PrivilegesRequired=admin", (WIN / "installer/NoraTunnelRuntime.iss").read_text())
