from pathlib import Path
import unittest

ROOT = Path(__file__).resolve().parents[1]
MODULE = ROOT / "qa/hiddify-android"

class AndroidBridgeQAContract(unittest.TestCase):
    def test_isolated_package_has_no_vpn_or_install_permissions(self):
        manifest = (MODULE / "app/src/main/AndroidManifest.xml").read_text()
        gradle = (MODULE / "app/build.gradle.kts").read_text()
        self.assertIn('applicationId = "app.noraproxy.hiddifyqa"', gradle)
        self.assertNotIn('BIND_VPN_SERVICE', manifest)
        self.assertNotIn('REQUEST_INSTALL_PACKAGES', manifest)
        self.assertNotIn('app.noraproxy"', gradle)
        self.assertIn('android:allowBackup="false"', manifest)

    def test_test_uses_pinned_mtls_and_rejects_unregistered(self):
        source = (MODULE / "app/src/androidTest/kotlin/app/noraproxy/hiddifyqa/NativeBridgeTest.kt").read_text()
        self.assertIn('val mode = 1 // GRPC_NORMAL, mTLS', source)
        self.assertIn('debug = false', source)
        self.assertIn('listen = "127.0.0.1:', source)
        self.assertIn('addGrpcClientPublicKey(clientPem)', source)
        self.assertIn('trust(serverCert, emptyArray())', source)
        self.assertIn('catch (_: SSLException)', source)
        self.assertIn('closeCore(mode)', source)

    def test_workflow_downloads_only_pinned_aar_and_never_publishes(self):
        workflow = (ROOT / ".github/workflows/hiddify-android-bridge-qa.yml").read_text()
        self.assertIn("verify_sha256(archive, ANDROID_SHA)", workflow)
        self.assertIn("contents: read", workflow)
        self.assertIn("OK (1 test)", workflow)
        for forbidden in ("secrets.", "upload-artifact", "publish_release", "gh release", "pm grant"):
            self.assertNotIn(forbidden, workflow)
