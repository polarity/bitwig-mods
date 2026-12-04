"""Verify public provenance cannot silently accept locally replaced model weights."""
import hashlib
from pathlib import Path
import tempfile
import unittest
from unittest.mock import patch

from build_analyzer import verify_public_model


class PublicModelTests(unittest.TestCase):
    def test_committed_binary_and_lfs_pointer_match_only_the_recorded_bytes(self):
        with tempfile.TemporaryDirectory() as temporary:
            root = Path(temporary)
            file = root / "Source/Crawler/XCrawler/Resources/Models/test.model"
            file.parent.mkdir(parents=True)
            content = b"public model fixture"
            digest = hashlib.sha256(content).hexdigest()
            pointer = f"version https://git-lfs.github.com/spec/v1\noid sha256:{digest}\nsize {len(content)}\n".encode()
            for committed in (content, pointer):
                with self.subTest(lfs=committed == pointer), patch("subprocess.check_output", return_value=committed):
                    file.write_bytes(content)
                    self.assertEqual(verify_public_model(root, "test.model"), digest)
                    file.write_bytes(b"private replacement")
                    with self.assertRaisesRegex(RuntimeError, "differs from pinned"):
                        verify_public_model(root, "test.model")


if __name__ == "__main__":
    unittest.main()
