package net.irisshaders.iris.compat.customizer;

import io.github.douira.glsl_transformer.ast.node.TranslationUnit;
import io.github.douira.glsl_transformer.ast.print.ASTPrinter;
import io.github.douira.glsl_transformer.ast.print.PrintType;
import io.github.douira.glsl_transformer.ast.query.RootSupplier;
import io.github.douira.glsl_transformer.ast.transform.ASTParser;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ArmorMeshTransformerTest {
	// The shape VanillaTransformer leaves behind for an entity vertex shader.
	private static final String ENTITY = """
		#version 330 core
		layout(std140) uniform iris_Projection { mat4 iris_ProjMat; };
		in vec3 iris_Position;
		in vec3 iris_Normal;
		in vec2 iris_UV0;
		in vec4 iris_Color;
		out vec2 texcoord;
		out vec4 tint;
		out vec3 normal;
		void main() {
		    texcoord = vec4(iris_UV0, 0.0, 1.0).xy;
		    tint = iris_Color;
		    normal = iris_Normal;
		    gl_Position = iris_ProjMat * vec4(iris_Position, 1.0);
		}
		""";

	private static String transform(String source) {
		ASTParser parser = new ASTParser();
		// Same index strategy as TransformPatcher, so identifier lookups behave identically.
		TranslationUnit tree = parser.parseTranslationUnit(RootSupplier.PREFIX_UNORDERED_ED_EXACT, source);
		ArmorMeshTransformer.inject(parser, tree, tree.getRoot());
		return ASTPrinter.print(PrintType.INDENTED, tree);
	}

	@Test
	void packReadsDecodedInputsWhileDecoderReadsAttributes() {
		String out = transform(ENTITY);
		String main = out.substring(out.indexOf("void main()"));
		assertTrue(main.contains("iris_czMeshMain();"), out);
		assertTrue(main.contains("iris_czPosition") && main.contains("iris_czUV0") && main.contains("iris_czNormal")
			&& main.contains("iris_czColor"), out);
		assertFalse(main.contains("iris_Position") || main.contains("iris_UV0") || main.contains("iris_Normal")
			|| main.contains("iris_Color"), out);
		assertTrue(out.contains("in vec3 iris_Position;") && out.contains("in vec2 iris_UV0;"), out);
		String entry = out.substring(out.indexOf("void iris_czMeshMain()"), out.indexOf("void main()"));
		assertTrue(entry.contains("iris_czPosition = iris_Position;") && entry.contains("iris_czColor = mesh ? vec4(1.0f) : iris_Color;"), out);
	}

	@Test
	void declaresExtensionsAndAlbedoSamplerOnce() {
		String out = transform(ENTITY);
		assertTrue(out.contains("#extension GL_KHR_shader_subgroup_basic: require"), out);
		assertTrue(out.contains("#extension GL_KHR_shader_subgroup_vote: require"), out);
		// Minecraft 26.3 cannot compile these in the vertex stage.
		assertFalse(out.contains("GL_KHR_shader_subgroup_quad") || out.contains("GL_ARB_shader_draw_parameters"), out);
		assertEquals(1, out.split("uniform sampler2D gtexture", -1).length - 1, out);
		String declared = transform(ENTITY.replace("out vec2 texcoord;", "uniform sampler2D gtexture;\nout vec2 texcoord;"));
		assertEquals(1, declared.split("uniform sampler2D gtexture", -1).length - 1, declared);
		assertTrue(out.indexOf("float iris_czScalar") < out.indexOf("uint iris_czVoteBits")
			&& out.indexOf("uint iris_czVoteBits") < out.indexOf("void iris_czGather")
			&& out.indexOf("void iris_czGather") < out.indexOf("bool iris_czMesh")
			&& out.indexOf("bool iris_czMesh") < out.indexOf("void iris_czMeshMain"), out);
	}

	@Test
	void colorlessFormatsSkipTint() {
		String out = transform(ENTITY.replace("in vec4 iris_Color;\n", "").replace("tint = iris_Color;", "tint = vec4(1.0);"));
		assertFalse(out.contains("iris_czColor"), out);
	}

	@Test
	void onlyTexturedLitEntityVertexPrograms() {
		assertTrue(ArmorMeshTransformer.applies(true, true, false, true, true, true, false, false, false));
		assertFalse(ArmorMeshTransformer.applies(false, true, false, true, true, true, false, false, false));
		assertFalse(ArmorMeshTransformer.applies(true, false, false, true, true, true, false, false, false));
		assertFalse(ArmorMeshTransformer.applies(true, true, true, true, true, true, false, false, false));
		assertFalse(ArmorMeshTransformer.applies(true, true, false, false, true, true, false, false, false));
		assertFalse(ArmorMeshTransformer.applies(true, true, false, true, false, true, false, false, false));
		assertFalse(ArmorMeshTransformer.applies(true, true, false, true, true, false, false, false, false));
		assertFalse(ArmorMeshTransformer.applies(true, true, false, true, true, true, true, false, false));
		assertFalse(ArmorMeshTransformer.applies(true, true, false, true, true, true, false, true, false));
		assertFalse(ArmorMeshTransformer.applies(true, true, false, true, true, true, false, false, true));
	}

	@Test
	void deviceProbeRunsOnceAndIsCached() {
		int[] calls = {0};
		ArmorMeshTransformer.setSupported(false);
		ArmorMeshTransformer.setDeviceProbe(() -> ++calls[0] > 0);
		try {
			assertTrue(ArmorMeshTransformer.isSupported());
			assertTrue(ArmorMeshTransformer.isSupported());
			assertEquals(1, calls[0]);
			ArmorMeshTransformer.setDeviceProbe(() -> false);
			assertFalse(ArmorMeshTransformer.isSupported());
		} finally {
			ArmorMeshTransformer.setDeviceProbe(() -> false);
		}
	}

	@Test
	void carrierVerticesTravelByVotesOnly() {
		String out = transform(ENTITY);
		String mesh = out.substring(out.indexOf("bool iris_czMesh"), out.indexOf("void iris_czMeshMain"));
		assertTrue(mesh.contains("iris_czGather(position, uv, czP, czT)"), mesh);
		assertTrue(out.contains("subgroupAny(gl_SubgroupInvocationID == source"), out);
		// Corner from the lane, face from the box-UV island: no vertex ids that 26.3 rejects.
		assertTrue(mesh.contains("gl_SubgroupInvocationID & 3u"), mesh);
		assertFalse(out.contains("subgroupQuadBroadcast") || out.contains("gl_BaseVertexARB")
			|| out.contains("gl_VertexID"), out);
	}
}
