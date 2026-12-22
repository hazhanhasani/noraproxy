"""Static regression contracts, in addition to the hosted C# behavior tests."""
from pathlib import Path
import unittest

source = (Path(__file__).resolve().parents[1] / "desktop/windows/NoraProxy.Windows/Core/WindowsXrayProfile.cs").read_text()


class WindowsSecurityProfileTest(unittest.TestCase):
    def test_pinned_xray_exporter_defaults_are_canonicalized(self):
        self.assertIn("if (sni.Length == 0) sni = uri.IdnHost.Trim", source)
        self.assertIn('if (spider.Length == 0) spider = "/";', source)
        self.assertIn('Option("fp").ToLowerInvariant()', source)

    def test_security_fields_have_specific_local_diagnostics(self):
        for issue in ("SecurityServerName", "SecurityFingerprint", "RealityKey",
                      "RealityShortId", "RealitySpiderPath", "SecurityAlpn"):
            self.assertIn("XrayCompatibilityIssue." + issue + " =>", source)
        self.assertIn("XrayCompatibilityIssue.CertificateVerification", source)
