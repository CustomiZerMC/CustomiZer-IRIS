# ShaderGUI compatibility audit — PR 1

Status: source audit complete; runtime reproduction pending. This change is documentation only.
Target: Minecraft 26.3, Fabric first; preserve upstream Iris shader-pack rendering.

## Reviewed revisions

- [CustomiZer-IRIS](https://github.com/CustomiZerMC/CustomiZer-IRIS/tree/40ce065d3791c50ba14cafcab99ffa84a14da720) (`26.3-new`).
- [CustomiZerMC-Plugin](https://github.com/CustomiZerMC/CustomiZerMC-Plugin/tree/e891ef83c8b567457c0412ca85c233f6945d02c4) (`main`).

## ShaderGUI contract

Plugin source references are relative to `customizer-plugin/src/main/java/fr/elias/customiZer/` unless stated otherwise.

| Source | Observed behavior |
| --- | --- |
| `resourcepack/api/ClientShaderDialect.java` | Protocol 777 selects SEPARATE_OBJECTS; output path is `assets/minecraft/shaders/core/text.vsh`. |
| `shadergui/internal/infrastructure/ShaderGuiContributor.java` | Generates the effective vertex shader per dialect; layers it onto compatible foreign text shaders. No shader emitted when no states exist. |
| `shadergui/internal/infrastructure/ShaderGenerator.java` | Inserts `czsg_place`, remaps position and applies `czsgTint`; leaves vanilla fragment interface intact. |
| `shadergui/internal/infrastructure/ShaderGuiPackCompiler.java` | Creates `customizer_sg:gui` and space/font resources; per-pack render states and glyph atlases. |
| `shadergui/internal/domain/GlyphCodec.java` | Ascent encodes state using MARK=1024, STATE_SHIFT=13, max 1000 states; RGB encodes two 10-bit coordinates, opacity and shadow check. |
| `shadergui/internal/infrastructure/ScreenTextCarrier.java` | Current screen carrier is the action bar, not a client GUI packet or exclusively a boss bar. Negative space keeps its backdrop width zero. |
| `shadergui/internal/application/HudBossBars.java` | Manages HUD boss bars; test these separately from fullscreen screens. |

The 26.3 template (`customizer-plugin/src/main/resources/shadergui/shaders/separate_objects.vsh`)
uses GLSL 330, separate shader objects, explicit interface locations, and namespaced
`#include` directives. It distinguishes IS_GUI and IS_SEE_THROUGH. The actual generated
shader contains a server-specific state switch; shipping a fixed replacement would lose it.

For screen glyphs, the projection and encoded Y identify the special glyphs. RGB check bits
suppress their shadow pass; UV0.y distinguishes glyph edges without gl_VertexID (GUI batching).
The vertex shader also has separate world text-display FOV correction using UV2=(240,224)
and alpha low bits=2. This is not equivalent to the fullscreen GUI path.

## Iris interception points

Paths below are relative to `common/src/main/java/net/irisshaders/iris/`.

| File | Observed behavior |
| --- | --- |
| `mixin/MixinShaderManager_Overrides.java` | Injects at RenderSystem.getCompiledPipelineNullable RETURN; may replace original FrontendRenderPipeline with ExtendedShader.override. Exits for bypass or temporarilyIgnorePass. |
| `mixin/MixinGuiRenderer.java` | Already sets ImmediateState.bypass=true around GuiRenderer.render and restores it in finally. |
| `pipeline/IrisRenderingPipeline.java` | shouldOverrideShaders returns isRenderingWorld && isMainBound. |
| `pipeline/IrisPipelines.java` | Maps TEXT, TEXT_POLYGON_OFFSET, TEXT_SEE_THROUGH and grayscale variants to world/shadow shader keys; uses render context to select text variant. |
| `pipeline/programs/ExtendedShader.java` | Creates replacement frontend pipelines and applies Iris framebuffer, uniforms and pipeline state. |
| `mixin/MixinRenderPipeline.java` | Extends vertex formats during world rendering under Iris; a vanilla-program bypass alone may leave incompatible bindings. |
| `mixin/MixinGlRenderPipeline.java` | Restores indexed blend state before binding a vanilla GL pipeline. |
| `mixin/MixinGameRenderer.java` | Invokes finalizeGameRendering at renderLevel tail. |
| `mixin/MixinMinecraft_PipelineManagement.java` | Destroys/recreates Iris pipelines on dimension changes; lifecycle must be considered. |

## Findings and hypotheses

1. World text replacement is confirmed in source, but this does not prove that the
   action-bar draw is overridden. Existing GUI bypass makes a blanket text bypass unjustified.
2. First reproduce the reported failure: inspect the effective resource, shader compile result,
   pipeline lookup and actual action-bar draw. Determine whether failure is resource selection,
   SSO compilation/linking, precompilation/cache, CPU-side clipping/batching, or draw-time state.
3. World text-display FOV correction is a separate likely incompatibility because Iris replaces
   world text shaders. Do not silently disable normal world or shadow text.
4. Preserve the active resource pack's generated code and ordinary text; do not hardcode a
   render-state table, assume all text belongs to CustomiZer, or overwrite shader-pack sources.
5. The branch contains both OpenGL and Vulkan render backends. Validate the actual active backend;
   Fabric/OpenGL is the initial proposed test scope, not a claim of Vulkan support.

## Implementation gates

- PR 2: reload-scoped detection of the effective text vertex resource. Recognize actual
  ShaderGUI symbols (`czsg_place`, `czsgTint`) and namespace/font evidence where available;
  names alone are not a trust boundary. Log resource provenance, active backend and detection
  result once per reload; absent or unreadable resources retain normal behavior. No network
  fetches or arbitrary shader execution outside Minecraft's resource loading.
- PR 3: instrument the real GUI pipeline and fix only the reproduced failure. Preserve original
  compiled pipeline and its vertex/fragment interfaces where applicable; retain existing GUI
  bypass. Separate world-display work if necessary.
- PR 4: verify target framebuffer, depth, blend, uniforms, color space and restoration; avoid
  global rendering changes. Handle world text via scoped routing or compatible transformation
  only after confirming the vertex layout and render phase.
- PR 5: config, opt-out, reload/disconnect cleanup, bounded diagnostics.
- PR 6: execute the real-client matrix below, capture logs and comparison screenshots.
- PR 7: package and release only after acceptance; retain upstream notices and license.

## Reproduction and acceptance

Use the same server, pack hash, screen, GUI scale, resolution and game settings across runs.
Record exact Iris/Sodium/Fabric versions, GPU, backend, shader-pack version and client logs.

| Case | Expected outcome |
| --- | --- |
| Vanilla + CustomiZer pack | Reference screenshot and input behavior |
| Upstream Iris, shaders off/on | Establish whether and where the failure reproduces |
| Fork, no CustomiZer pack, shaders on/off | No behavioral regression |
| Fork + pack, shaders off | Same as vanilla baseline |
| Fork + pack + Complementary / BSL | World effects and interactive ShaderGUI coexist |
| Reload pack, toggle shaders, reconnect, change dimension | No stale state or crash |
| Action bar, HUD, cursor, scroll/click, opacity, map and GUI-scale changes | Correct glyph positions, interaction and transparency |
| Chat, scoreboard, signs, name tags, normal items and shadow pass | Unchanged normal rendering |
| DISPLAY_ENTITY panels at multiple FOVs | Separate world-text acceptance; do not claim support until verified |
| Malformed/missing/foreign text shader | Safe normal Iris behavior; clear diagnostic |

Capture baseline and comparison images, compile/link errors and pipeline diagnostics. Verify
the resource pack remains accepted and normal world shadows/lighting still work. Test
coexisting layered text shaders. Plugin tests `ShaderGuiPipelineTest` and `ShaderLayeringTest`
are useful contract references, not proof of GPU compatibility.

## Scope and limitations

No Java, GLSL, build configuration or runtime behavior changes in this audit.
No Minecraft client was launched and no in-game reproduction, Gradle build or GPU test was
performed. CI can validate a build but cannot establish visual compatibility.
The exact fullscreen root cause remains open; PR 2 must gather evidence before PR 3 selects
a fix. Existing upstream CI uses Java 25 and `./gradlew build`.

Before merging, confirm that the fork's GitHub Actions build has actually run on the PR head.
An absent check is not a passing build; retain the run URL as evidence of baseline CI.
