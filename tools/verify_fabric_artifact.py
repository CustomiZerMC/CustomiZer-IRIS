#!/usr/bin/env python3
"""Stage exactly one installable Fabric candidate and a SHA-256 manifest."""
import argparse
import hashlib
import json
import re
import shutil
import sys
import zipfile
from pathlib import Path

PREFIX = "customizer-iris-fabric-"
REQUIRED = {
    "fabric.mod.json",
    "LICENSE",
    "LICENSE-DEPENDENCIES",
    "mixins.iris.json",
    "mixins.iris.fabric.json",
    "net/irisshaders/iris/compat/customizer/ShaderGuiDiagnostics.class",
    "net/irisshaders/iris/compat/customizer/ShaderGuiSettings.class",
}


def stage(directory, output, release_tag=None):
    if release_tag and not re.fullmatch(r"v\d+\.\d+\.\d+-beta\.\d+", release_tag):
        raise ValueError("expected an explicit beta tag")
    jars = [
        path for path in directory.glob(PREFIX + "*.jar")
        if not path.stem.endswith(("-sources", "-dev", "-all", "-javadoc"))
    ]
    if len(jars) != 1:
        raise ValueError(f"expected exactly one Fabric candidate, found {len(jars)}")
    jar = jars[0]
    with zipfile.ZipFile(jar) as archive:
        missing = REQUIRED - set(archive.namelist())
        if missing:
            raise ValueError(f"missing JAR entries: {sorted(missing)}")
        meta = json.loads(archive.read("fabric.mod.json"))
        if meta.get("id") != "iris" or meta.get("name") != "CustomiZer-IRIS":
            raise ValueError("unexpected mod identity")
        version = meta.get("version", "")
        if not re.fullmatch(r"1\.12\.6\+mc26\.4\.1-customizer\.\d+\.\d+\.\d+-beta\.\d+(?:\.build\.\d+|\.local)?", version):
            raise ValueError(f"unexpected version: {version}")
        if jar.name != PREFIX + version + ".jar":
            raise ValueError("JAR filename does not match metadata version")
        if release_tag and version != "1.12.6+mc26.4.1-customizer." + release_tag[1:]:
            raise ValueError("release tag/version mismatch or snapshot artifact")
        if archive.testzip() is not None:
            raise ValueError("corrupt JAR")
    output.mkdir(parents=True, exist_ok=True)
    target = output / jar.name
    shutil.copyfile(jar, target)
    checksum = hashlib.sha256(target.read_bytes()).hexdigest()
    (output / "SHA256SUMS.txt").write_text(f"{checksum}  {target.name}\n", encoding="utf-8")
    print(f"Verified package structure: {target.name} ({checksum})")
    return target


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--directory", type=Path, required=True)
    parser.add_argument("--output", type=Path, required=True)
    parser.add_argument("--release-tag")
    args = parser.parse_args()
    try:
        stage(args.directory, args.output, args.release_tag)
    except (OSError, ValueError, zipfile.BadZipFile) as exc:
        print(f"Artifact verification failed: {exc}", file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
