package net.irisshaders.iris.compat.customizer;

import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.renderpearl.api.commands.RenderPassDescriptor;
import net.irisshaders.iris.opengl.GlPipelineState;
import net.minecraft.client.Minecraft;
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
	private static final String ENABLE_OVERRIDE = System.getProperty("customizer.shadergui.enabled");
	private static final String FORMAT_OVERRIDE = System.getProperty("customizer.shadergui.preserveGuiFormats");
	private static final String COMPOSITION_OVERRIDE = System.getProperty("customizer.shadergui.protectComposition");
	private static final String DIAGNOSTICS_OVERRIDE = System.getProperty("customizer.shadergui.diagnostics");
	private static ShaderGuiSettings cachedFileSettings;
	private static ShaderGuiSettings cachedEffectiveSettings;
	private static final ThreadLocal<GuiFrameOrder> frameOrder = ThreadLocal.withInitial(GuiFrameOrder::new);
	private static final Set<String> seen = new HashSet<>();
	private static volatile boolean detected;

	private ShaderGuiDiagnostics() {
	}

	private static synchronized ShaderGuiSettings settings() {
		var config = Iris.getIrisConfig();
		var file = config == null ? ShaderGuiSettings.DEFAULT : config.getShaderGuiSettings();
		if (file != cachedFileSettings) {
			cachedFileSettings = file;
			cachedEffectiveSettings = file.withOverrides(ENABLE_OVERRIDE, FORMAT_OVERRIDE, COMPOSITION_OVERRIDE, DIAGNOSTICS_OVERRIDE);
			seen.clear();
		}
		return cachedEffectiveSettings;
	}

	/** Observations are connection-scoped; detection follows the actual resource stack. */
	public static synchronized void clearObservations() {
		seen.clear();
		frameOrder.remove();
	}

	public static synchronized void shutdown() {
		detected = false;
		clearObservations();
	}

	public static synchronized void reload(ResourceManager resources) {
		detected = false;
		clearObservations();
		var options = settings();
		try {
			var resource = resources.getResource(TEXT_SHADER);
			if (resource.isEmpty()) {
				if (options.diagnostics()) Iris.logger.info("[CustomiZer ShaderGUI] effective text shader missing");
				return;
			}
			var shader = resource.get();
			byte[] bytes;
			try (var stream = shader.open()) {
				bytes = stream.readNBytes(MAX_SHADER_BYTES + 1);
			}
			if (bytes.length > MAX_SHADER_BYTES) {
				if (options.diagnostics()) Iris.logger.warn("[CustomiZer ShaderGUI] text shader exceeds diagnostic size limit");
				return;
			}
			boolean signature = ShaderGuiSignature.matches(new String(bytes, StandardCharsets.UTF_8));
			boolean font = resources.getResource(GUI_FONT).isPresent();
			detected = signature;
			if (options.diagnostics()) Iris.logger.info("[CustomiZer ShaderGUI] detected={}, guiFont={}, source={}, backend={}, enabled={}, preserveFormats={}, protectComposition={}",
				signature, font, shader.sourcePackId(), GraphicsBackend.isOpenGL() ? "OpenGL" :
					GraphicsBackend.isVulkan() ? "Vulkan" : "unknown", options.enabled(), options.preserveGuiFormats(), options.protectComposition());
		} catch (IOException | RuntimeException e) {
			if (options.diagnostics()) Iris.logger.warn("[CustomiZer ShaderGUI] resource inspection failed; rendering unchanged", e);
		}
	}

	public static void beginFrame() {
		frameOrder.get().begin();
	}

	public static void worldFinalized() {
		frameOrder.get().worldFinalized();
	}

	public static void colorFinalized() {
		frameOrder.get().colorFinalized();
	}

	/** Preserve the vanilla pass route throughout the marked GUI phase. */
	public static void withGuiComposition(String phase, Runnable operation) {
		var options = settings();
		if (!options.shouldActivate(detected, Iris.isPackInUseQuick())) {
			operation.run();
			return;
		}
		boolean drawing = phase.equals("draw");
		if (drawing && options.diagnostics()) {
			record("composition-order=" + frameOrder.get().description() + " protect=" + options.protectComposition());
		}
		if (!options.protectComposition() && !options.diagnostics()) {
			operation.run();
			return;
		}
		GuiCompositionScope.run(options.protectComposition(), () -> {
			// Use the upstream tracked reset, never a raw GL call or a Vulkan operation.
			// The vanilla pipeline still owns the actual blend function and depth state.
			if (drawing && options.protectComposition() && GraphicsBackend.isOpenGL()) {
				GlPipelineState.beforeVanillaPipeline();
			}
			operation.run();
		});
	}

	public static void guiPass(RenderPassDescriptor descriptor, String route) {
		if (!GuiCompositionScope.isActive() || !settings().diagnostics()) {
			return;
		}
		var main = Minecraft.getInstance().gameRenderer.mainRenderTarget();
		// A pass may hold several subpasses; the first one names the target the GUI draws to.
		var subpass = descriptor.layout().subpasses().isEmpty() ? null : descriptor.layout().subpass(0);
		int colors = subpass == null ? 0 : subpass.colorAttachments().size();
		int color = colors == 0 ? -1 : subpass.colorAttachments().getByte(0);
		boolean mainColor = color >= 0 && descriptor.attachments().get(color).textureView().texture() == main.getColorTexture();
		record("gui-pass=" + route + " mainColor=" + mainColor + " colors=" + colors
			+ " depth=" + (subpass != null && subpass.depthStencilAttachment() >= 0) + " subpasses=" + descriptor.layout().subpasses().size()
			+ " bypass=" + ImmediateState.bypass);
	}

	/** Only enable the scoped format guard while ShaderGUI and Iris shaders are active. */
	public static boolean preserveGuiFormats(String phase) {
		var options = settings();
		if (!options.shouldActivate(detected, Iris.isPackInUseQuick())) {
			return false;
		}
		if (options.diagnostics()) record("gui-scope=" + phase + " preserveFormats=" + options.preserveGuiFormats() +
			" renderingLevel=" + ImmediateState.isRenderingLevel +
			" skipExtension=" + ImmediateState.skipExtension.get() +
			" extendImmediate=" + ImmediateState.renderWithExtendedVertexFormat);
		return options.preserveGuiFormats();
	}

	public static void pipeline(RenderPipeline source, String decision, boolean bypass, boolean ignorePass) {
		if (!detected || !settings().diagnostics() || !ShaderGuiSignature.isTextPipeline(source.getLocation().getPath())) {
			return;
		}
		record(source.getLocation().toString() + " decision=" + decision +
			" bypass=" + bypass + " ignorePass=" + ignorePass + " shaders=" + Iris.isPackInUseQuick());
	}

	private static synchronized void record(String event) {
		var options = settings();
		if (detected && options.diagnostics() && seen.size() < options.maxDiagnosticEvents() && seen.add(event)) {
			Iris.logger.info("[CustomiZer ShaderGUI] {}", event);
		}
	}
}
