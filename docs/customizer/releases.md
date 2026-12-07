# CustomiZer-IRIS experimental releases

First candidate: fork version 1.0.0-beta.1; upstream Iris 1.12.3; Minecraft 26.3.
The Fabric mod ID remains iris. The metadata version keeps the upstream semantic
version for dependent mods, with a fork-specific build metadata suffix:
1.12.3+mc26.3-customizer.1.0.0-beta.1. CI builds append .build.N;
local builds append .local. GitHub beta tags use v1.0.0-beta.1.

## Candidate build and install

Use the Fabric candidate artifact of a successful workflow run, unzip it, and verify
SHA256SUMS.txt. Use a separate Minecraft instance with Java 25, Minecraft 26.3,
Fabric Loader 0.20.1 and Sodium 0.9.3-beta.5+mc26.3 (pinned build dependency).
Remove stock Iris from that instance. Put the candidate JAR in mods, never both.
The fork does not query upstream Iris's update index. Check this fork's releases manually.

```sh
./gradlew :common:test :fabric:build
python3 tools/verify_fabric_artifact.py --directory build/libs --output build/candidate
```

The existing CI also compiles NeoForge, but only Fabric is staged for first beta
distribution. Artifact checks are structural, not a client launch.

## Draft beta workflow

1. Merge changes after passing CI, create the exact beta tag on the reviewed commit.
2. Run "CustomiZer-IRIS beta release draft" on the default branch and enter that tag.
3. The workflow validates tag/version/ancestry, runs tests, builds with
   -Pbuild.release=true, verifies the Fabric JAR and produces SHA-256 checksums.
4. Only a **draft prerelease** is created. It is not automatically published.
   The inherited upstream Modrinth/CurseForge publishing workflow is removed.
5. Review the runtime matrix and distribution obligations before publishing. Label
   any beta experimental; stable release requires documented successful runtime tests.

## License and attribution gate

Keep original Iris credits, LGPL-3.0-only notice, license and dependency notice.
This fork is unofficial and retains the upstream mod ID for compatibility only.
The upstream dependency notice explicitly flags glsl-transformer (AGPL-3.0).
Before public distribution, review all bundled dependencies, provide the full required
license texts, notices, exact corresponding source and any required build/relinking
materials. The exact tagged source is linked in the draft; the JAR contains the
existing upstream license and dependency notice. These steps alone are not a completed
license compliance review. Do not publish until that review is complete.

No GPU compatibility evidence exists yet for BSL, Complementary, Vulkan or world
DISPLAY_ENTITY panels. Refer to the runtime evidence matrix. A successful build
does not establish functional ShaderGUI compatibility.
