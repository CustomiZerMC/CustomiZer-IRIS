# ShaderGUI compatibility validation matrix — PR 6

## Evidence levels

- Static preflight verifies resource entries and the 26.3 vertex shader interface; it does not compile GLSL.
- JVM matrix tests exercise compatibility activation and restoration across 256 combinations.
- Runtime verification requires the actual game, shader pack, generated resource pack, screenshots and logs.
  A green Gradle build is not sufficient to mark a shader pack compatible.

## Local read-only preflight

On the maintainer's Windows machine, inspected `CustomiZer-26.3-compatibility-test.zip`
and the installed vanilla Minecraft 26.3 JAR without altering the game directory.
Pack SHA-256: `46cc75ce50a396f1b92d0ab089274c31191ee22665f7144322e1f188d7489b21`.

Client JAR SHA-256: `4508d006323f24fa02876310c192d739af56516eb259000ac50f0909a68c9a2d`.

The committed Python preflight returned exit code 0 (7/7 checks passed); its four
Python unit tests also passed on this machine. The pack contains the generated shader,
GUI font, pack format 97, and SSO extension.
The exact detection patterns matched and the 14 extracted interface/include/extension
lines matched the vanilla client (structural comparison, not GLSL validation).
Fabric Loader 0.20.1 for 26.3 was installed. The default profile's mods directory had
Fabric API and a test MCP mod, but no Iris/Sodium JAR. BSL v8.4.01.2 and SEUS PTGI E12
archives were present with .disabled suffixes; Complementary was not present in the
inspected shaderpacks directory. Neither installed archive was loaded or validated.
Other game profiles were not inspected.

## Repeatable preflight

From the repository root, using Python 3 and the exact generated resource pack:

```sh
python tools/check_shadergui_pack.py --pack path/to/generated.zip --client-jar path/to/26.3.jar
python -m unittest discover -s tools -p 'test_check_shadergui_pack.py'
./gradlew :common:test
```

Record hashes, retain stdout and use the exact same pack in all client comparisons.
The preflight is intentionally strict about the interface and pack format for this
version; a mismatch is a review gate, not necessarily proof that the pack cannot work.

## Minecraft 26.4 runtime results (1.0.0-beta.4, 2027-01-01)

Fabric Loader 0.20.1, Sodium 0.9.4+mc26.4, Complementary Reimagined r5.10.1, a generated CustomiZer
pack (format 104), single player, Windows 11. Checked by eye on screenshots: HUD, full-screen ShaderGUI,
animated chest menu, 3D mesh armor, vanilla text, titles, chat, boss bar and scoreboard.

| Minecraft | Backend | GPU | Result |
| --- | --- | --- | --- |
| 26.4.1 | Vulkan | NVIDIA RTX 4060 Laptop | Pass, with pack reload, shader toggle, dimension change and 1080p |
| 26.4.1 | OpenGL | NVIDIA RTX 4060 Laptop | Pass, with pack reload, shader toggle, dimension change and 1080p |
| 26.4.1 | Vulkan | AMD Radeon integrated | Pass, short run |
| 26.4 | Vulkan | NVIDIA RTX 4060 Laptop | Pass, short run |

Not tested: BSL and other shader packs, Intel GPUs, Linux, macOS, multiplayer, ShaderGUI panels placed
in the world, clicks inside ShaderGUI, and NeoForge (it compiles only).

## Real client matrix (26.3)

All cases are pending GPU verification. Use an isolated Fabric 26.3 profile, exact fork
build, and a Sodium version matched to the fork's pinned build dependency
(0.9.3-beta.5+mc26.3 at the reviewed revision). Do not install stock Iris alongside
the fork. Record compatible shader pack releases rather than assuming old ZIPs work.

| ID | Client and shader state | Resource pack | Runtime result |
| --- | --- | --- | --- |
| V01 | Vanilla 26.3 | CustomiZer | Pending |
| S01 | Fabric + Sodium, no Iris | CustomiZer | Pending |
| I01 | Upstream Iris + Sodium, shaders off | CustomiZer | Pending |
| I02 | Upstream Iris + Sodium, shaders on | CustomiZer | Pending |
| F01 | Fork + Sodium, shaders off | CustomiZer | Pending |
| F02 | Fork + Sodium, Complementary Reimagined | CustomiZer | Pending |
| F03 | Fork + Sodium, Complementary Unbound | CustomiZer | Pending |
| F04 | Fork + Sodium, BSL | CustomiZer | Pending |
| F05 | Fork + Sodium, another compatible pack (e.g. Sildur's) | CustomiZer | Pending |
| F06 | Fork + Sodium, shaders on | No CustomiZer | Pending |
| F07 | Fork + Sodium, same pack as F02/F04, master protection off | CustomiZer | Pending |
| F08 | Fork + Sodium, shader toggle, pack reload, reconnect, dimension change | CustomiZer | Pending |

Test first on OpenGL when supported by the selected 26.3 client/backend; repeat for
Vulkan separately before advertising it. NeoForge and DISPLAY_ENTITY world rendering
remain separate acceptance scopes.

## Per-case procedure and release gate

1. Save game/fork/Sodium/loader/backend/GPU/pack versions, hashes, resolution and GUI scale.
2. Open the same ShaderGUI map and HUD, compare with V01, exercise cursor, clicks,
   scroll, animation, tint, transparency, text and overlapping elements.
3. Inspect terrain, shadows, water, chat, scoreboard and normal items for regression.
4. Save screenshots and latest.log; inspect ShaderGUI detection, GUI scope,
   composition-order, GUI pass routing and any shader compile/link or graphics error.
5. For failures, compare PR 3 and PR 4 guards independently using the documented JVM
   overrides. Do not mark a case PASS without actual observations.

Use the evidence template for every case, including FAIL or BLOCKED. Missing data
must stay pending. Do not advertise BSL, Complementary, other packs or full
compatibility until the corresponding runtime cases pass.

## Limitations

No Minecraft client was launched with the fork during this PR. No shader pack was
enabled, no GPU screenshots or active draw/compile observations were collected.
The actual failure mechanism is still unconfirmed.
