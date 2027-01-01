import tempfile
import unittest
import zipfile
from pathlib import Path

from check_shadergui_pack import FONT, SHADER, inspect, signature_matches


BASE = """#version 330
#extension GL_ARB_separate_shader_objects : require
layout(location = 0) in vec3 Position;
layout(location = 0) out vec4 vertexColor;
void main() {}
"""
CUSTOM = BASE.replace("void main() {}", """vec4 czsgTint;
void czsg_place(inout vec3 pos, inout vec4 tint) {}
void main() { vec3 czsgPos = Position; czsg_place(czsgPos, czsgTint); }
""")


class PackPreflightTest(unittest.TestCase):
    def make_files(self, directory, shader):
        pack, client = Path(directory) / "pack.zip", Path(directory) / "client.jar"
        with zipfile.ZipFile(pack, "w") as archive:
            archive.writestr(SHADER, shader)
            archive.writestr(FONT, '{"providers":[{"type":"space","advances":{}}]}')
            archive.writestr("pack.mcmeta", '{"pack":{"pack_format":104}}')
        with zipfile.ZipFile(client, "w") as archive:
            archive.writestr(SHADER, BASE)
        return pack, client

    def test_valid_generated_structure(self):
        with tempfile.TemporaryDirectory() as directory:
            self.assertTrue(inspect(*self.make_files(directory, CUSTOM))["passed"])

    def test_interface_drift_fails(self):
        with tempfile.TemporaryDirectory() as directory:
            altered = CUSTOM.replace("in vec3 Position", "in vec4 Position")
            result = inspect(*self.make_files(directory, altered))
            self.assertFalse(result["passed"])
            self.assertFalse(result["checks"]["interface_lines_match"])

    def test_comments_are_not_a_signature(self):
        self.assertFalse(signature_matches("/*" + CUSTOM + "*/"))

    def test_missing_shader_fails(self):
        with tempfile.TemporaryDirectory() as directory:
            pack, client = self.make_files(directory, CUSTOM)
            with zipfile.ZipFile(pack, "w") as archive:
                archive.writestr("pack.mcmeta", "{}")
            with self.assertRaises(ValueError):
                inspect(pack, client)


if __name__ == "__main__":
    unittest.main()
