"""Regression tests for GitHub ad auto-discovery; no Android toolchain required."""
import json
import tempfile
import unittest
from pathlib import Path
from unittest.mock import patch

from scripts.sync_nora_ads import synchronize


class NoraBannerSyncTest(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.addCleanup(self.tmp.cleanup)
        self.root = Path(self.tmp.name)
        self.ads = self.root / "assets" / "ads"
        self.ads.mkdir(parents=True)
        self.manifest = self.ads / "manifest.json"
        self.manifest.write_text(json.dumps({
            "version": 1, "enabled": True, "rotationSeconds": 8,
            "banners": [{"id": "banner-1", "file": "banner-1.webp", "enabled": True}]
        }), encoding="utf-8")

    def current(self):
        return json.loads(self.manifest.read_text(encoding="utf-8"))

    def test_uploaded_png_replaces_missing_placeholder(self):
        (self.ads / "file_001.png").write_bytes(b"good-image-data")
        self.assertTrue(synchronize(self.root))
        self.assertEqual([b["file"] for b in self.current()["banners"]], ["file_001.png"])
        self.assertFalse(synchronize(self.root))

    def test_preserves_click_target_and_title(self):
        (self.ads / "sale.webp").write_bytes(b"webp")
        doc = self.current()
        doc["banners"] = [{
            "id": "sale", "file": "sale.webp", "title": "پیشنهاد",
            "enabled": True, "target": "https://example.com"
        }]
        self.manifest.write_text(json.dumps(doc), encoding="utf-8")
        synchronize(self.root)
        self.assertEqual(self.current()["banners"][0]["target"], "https://example.com")
        self.assertEqual(self.current()["banners"][0]["title"], "پیشنهاد")

    def test_ignores_oversized_and_unsafe_filenames(self):
        (self.ads / "huge.png").write_bytes(b"x" * (2 * 1024 * 1024 + 1))
        (self.ads / "unsafe..name.png").write_bytes(b"x")
        (self.ads / "test.svg").write_text("<svg/>", encoding="utf-8")
        synchronize(self.root)
        self.assertEqual(self.current()["banners"], [])

    def test_catalog_retains_more_than_eight_images(self):
        for i in range(25):
            (self.ads / f"image_{i}.png").write_bytes(b"data")
        with patch("scripts.sync_nora_ads.image_timestamp", side_effect=lambda _r, p: int(p.stem.split("_")[1])):
            synchronize(self.root)
        items = self.current()["banners"]
        self.assertEqual(len(items), 25)
        self.assertEqual(items[0]["file"], "image_24.png")
        self.assertEqual(items[-1]["file"], "image_0.png")

    def test_preserves_configured_order_for_retained_images(self):
        for name in ("banner-1.webp", "new.webp"):
            (self.ads / name).write_bytes(b"data")
        with patch("scripts.sync_nora_ads.image_timestamp", side_effect=lambda _r, p: p.name == "new.webp"):
            synchronize(self.root)
        self.assertEqual([b["file"] for b in self.current()["banners"]],
                         ["banner-1.webp", "new.webp"])

    def test_replacing_same_filename_updates_revision(self):
        photo = self.ads / "sale.webp"
        photo.write_bytes(b"first version")
        synchronize(self.root)
        first_revision = self.current()["banners"][0]["sha"]
        self.assertRegex(first_revision, r"^[a-f0-9]{40}$")
        photo.write_bytes(b"second version")
        self.assertTrue(synchronize(self.root))
        second_revision = self.current()["banners"][0]["sha"]
        self.assertNotEqual(first_revision, second_revision)
        self.assertEqual(self.current()["banners"][0]["file"], "sale.webp")

    def test_rejects_insecure_click_targets(self):
        (self.ads / "ok.png").write_bytes(b"data")
        doc = self.current()
        doc["banners"] = [{
            "id": "ok", "file": "ok.png", "target": "javascript:alert(1)"
        }]
        self.manifest.write_text(json.dumps(doc), encoding="utf-8")
        synchronize(self.root)
        self.assertNotIn("target", self.current()["banners"][0])

    def test_preserves_native_promos_while_syncing_images(self):
        (self.ads / "feature.webp").write_bytes(b"image")
        doc = self.current()
        doc["nativePromos"] = [{
            "id": "quick-tile", "kind": "feature",
            "title": "اتصال سریع", "subtitle": "از تنظیمات سریع",
            "symbol": "⚡", "enabled": True
        }]
        self.manifest.write_text(json.dumps(doc), encoding="utf-8")
        synchronize(self.root)
        self.assertEqual(self.current()["nativePromos"][0]["id"], "quick-tile")
        self.assertEqual(self.current()["banners"][0]["kind"], "feature")

    def test_preserves_sponsored_identity_and_https_destination(self):
        (self.ads / "partner.webp").write_bytes(b"image")
        doc = self.current()
        doc["banners"] = [{
            "id": "partner", "file": "partner.webp", "title": "پیشنهاد ویژه",
            "kind": "sponsored", "advertiser": "فروشگاه نمونه",
            "target": "https://example.com/offer", "enabled": True
        }]
        self.manifest.write_text(json.dumps(doc), encoding="utf-8")
        synchronize(self.root)
        item = self.current()["banners"][0]
        self.assertEqual(item["kind"], "sponsored")
        self.assertEqual(item["advertiser"], "فروشگاه نمونه")
        self.assertEqual(item["target"], "https://example.com/offer")

    def test_drops_sponsored_banner_without_valid_advertiser_or_target(self):
        (self.ads / "partner.webp").write_bytes(b"image")
        doc = self.current()
        doc["banners"] = [{
            "id": "partner", "file": "partner.webp", "kind": "sponsored",
            "advertiser": "فروشگاه نمونه", "target": "javascript:alert(1)"
        }]
        self.manifest.write_text(json.dumps(doc), encoding="utf-8")
        synchronize(self.root)
        self.assertEqual(self.current()["banners"], [])


if __name__ == "__main__":
    unittest.main()
