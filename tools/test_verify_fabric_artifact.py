import hashlib
import json
import tempfile
import unittest
import zipfile
from pathlib import Path

from verify_fabric_artifact import PREFIX, REQUIRED, stage

VERSION = "1.12.6+mc26.4.1-customizer.1.0.0-beta.1"


class FabricArtifactTest(unittest.TestCase):
    def make_jar(self, root, version=VERSION, missing=None, identity="iris"):
        path = root / (PREFIX + version + ".jar")
        with zipfile.ZipFile(path, "w") as archive:
            for entry in REQUIRED - {missing, "fabric.mod.json"}:
                archive.writestr(entry, "fixture")
            archive.writestr("fabric.mod.json", json.dumps({
                "id": identity, "name": "CustomiZer-IRIS", "version": version,
            }))
        return path

    def test_release_and_checksum(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            jar = self.make_jar(root)
            output = root / "out"
            self.assertEqual(stage(root, output, "v1.0.0-beta.1").read_bytes(), jar.read_bytes())
            self.assertIn(hashlib.sha256(jar.read_bytes()).hexdigest(),
                          (output / "SHA256SUMS.txt").read_text())

    def test_snapshot_not_release(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            self.make_jar(root, VERSION + ".build.12")
            with self.assertRaises(ValueError):
                stage(root, root / "out", "v1.0.0-beta.1")

    def test_missing_entry_rejected(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            self.make_jar(root, missing="LICENSE")
            with self.assertRaises(ValueError):
                stage(root, root / "out")

    def test_wrong_identity_rejected(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            self.make_jar(root, identity="other")
            with self.assertRaises(ValueError):
                stage(root, root / "out")

    def test_ambiguous_candidates_rejected(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            self.make_jar(root)
            self.make_jar(root, VERSION + ".local")
            with self.assertRaises(ValueError):
                stage(root, root / "out")


if __name__ == "__main__":
    unittest.main()
