import hashlib
import io
import tarfile
import tempfile
import unittest
import zipfile
from pathlib import Path
from scripts.hiddify_640_candidate import extract_exact_member, inspect_android_aar, verify_sha256


class HiddifyCandidateTests(unittest.TestCase):
    def test_digest_must_match_before_using_artifact(self):
        with tempfile.TemporaryDirectory() as d:
            p = Path(d) / 'fixture'
            p.write_bytes(b'known fixture')
            verify_sha256(p, hashlib.sha256(p.read_bytes()).hexdigest())
            with self.assertRaises(ValueError):
                verify_sha256(p, '0' * 64)

    def test_extract_only_named_regular_member_no_link_or_duplicate(self):
        with tempfile.TemporaryDirectory() as d:
            p, out = Path(d) / 'fixture.tar', Path(d) / 'out'
            with tarfile.open(p, 'w') as t:
                member = tarfile.TarInfo('expected')
                member.size = 3
                t.addfile(member, io.BytesIO(b'abc'))
                link = tarfile.TarInfo('other')
                link.type = tarfile.SYMTYPE
                link.linkname = 'expected'
                t.addfile(link)
            extract_exact_member(p, 'expected', out, 8)
            self.assertEqual(out.read_bytes(), b'abc')
            with self.assertRaises(ValueError):
                extract_exact_member(p, 'other', out, 8)
            with self.assertRaises(ValueError):
                extract_exact_member(p, 'expected', out, 2)

    def test_android_aar_requires_exact_four_abi_and_bridge_classes(self):
        with tempfile.TemporaryDirectory() as d:
            p = Path(d) / 'fixture.aar'
            inner = io.BytesIO()
            names = ('Native', 'PlatformInterface', 'TunOptions', 'HiddifyCoreKt')
            with zipfile.ZipFile(inner, 'w') as z:
                for name in names:
                    z.writestr('com/hiddify/core/' + name + '.class', b'fixture')
            def aar(abis):
                with zipfile.ZipFile(p, 'w') as z:
                    z.writestr('classes.jar', inner.getvalue())
                    for abi in abis:
                        z.writestr('jni/' + abi + '/libhiddifycore.so', b'fixture')
            expected = ('arm64-v8a', 'armeabi-v7a', 'x86', 'x86_64')
            aar(expected)
            self.assertEqual(set(inspect_android_aar(p)), set(expected))
            aar(expected[:-1])
            with self.assertRaises(ValueError):
                inspect_android_aar(p)


if __name__ == '__main__':
    unittest.main()
