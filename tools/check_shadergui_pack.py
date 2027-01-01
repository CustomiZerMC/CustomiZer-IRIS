#!/usr/bin/env python3
"""Read-only preflight for a generated CustomiZer 26.4 pack and vanilla client JAR."""
import argparse
import hashlib
import json
import re
import sys
import zipfile
from pathlib import Path

SHADER = "assets/minecraft/shaders/core/text.vsh"
FONT = "assets/customizer_sg/font/gui.json"
MAX_SHADER_BYTES = 2 * 1024 * 1024
COMMENTS = re.compile(r"/\*.*?\*/|//[^\r\n]*", re.DOTALL)
SIGNATURES = (
    r"\bvoid\s+czsg_place\s*\(\s*inout\s+vec3\s+\w+\s*,\s*inout\s+vec4\s+\w+\s*\)",
    r"\bczsg_place\s*\(\s*czsgPos\s*,\s*czsgTint\s*\)\s*;",
    r"\bvec4\s+czsgTint\s*;",
)
INTERFACE = re.compile(
    r"(?m)^[ \t]*(?:layout\([^\r\n]*\)[ \t]+)?"
    r"(?:in|out|uniform|#include|#extension)\b[^\r\n]*"
)


def signature_matches(source):
    code = COMMENTS.sub(" ", source)
    return all(re.search(pattern, code) for pattern in SIGNATURES)


def interface_lines(source):
    return [line.strip() for line in INTERFACE.findall(COMMENTS.sub(" ", source))]


def read_entry(archive, name, limit):
    entries = [item for item in archive.infolist() if item.filename == name]
    if len(entries) != 1:
        raise ValueError(f"{name}: expected one entry, found {len(entries)}")
    if entries[0].file_size > limit:
        raise ValueError(f"{name}: entry exceeds {limit} bytes")
    with archive.open(entries[0]) as stream:
        raw = stream.read(limit + 1)
    if len(raw) > limit:
        raise ValueError(f"{name}: entry exceeds {limit} bytes")
    return raw.decode("utf-8")


def sha256(path):
    digest = hashlib.sha256()
    with path.open("rb") as stream:
        for chunk in iter(lambda: stream.read(1024 * 1024), b""):
            digest.update(chunk)
    return digest.hexdigest()


def inspect(pack_path, client_path):
    with zipfile.ZipFile(pack_path) as pack, zipfile.ZipFile(client_path) as client:
        custom = read_entry(pack, SHADER, MAX_SHADER_BYTES)
        vanilla = read_entry(client, SHADER, MAX_SHADER_BYTES)
        font = json.loads(read_entry(pack, FONT, 8 * 1024 * 1024))
        metadata = json.loads(read_entry(pack, "pack.mcmeta", 64 * 1024))
    custom_interface = interface_lines(custom)
    vanilla_interface = interface_lines(vanilla)
    checks = {
        "shadergui_signature": signature_matches(custom),
        "vanilla_not_detected": not signature_matches(vanilla),
        "gui_font_providers": isinstance(font, dict)
        and isinstance(font.get("providers"), list) and bool(font["providers"]),
        "separate_shader_objects": "GL_ARB_separate_shader_objects" in custom,
        "glsl_330": bool(re.search(r"(?m)^\s*#version\s+330\b", custom)),
        "pack_format_104": metadata.get("pack", {}).get("pack_format") == 104,
        "interface_lines_match": bool(vanilla_interface)
        and custom_interface == vanilla_interface,
    }
    return {
        "scope": "static resource preflight only; no shader compilation or GPU rendering",
        "pack_sha256": sha256(pack_path),
        "client_sha256": sha256(client_path),
        "custom_interface_lines": len(custom_interface),
        "vanilla_interface_lines": len(vanilla_interface),
        "checks": checks,
        "passed": all(checks.values()),
    }


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--pack", type=Path, required=True)
    parser.add_argument("--client-jar", type=Path, required=True)
    args = parser.parse_args()
    try:
        result = inspect(args.pack, args.client_jar)
    except (OSError, ValueError, RuntimeError, zipfile.BadZipFile) as error:
        print(json.dumps({"passed": False, "error": str(error)}))
        return 2
    print(json.dumps(result, indent=2))
    return 0 if result["passed"] else 1


if __name__ == "__main__":
    sys.exit(main())
