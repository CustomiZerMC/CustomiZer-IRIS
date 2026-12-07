# ShaderGUI detection and diagnostics

PR 2 is observational only; it does not yet fix rendering. The existing TextureManager
reload callback inspects the effective 26.3 text vertex shader, rather than a hardcoded
server pack name or a copy of the shader. A generated function declaration, tint declaration
and call must all be present outside comments. The GUI font is independent corroborating
evidence, not a required condition. This is a heuristic, not a security or ownership check.

Search latest.log for `[CustomiZer ShaderGUI]`. Resource reloads report detection, GUI font
presence, effective shader source pack ID and graphics backend. Missing/unreadable/oversized
resources clear detection and leave normal rendering intact. Inspection is limited to 2 MiB.
When detected, text-like pipeline locations log original, missing, unmapped-original or the
selected Iris key, together with the existing bypass/ignore flags and shader-pack state.
At most 64 distinct pipeline events per reload are logged. Location matching is heuristic;
these are pipeline lookup observations, not proof of a draw, successful shader compilation,
or individual glyph identity. Reloads reset observations. Pack removal is reflected on the
next resource reload; there is no server-specific persistent state.

## Reproduce

1. On Fabric 26.3, join the same server with the generated CustomiZer pack and shaders off.
2. Open the world-map ShaderGUI and HUD; save screenshot and log.
3. Enable an Iris shader pack; repeat. Capture the effective resource line and pipeline
   observations, plus any Minecraft shader compilation errors.
4. Reload resources, switch packs, disconnect/reconnect and repeat without CustomiZer.
5. Compare ordinary text and world effects. If GUI pipeline is original but broken, investigate
   resource compilation/cache or GUI vertex extraction rather than adding a second bypass.

Tests cover signature and pipeline-name heuristics. Gradle CI and real-client testing are
separate gates. The 26.3 resource-reload integration and actual pipeline names need runtime
verification. No claim of compatibility is made by this diagnostic implementation.
