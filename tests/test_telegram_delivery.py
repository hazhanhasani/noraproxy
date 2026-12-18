"""Offline release checks. No API credentials, Telegram transport or network."""
import hashlib
import json
import os
from pathlib import Path
import subprocess
import sys
import tempfile
import unittest

ROOT = Path(__file__).resolve().parents[1]
SCRIPT = ROOT / "scripts/post_telegram_release.sh"
TAG = "v0.3.0"
APK = "NoraProxy-0.3.0.apk"
RECEIPT = "NoraProxy-0.3.0.telegram.json"
PENDING = "NoraProxy-0.3.0.telegram.pending.json"


class TelegramDeliveryTests(unittest.TestCase):
    def setUp(self):
        temp = tempfile.TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        self.base = Path(temp.name)
        self.release = self.base / "public"
        self.release.mkdir()
        data = b"x" * 1_100_000
        self.digest = hashlib.sha256(data).hexdigest()
        (self.release / APK).write_bytes(data)
        (self.release / (APK + ".sha256")).write_text(f"{self.digest}  {APK}\n")

        # Stub gh and Telethon at their process/network boundaries. The real
        # caption, APK checks and receipt writer still run.
        self.executable("gh", r"""#!/usr/bin/env python3
import json, os, shutil, sys
from pathlib import Path
public = Path(os.environ["PUBLIC"])
mode = os.environ.get("TEST_FAILURE")
args = sys.argv[1:]
assert args[0] == "release" and args[2] == "v0.3.0", args
if args[1] == "view":
    if mode == "view":
        sys.exit(1)
    if "--jq" in args:
        print("\n".join(p.name for p in public.iterdir()))
    else:
        print(json.dumps({"tagName":args[2], "isDraft":mode=="draft",
                          "isPrerelease":mode=="preview",
                          "assets":[{"name":p.name} for p in public.iterdir()]}))
elif args[1] == "download":
    target = Path(args[args.index("--dir")+1])
    for i, flag in enumerate(args):
        if flag == "--pattern":
            shutil.copyfile(public / args[i+1], target / args[i+1])
elif args[1] == "upload":
    src = Path(args[3])
    if (mode == "upload" and src.name.endswith(".telegram.json")) or (
            mode == "race" and src.name.endswith(".pending.json")):
        sys.exit(1)
    with (public / src.name).open("xb") as f:
        f.write(src.read_bytes())
elif args[1] == "delete-asset":
    assert args[3].endswith(".pending.json")
    (public / args[3]).unlink()
else:
    raise AssertionError(args)
""")
        self.executable("python3", f"""#!/bin/bash
if [[ $1 == -m && $2 == pip ]]; then exit 0; fi
exec "{sys.executable}" "$@"
""")
        package = self.base / "telethon"
        package.mkdir()
        (package / "sessions.py").write_text("StringSession = object\n")
        (package / "__init__.py").write_text("""import os
from types import SimpleNamespace
class TelegramClient:
    def __init__(self, *args, **kwargs): pass
    async def start(self, **kwargs): pass
    async def get_input_entity(self, channel): return channel
    async def disconnect(self): pass
    async def send_file(self, channel, apk, **kwargs):
        assert channel == '@noraproxy'
        with open(os.environ['SEND_LOG'], 'a') as f:
            print(channel, file=f)
        if os.environ.get('TEST_FAILURE') == 'unknown':
            raise RuntimeError('No confirmation')
        return SimpleNamespace(id=54)
""")

    def executable(self, name, source):
        path = self.base / name
        path.write_text(source)
        path.chmod(0o755)

    def invoke(self, failure="", **extra):
        env = dict(PATH=f"{self.base}:/usr/bin:/bin", PYTHONPATH=str(self.base),
                   PYTHONDONTWRITEBYTECODE="1", RUNNER_TEMP=str(self.base),
                   GITHUB_STEP_SUMMARY=str(self.base / "summary"),
                   PUBLIC=str(self.release), SEND_LOG=str(self.base / "calls"),
                   TEST_FAILURE=failure, NORA_TG_API_ID="123", NORA_TG_API_HASH="fake",
                   NORA_TG_BOT_TOKEN="fake", NORA_TG_CHANNEL_ID="@noraproxy")
        env.update(extra)
        result = subprocess.run(["bash", str(SCRIPT), TAG[1:], "owner/repo",
                                 str(self.base / "signed")], env=env, cwd=ROOT,
                                text=True, capture_output=True, timeout=15)
        return result

    def sent(self):
        log = self.base / "calls"
        return log.read_text().splitlines() if log.exists() else []

    def test_only_one_upload_with_verified_receipt(self):
        result = self.invoke()
        self.assertEqual(result.returncode, 0, result.stderr)
        receipt = json.loads((self.release / RECEIPT).read_text())
        self.assertEqual(receipt["apk_sha256"], self.digest)
        self.assertEqual(receipt["message_id"], 54)
        self.assertFalse((self.release / PENDING).exists())
        self.assertEqual(self.invoke().returncode, 0)
        self.assertEqual(self.sent(), ["@noraproxy"])
        self.assertIn("https://t.me/noraproxy/54", (self.base / "summary").read_text())

    def test_no_send_without_verified_stable_release_and_exclusive_claim(self):
        for failure in ("view", "draft", "preview", "race"):
            with self.subTest(failure=failure):
                self.assertNotEqual(self.invoke(failure).returncode, 0)
                self.assertEqual(self.sent(), [])

    def test_uncertain_send_or_receipt_failure_never_reposts(self):
        for failure in ("unknown", "upload"):
            with self.subTest(failure=failure):
                self.assertNotEqual(self.invoke(failure).returncode, 0)
                self.assertTrue((self.release / PENDING).exists())
                self.assertNotEqual(self.invoke().returncode, 0)
                self.assertEqual(self.sent(), ["@noraproxy"])
                (self.release / PENDING).unlink()
                (self.base / "calls").unlink()

    def test_missing_configuration_cannot_report_success(self):
        self.assertNotEqual(self.invoke(NORA_TG_API_ID="", NORA_TG_OPTIONAL="true").returncode, 0)
        self.assertEqual(self.sent(), [])
        self.assertFalse((self.release / PENDING).exists())

    def test_invalid_checksum_cannot_claim_or_send(self):
        (self.release / (APK + ".sha256")).write_text("0" * 64 + "  " + APK + "\n")
        self.assertNotEqual(self.invoke().returncode, 0)
        self.assertEqual(self.sent(), [])
        self.assertFalse((self.release / PENDING).exists())

    def test_malformed_receipt_is_not_success_or_permission_to_send(self):
        (self.release / RECEIPT).write_text("{}")
        self.assertNotEqual(self.invoke().returncode, 0)
        self.assertEqual(self.sent(), [])
