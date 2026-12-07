# ShaderGUI compositing compatibility (PR 4)

The scope complements PR 3's vertex-format guard and retains the original resource-pack
shader. It is experimental pending a real client reproduction.

## Framebuffer routing

Iris already honors ImmediateState.bypass in both MixinWorldCommandEncoder and
MixinShaderManager_Overrides. GuiRenderer.render already uses this bypass. PR 4
also scopes bypass around HUD extraction when the generated ShaderGUI shader is
detected and Iris shaders are active. This protects GUI-related pass creation during
that phase without replacing attachments, binding a different target, or modifying
world and shadow shader maps. Previous state is restored on exceptions and nested calls.
The existing upstream draw bypass remains intact even when the new guard is disabled.

## Transparency

GlPipelineState tracks whether Iris changed indexed blend functions; the existing vanilla
GL pipeline bind calls beforeVanillaPipeline to reset that state. PR 4 additionally
calls that same tracked reset at the protected GUI draw boundary, on OpenGL only.
It does not force the GUI alpha function, depth test, color mask, viewport or blend enable.
The vanilla GUI pipeline owns those states. This is defensive state normalization, not
evidence that indexed blend leakage caused the reported issue. Vulkan receives no GL call.

## Rendering order

The upstream Iris pipeline performs composite/final rendering in finalizeLevelRendering
and color-space conversion in finalizeGameRendering. Do not run these twice, move them
into the GUI pass or draw ShaderGUI into the world gbuffer. Observe the completion of both
existing calls and reset observations at GameRenderer.render entry. Log the order at
GUI draw entry. world-not-observed can be normal for menus without a rendered level;
color completion can be a no-op in sRGB. These observations are CPU-side, not GPU fences.

## Diagnostics and A/B validation

Search latest.log for [CustomiZer ShaderGUI] composition-order and gui-pass.
The latter reports route, whether the first attachment is Minecraft's main color texture,
attachment count, presence of depth and bypass state. Vanilla offscreen targets are
legitimate. The existing per-reload diagnostic cap applies.

Restart with -Dcustomizer.shadergui.protectComposition=false to disable PR 4's
additional bypass and blend reset while retaining observations and the upstream bypass.
PR 3's preserveGuiFormats property is independent.

Compare identical shader packs and resource packs with both guards enabled/disabled.
Check action bar, HUD, translucent glyphs and shadow suppression, world lighting,
ordinary text, GUI scale, resize, dimension changes, resource reload and shader toggles.
Use GPU captures if possible to verify actual target, blend function, uniforms, depth
and draw order. Do not claim compatibility based on CI alone.

World DISPLAY_ENTITY remains separate: WorldRenderPass requires IrisRenderPipeline and
cannot accept a blanket vanilla bypass. This PR does not change it.

## Tests

Four composition-scope tests and two order-tracking tests cover CPU-side restoration
and lifecycle. No client/GPU run or verified reproduction was available when authored.
