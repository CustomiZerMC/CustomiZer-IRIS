package net.irisshaders.iris.compat.customizer;

import io.github.douira.glsl_transformer.ast.node.TranslationUnit;
import io.github.douira.glsl_transformer.ast.query.Root;
import io.github.douira.glsl_transformer.ast.transform.ASTInjectionPoint;
import io.github.douira.glsl_transformer.ast.transform.ASTParser;

/**
 * Runs the CustomiZer mesh armor protocol (v1) inside shader-pack entity vertex shaders.
 *
 * CustomiZer encodes 3D armor geometry in the armor texture and decodes it in the resource
 * pack's core entity shader. A shader pack replaces that shader, so the vanilla armor cubes
 * were drawn with the mesh atlas instead. This decodes the same mesh before the pack's main
 * runs: the pack then reads the decoded position, normal and UV through its usual inputs,
 * keeping its own lighting, shadows and material handling.
 *
 * Mirrors customizer/mesh.glsl in the CustomiZer plugin; keep both in sync. Textures without
 * the CZM header (every non-CustomiZer entity) leave all inputs untouched.
 */
public final class ArmorMeshTransformer {
	private static volatile boolean supported;
	private static volatile java.util.function.BooleanSupplier deviceProbe;
	private static volatile Boolean deviceSupported;

	private ArmorMeshTransformer() {
	}

	/** Set once on the render thread; decoding needs vertex-stage subgroup votes. */
	public static void setSupported(boolean value) {
		supported = value;
	}

	/**
	 * For backends whose device exists only after renderer init (Vulkan): probed once, on first use.
	 */
	public static void setDeviceProbe(java.util.function.BooleanSupplier probe) {
		deviceProbe = probe;
		deviceSupported = null;
	}

	public static boolean isSupported() {
		if (supported) {
			return true;
		}
		var probe = deviceProbe;
		if (probe == null) {
			// Vulkan skips initRenderer's OpenGL setup: ask the device on first use.
			probe = net.irisshaders.iris.gl.IrisRenderSystem::probeArmorMeshVulkan;
			deviceProbe = probe;
		}
		Boolean result = deviceSupported;
		if (result == null) {
			result = probe.getAsBoolean();
			deviceSupported = result;
		}
		return result;
	}

	/** Entity vertex programs that draw textured, lit model parts: armor and everything sharing its format. */
	public static boolean applies(boolean supported, boolean vertex, boolean clouds, boolean overlay, boolean tex,
								  boolean normal, boolean text, boolean lines, boolean glint) {
		return supported && vertex && !clouds && overlay && tex && normal && !text && !lines && !glint;
	}

	/**
	 * Call last in the vertex branch, after the pack's inputs are mapped to iris_Position,
	 * iris_Normal, iris_UV0 and iris_Color. Only references are redirected; the attribute
	 * declarations stay, and the injected decoder reads them directly.
	 */
	public static void inject(ASTParser t, TranslationUnit tree, Root root) {
		boolean color = root.identifierIndex.has("iris_Color");
		root.replaceReferenceExpressions(t, "iris_Position", "iris_czPosition");
		root.replaceReferenceExpressions(t, "iris_Normal", "iris_czNormal");
		root.replaceReferenceExpressions(t, "iris_UV0", "iris_czUV0");
		if (color) {
			root.replaceReferenceExpressions(t, "iris_Color", "iris_czColor");
		}

		tree.parseAndInjectNode(t, ASTInjectionPoint.BEFORE_ALL, "#extension GL_KHR_shader_subgroup_basic : require\n");
		tree.parseAndInjectNode(t, ASTInjectionPoint.BEFORE_ALL, "#extension GL_KHR_shader_subgroup_vote : require\n");
		if (!root.identifierIndex.has("gtexture")) {
			tree.parseAndInjectNode(t, ASTInjectionPoint.BEFORE_DECLARATIONS, "uniform sampler2D gtexture;");
		}
		tree.parseAndInjectNodes(t, ASTInjectionPoint.BEFORE_DECLARATIONS,
			"vec3 iris_czPosition;", "vec3 iris_czNormal;", "vec2 iris_czUV0;");
		if (color) {
			tree.parseAndInjectNode(t, ASTInjectionPoint.BEFORE_DECLARATIONS, "vec4 iris_czColor;");
		}
		tree.parseAndInjectNodes(t, ASTInjectionPoint.BEFORE_FUNCTIONS, SCALAR, VOTE_BITS, GATHER, MESH, entry(color));
		tree.prependMainFunctionBody(t, "iris_czMeshMain();");
	}

	static String entry(boolean color) {
		return "void iris_czMeshMain() {"
			+ "iris_czPosition = iris_Position;"
			+ "iris_czNormal = iris_Normal;"
			+ "iris_czUV0 = iris_UV0;"
			+ "bool mesh = iris_czMesh(iris_czPosition, iris_czNormal, iris_czUV0);"
			// The resource pack's shader also ignores vertex tint for mesh armor.
			+ (color ? "iris_czColor = mesh ? vec4(1.0) : iris_Color;" : "")
			+ "}";
	}

	static final String SCALAR = """
		float iris_czScalar(int address) {
		    ivec3 bytes = ivec3(round(texelFetch(gtexture, ivec2(address % 64, address / 64), 0).rgb * 255.0));
		    return float(bytes.r * 65536 + bytes.g * 256 + bytes.b - 8388608) / 4096.0;
		}
		""";

	// Minecraft 26.3 cannot compile vertex-stage quad broadcasts; votes are safe. Inside a branch
	// taken by one quad only, subgroupAny() is a vote among its four vertices, so a value crosses
	// lanes one bit per vote. Mirrors modern/26_3/mesh.glsl in the CustomiZer plugin.
	static final String VOTE_BITS = """
		uint iris_czVoteBits(uint value, uint source, int count) {
		    uint result = 0u;
		    for (int b = 0; b < count; b++) {
		        if (subgroupAny(gl_SubgroupInvocationID == source && ((value >> uint(b)) & 1u) != 0u)) result |= 1u << uint(b);
		    }
		    return result;
		}
		""";

	// Carrier UVs are whole texels of the 64x32 vanilla layout: 7 bits per axis.
	static final String GATHER = """
		void iris_czGather(vec3 position, vec2 uv, out vec3 P[4], out vec2 T[4]) {
		    uint quad = gl_SubgroupInvocationID >> 2u;
		    uvec3 bits = floatBitsToUint(position);
		    uint texel = (uint(round(uv.x * 64.0)) & 127u) | ((uint(round(uv.y * 32.0)) & 127u) << 7u);
		    for (uint q = 0u; q < gl_SubgroupSize / 4u; q++) {
		        if (quad != q) continue;
		        for (uint k = 0u; k < 4u; k++) {
		            uint source = (q << 2u) | k;
		            P[k] = uintBitsToFloat(uvec3(iris_czVoteBits(bits.x, source, 32), iris_czVoteBits(bits.y, source, 32), iris_czVoteBits(bits.z, source, 32)));
		            uint t = iris_czVoteBits(texel, source, 14);
		            T[k] = vec2(float(t & 127u) / 64.0, float(t >> 7u) / 32.0);
		        }
		    }
		}
		""";

	// Geometry is baked in bone-local pixels; the posed cube frame is recovered from the four
	// carrier vertices of each face, so animation and entity scale still come from the client.
	static final String MESH = """
		bool iris_czMesh(inout vec3 position, inout vec3 normal, inout vec2 uv) {
		    if (textureSize(gtexture, 0) != ivec2(64)) return false;
		    if (ivec4(round(texelFetch(gtexture, ivec2(0), 0) * 255.0)) != ivec4(67, 90, 77, 255)) return false;
		    ivec4 header = ivec4(round(texelFetch(gtexture, ivec2(1, 0), 0) * 255.0));
		    if (header.r != 1) return false;
		    vec3 czP[4];
		    vec2 czT[4];
		    iris_czGather(position, uv, czP, czT);
		    vec3 p0 = czP[0];
		    vec3 p1 = czP[1];
		    vec3 p2 = czP[2];
		    vec3 p3 = czP[3];
		    vec2 t0 = czT[0] * vec2(64, 32);
		    vec2 t1 = czT[1] * vec2(64, 32);
		    vec2 t2 = czT[2] * vec2(64, 32);
		    vec2 t3 = czT[3] * vec2(64, 32);
		    vec2 mid = (t0 + t2) * 0.5;
		    // Quads are submitted four vertices at a time: the corner is the lane within the quad.
		    int corner = int(gl_SubgroupInvocationID & 3u);
		    int family = mid.y < 16.0 ? 3 : (mid.x >= 40.0 ? 1 : (mid.x >= 16.0 ? 0 : 2));
		    float width = (family == 0 || family == 3) ? 8.0 : 4.0;
		    float height = family == 3 ? 8.0 : 12.0;
		    float depth = family == 3 ? 8.0 : 4.0;
		    // The face follows from where the quad sits in its cube's box-UV island.
		    vec2 origin = family == 3 ? vec2(mid.x >= 32.0 ? 32.0 : 0.0, 0.0)
		        : (family == 0 ? vec2(16.0, 16.0) : (family == 1 ? vec2(40.0, 16.0) : vec2(0.0, 16.0)));
		    vec2 local = mid - origin;
		    int face = local.y < depth ? (local.x < depth + width ? 0 : 1)
		        : (local.x < depth ? 2 : (local.x < depth + width ? 3 : (local.x < 2.0 * depth + width ? 4 : 5)));
		    vec2 a = t1 - t0;
		    vec2 b = t3 - t0;
		    float determinant = a.x * b.y - a.y * b.x;
		    if (abs(determinant) < 0.001) { position = vec3(0, 0, 1e10); return true; }
		    vec3 du = ((p1 - p0) * b.y - (p3 - p0) * a.y) / determinant;
		    vec3 dv = ((p3 - p0) * a.x - (p1 - p0) * b.x) / determinant;
		    vec3 u = normalize(du);
		    vec3 v = normalize(dv);
		    vec3 n = normalize(normal);
		    float parity = dot(cross(u, v), n);
		    if (iris_ProjMat[2][3] == 0.0) parity = -parity;
		    bool mirrored = face == 1 ? parity < 0.0 : parity > 0.0;
		    float signX = mirrored ? -1.0 : 1.0;
		    vec3 x;
		    vec3 y;
		    vec3 z;
		    if (face < 2) { x = u * signX; y = face == 0 ? -n : n; z = -v; }
		    else if (face == 2) { x = -n * signX; y = v; z = -u; }
		    else if (face == 3) { x = u * signX; y = v; z = -n; }
		    else if (face == 4) { x = n * signX; y = v; z = u; }
		    else { x = -u * signX; y = v; z = n; }
		    mat3 bone = mat3(x, y, z);
		    float inflation = header.b == 1 ? 0.5 : 1.0;
		    if (family == 2) inflation -= 0.1;
		    float uPixels = (face < 2 || face == 3 || face == 5) ? width : depth;
		    float scale = length(du) * uPixels * 16.0 / (uPixels + 2.0 * inflation);
		    float centerX = family == 1 ? (mirrored ? 1.0 : -1.0) : 0.0;
		    float centerY = family == 1 ? 4.0 : (family == 3 ? -4.0 : 6.0);
		    vec3 anchor = vec3(centerX, centerY, 0);
		    if (face == 0) anchor.y -= height * 0.5 + inflation;
		    if (face == 1) anchor.y += height * 0.5 + inflation;
		    if (face == 2) anchor.x -= signX * (width * 0.5 + inflation);
		    if (face == 3) anchor.z -= depth * 0.5 + inflation;
		    if (face == 4) anchor.x += signX * (width * 0.5 + inflation);
		    if (face == 5) anchor.z += depth * 0.5 + inflation;
		    vec3 pivot = (p0 + p2) * 0.5 - bone * anchor * (scale / 16.0);
		    int part = family == 3 ? 5 : (family == 0 ? 0 : (family == 1 ? (mirrored ? 2 : 1) : (mirrored ? 4 : 3)));
		    int address = 64 + (part * 24 + face * 4) * 5;
		    if (texelFetch(gtexture, ivec2(address % 64, address / 64), 0).a < 0.5) {
		        position = vec3(0, 0, 1e10); return true;
		    }
		    vec3 q0 = vec3(iris_czScalar(address), iris_czScalar(address + 1), iris_czScalar(address + 2));
		    vec3 q1 = vec3(iris_czScalar(address + 5), iris_czScalar(address + 6), iris_czScalar(address + 7));
		    vec3 q3 = vec3(iris_czScalar(address + 15), iris_czScalar(address + 16), iris_czScalar(address + 17));
		    address += corner * 5;
		    vec3 q = vec3(iris_czScalar(address), iris_czScalar(address + 1), iris_czScalar(address + 2));
		    position = pivot + bone * q * (scale / 16.0);
		    normal = normalize(bone * cross(q1 - q0, q3 - q0));
		    uv = (vec2(iris_czScalar(address + 3), iris_czScalar(address + 4)) + vec2(0, 32)) / 64.0;
		    return true;
		}
		""";
}
