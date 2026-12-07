package net.irisshaders.iris.compat.customizer;

import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import net.irisshaders.iris.Iris;
import net.irisshaders.iris.pipeline.GraphicsBackend;
import net.irisshaders.iris.vertices.ImmediateState;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.ResourceManager;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.Set;

/** Reload-scoped detection and diagnostics; GUI format protection is selected explicitly. */
public final class ShaderGuiDiagnostics {
	private static final Identifier TEXT_SHADER = Identifier.withDefaultNamespace("shaders/core/text.vsh");
	private static final Identifier GUI_FONT = Identifier.fromNamespaceAndPath("customizer_sg", "font/gui.json");
	private static final int MAX_SHADER_BYTES = 2 * 1024 * 1024;
	private static final int MAX_EVENTS = 64;
	private static final boolean PRESERVE_GUI_FORMATS = Boolean.parseBoolean(System.getProperty("customizer.shadergui.preserveGuiFormats", "true"));
	private static final Set<String> seen = new HashSet<>();
	private static volatile boolean detected;

	private ShaderGuiDiagnostics() {
	}

	public static synchronized void reload(ResourceManager resources) {
		detected = false;
		seen.clear();
		try {
			var resource = resources.getResource(TEXT_SHADER);
			if (resource.isEmpty()) {
				Iris.logger.info("[CustomiZer ShaderGUI] effective text shader missing");
				return;
			}
			var shader = resource.get();
			byte[] bytes;
			try (var stream = shader.open()) {
				bytes = stream.readNBytes(MAX_SHADER_BYTES + 1);
			}
			if (bytes.length > MAX_SHADER_BYTES) {
				Iris.logger.warn("[CustomiZer ShaderGUI] text shader exceeds diagnostic size limit");
				return;
			}
			boolean signature = ShaderGuiSignature.matches(new String(bytes, StandardCharsets.UTF_8));
			boolean font = resources.getResource(GUI_FONT).isPresent();
			detected = signature;
			Iris.logger.info("[CustomiZer ShaderGUI] detected={}, guiFont={}, source={}, backend={}",
				signature, font, shader.sourcePackId(), GraphicsBackend.isOpenGL() ? "OpenGL" :
					GraphicsBackend.isVulkan() ? "Vulkan" : "unknown");
		} catch (IOException | RuntimeException e) {
			Iris.logger.warn("[CustomiZer ShaderGUI] resource inspection failed; rendering unchanged", e);
		}
	}

	/** Only enable the scoped format guard while ShaderGUI and Iris shaders are active. */
	public static boolean preserveGuiFormats(String phase) {
		if (!detected || !Iris.isPackInUseQuick()) {
			return false;
		}
		record("gui-scope=" + phase + " preserveFormats=" + PRESERVE_GUI_FORMATS +
			" renderingLevel=" + ImmediateState.isRenderingLevel +
			" skipExtension=" + ImmediateState.skipExtension.get() +
			" extendImmediate=" + ImmediateState.renderWithExtendedVertexFormat);
		return PRESERVE_GUI_FORMATS;
	}

	public static void pipeline(RenderPipeline source, String decision, boolean bypass, boolean ignorePass) {
		if (!detected || !ShaderGuiSignature.isTextPipeline(source.getLocation().getPath())) {
			return;
		}
		record(source.getLocation().toString() + " decision=" + decision +
			" bypass=" + bypass + " ignorePass=" + ignorePass + " shaders=" + Iris.isPackInUseQuick());
	}

	private static synchronized void record(String event) {
		if (detected && seen.size() < MAX_EVENTS && seen.add(event)) {
			Iris.logger.info("[CustomiZer ShaderGUI] {}", event);
		}
	}
}
