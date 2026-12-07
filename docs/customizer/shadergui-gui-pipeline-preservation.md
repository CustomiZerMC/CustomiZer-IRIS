# ShaderGUI GUI pipeline preservation (experimental)

PR 3 protects the original GUI vertex layout when the effective resource pack contains the
ShaderGUI signature and an Iris shader pack is active. It is not a verified fix for the
reported invisibility; PR 2 client logs and an actual GPU reproduction are still missing.

## Source-based rationale

- `MixinGuiRenderer` already wraps GUI drawing in `ImmediateState.bypass`. Both
  `MixinShaderManager_Overrides` and `MixinWorldCommandEncoder` honor that bypass.
- `MixinRenderPipeline` separately consults `ImmediateState.skipExtension` before
  extending declared pipeline vertex formats during world rendering.
- `mixin/vertices/immediate/MixinRenderType` independently consults
  `ImmediateState.renderWithExtendedVertexFormat` before extending immediate formats.
- GUI extraction (`mixin/gui/MixinGui`) and GUI drawing are distinct phases. Protecting
  just shader lookup cannot guarantee matching vertex layouts if world state overlaps either.

The guard sets both format flags around these two existing GUI entry points and restores
their previous values in a finally block, including nested calls and exceptions. Upstream
GUI bypass, shader selection, world render passes and shadow/text mappings remain intact.
The generated pack shader stays in Minecraft's resource loading and compilation path.
No custom GLSL translation or copying of shader-pack code is performed.

This does not prove that the flags were incorrectly set on the affected client. If the
GUI originally uses the correct formats, the change may have no visual effect.

## A/B client test

Use the same generated pack and shader pack, game version, backend and configuration.
Compare upstream Iris, PR 2 and PR 3. To disable only the new guard, add the JVM flag
`-Dcustomizer.shadergui.preserveGuiFormats=false` and restart the game.
Search latest.log for `[CustomiZer ShaderGUI]` and `gui-scope=extract` / `gui-scope=draw`.
The logged flag values are the state before entering the guard. If renderingLevel is
false, Iris's existing format extension paths should already be inactive.

Verify action bar, HUD, cursor, GUI scaling, ordinary chat, scoreboard, menu items,
world text, shadows, shader toggling, resource reload and reconnect. Verify that
detection disappears when the effective resource pack is removed. Run Fabric/OpenGL
first; Vulkan and NeoForge remain unverified.

If the original GUI pipeline is selected and the issue persists, collect actual
shader compile/link diagnostics and inspect GPU draw inputs, atlas, clipping and
framebuffer attachment behavior before implementing more invasive changes.

World DISPLAY_ENTITY panels are not covered by this scope. WorldRenderPass requires
an IrisRenderPipeline and may override an earlier pipeline selection again; a blanket
vanilla text bypass there could crash or corrupt shader-pack rendering. Treat world
text separately in a subsequent PR.

## Tests

Unit tests exercise disabled/enabled state, nesting and exception restoration.
No client launch or GPU validation was performed for this PR. CI is the compilation
and unit-test gate; successful CI is not evidence of visual compatibility.
