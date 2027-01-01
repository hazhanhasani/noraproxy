import unittest
from scripts.nora_android_release_mirror import catalog, MAX_APK

PREFIX = "https://github.com/hazhanhasani/noraproxy/releases/download/"


def release(version, beta=False, draft=False):
    tag = "v" + version
    names = [f"NoraProxy-{version}.apk"] + [f"NoraLite-{version}-{abi}.apk"
             for abi in ("arm64-v8a", "armeabi-v7a", "x86", "x86_64")]
    assets = []
    for name in names:
        for suffix, size in (("", 100_000_000), (".sha256", 98)):
            filename = name + suffix
            assets.append({"name": filename, "size": size, "state": "uploaded",
                "browser_download_url": PREFIX + tag + "/" + filename,
                "digest": "sha256:" + "a" * 64, "private_misc": "not exported"})
    return {"tag_name": tag, "prerelease": beta, "draft": draft,
            "assets": assets, "body": "تغییرات همین نسخه", "private_misc": "not exported"}


class MirrorTest(unittest.TestCase):
    def test_explicit_tracks_and_only_public_android_data(self):
        older, stable, beta = release("0.3.9"), release("0.4.0"), release("0.4.1-beta.1", True)
        result = catalog([older, beta, stable, release("0.4.2", draft=True),
                          release("0.4.9-beta.1", False), release("0.4.8", True),
                          release("0.4.8-dev", True), release("windows-v0.5.0")],
                         "2027-01-01T12:00:00Z")
        self.assertEqual(result["schema"], 1)
        self.assertEqual(result["generated_at"], "2027-01-01T12:00:00Z")
        self.assertEqual([x["tag_name"] for x in result["releases"]], ["v0.4.1-beta.1", "v0.4.0", "v0.3.9"])
        for item in result["releases"]:
            self.assertFalse(item["draft"])
            self.assertEqual(len(item["assets"]), 10)
            self.assertNotIn("private_misc", item)
            self.assertNotIn("private_misc", item["assets"][0])

    def test_malformed_latest_must_not_silently_advertise_older_as_latest(self):
        for mutation in (
            lambda item: item["assets"].pop(),
            lambda item: item["assets"][0].update(state="new"),
            lambda item: item["assets"][0].update(browser_download_url="https://evil.example/x"),
            lambda item: item["assets"][0].update(size=MAX_APK + 1),
            lambda item: item["assets"][0].update(digest="sha256:bad"),
            lambda item: item["assets"].append(item["assets"][0]),
        ):
            newest = release("0.4.1-beta.1", True); mutation(newest)
            with self.assertRaises(ValueError):
                catalog([release("0.4.0"), newest], "2027-01-01T12:00:00Z")

    def test_no_drafts_and_need_stable(self):
        for feed in ([], [release("0.4.0", draft=True)], [release("0.4.1-beta.1", True)]):
            with self.assertRaises(ValueError):
                catalog(feed, "2027-01-01T12:00:00Z")

    def test_digest_absent_has_exact_release_checksum(self):
        stable = release("0.4.0")
        stable["assets"][0].pop("digest")
        result = catalog([stable], "2027-01-01T12:00:00Z")
        self.assertNotIn("digest", result["releases"][0]["assets"][0])
        self.assertTrue(result["releases"][0]["assets"][1]["name"].endswith(".sha256"))
