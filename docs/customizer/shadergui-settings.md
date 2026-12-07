# CustomiZer ShaderGUI settings (PR 5)

Settings live in the existing Minecraft profile's `config/iris.properties`. Existing
profiles without these keys use defaults. They are read on Iris initialization and on its
normal shader reload, and included when Iris next saves its configuration. Restarting the
game after editing is the simplest reliable way to apply changes.

```properties
customizerShaderGuiEnabled=true
customizerShaderGuiPreserveFormats=true
customizerShaderGuiProtectComposition=true
customizerShaderGuiDiagnostics=true
customizerShaderGuiMaxDiagnosticEvents=64
```

- Enabled is the master switch for the fork's rendering protections, not an Iris shader
  pack switch. Automatic activation requires the effective generated ShaderGUI shader
  signature and an active Iris shader pack.
- PreserveFormats and ProtectComposition independently control the experimental PR 3
  and PR 4 changes.
- Diagnostics can be turned off independently, including while rendering protection is
  disabled. Detection still inspects the active resource stack; no custom shader is injected.
- MaxDiagnosticEvents caps distinct detailed observations per observation window (0–256,
  default 64). Zero suppresses detailed observations but not reload status messages.
- Malformed boolean and numeric properties use defaults; out-of-range integers are clamped.

## JVM A/B overrides

The following JVM system properties override valid boolean file settings for that process
only; they are not saved:

```text
-Dcustomizer.shadergui.enabled=false
-Dcustomizer.shadergui.preserveGuiFormats=false
-Dcustomizer.shadergui.protectComposition=false
-Dcustomizer.shadergui.diagnostics=false
```

Invalid overrides retain the file setting. Upstream Iris GUI bypass remains enabled as
before, even when the master switch is off.

## Lifecycle

Effective settings are recalculated when Iris loads a new settings snapshot. The resource
reload hook resets detection and observation history; disconnect clears observation history
but deliberately retains detection of the currently loaded resource stack until a resource
reload occurs. This avoids dropping support for local packs that survive disconnect.
Shutdown clears detection and current-thread frame observations. Shader activation always
checks the current Iris shader state.

The status log shows detected signature, GUI font presence, resource provenance, graphics
backend, and effective protection settings on resource reload. The same bounded pipeline
and composition observations from prior PRs remain available.

## Validation

Five unit tests cover defaults, serialization, invalid values and bounds, process override
precedence and activation. CI must pass before merge. No in-game testing, client logs or
shader-pack compatibility evidence was available for PR 5. Settings are file-based;
no new Iris options-screen controls have been added. World DISPLAY_ENTITY remains outside
the implemented fullscreen GUI scope.
