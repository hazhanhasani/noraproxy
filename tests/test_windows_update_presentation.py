"""Consumer-side update safety checks in addition to the hosted installer proof."""
from pathlib import Path
import unittest

ROOT = Path(__file__).resolve().parents[1]
WINDOWS = ROOT / "desktop/windows/NoraProxy.Windows"


class WindowsUpdatePresentationTests(unittest.TestCase):
    def test_check_does_not_download_until_clicked(self):
        source = (WINDOWS / "MainWindow.xaml.cs").read_text(encoding="utf-8")
        check = source.split("private async Task RunAutomaticUpdatesAsync", 1)[1]
        check, download = check.split("private async void DownloadUpdate_Click", 1)
        self.assertIn("_updates.CheckAsync(ct)", check)
        self.assertIn("{selected.Version} آمادهٔ دانلود", check)
        self.assertNotIn("DownloadUpdateAsync(", check)
        self.assertNotIn("DownloadVerifiedAsync(", check)
        self.assertIn("await DownloadUpdateAsync(selected, ct)", download)

    def test_manual_install_cannot_authorize_an_unsigned_package(self):
        source = (WINDOWS / "Core/WindowsUpdateService.cs").read_text(encoding="utf-8")
        execute = source.split("public async Task OpenInstallerAsync", 1)[1]
        self.assertIn("!IsOfficialDownload(update)", execute)
        self.assertIn("MatchesChecksum(receipt.Digest", execute)
        self.assertLess(execute.index("InstalledClient.VerifySignature"), execute.index("Process.Start"))
        self.assertIn("IsBundle || UnsignedPreview", source)
