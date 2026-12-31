package net.kztmc.mc.cinema.ui.panel.world;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.platform.Window;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.pipeline.BindGroupLayout;
import com.mojang.renderpearl.api.pipeline.ColorTargetState;
import com.mojang.renderpearl.api.pipeline.CompareOp;
import com.mojang.renderpearl.api.pipeline.DepthStencilState;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import com.mojang.renderpearl.api.pipeline.ShaderType;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import com.mojang.renderpearl.api.vertex.VertexFormat;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.Set;
import java.util.function.Consumer;
import net.kztmc.mc.cinema.Cinema;
import net.kztmc.mc.cinema.Dev;
import net.kztmc.mc.cinema.compat.ShaderControl;
import net.kztmc.mc.cinema.compat.VariantKey;
import net.kztmc.mc.cinema.ui.panel.CameraPreview;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.ShaderDefines;
import net.minecraft.resources.Identifier;
import org.joml.Vector4f;

/**
 * Draws the terrain and entities again into another target, with the direction of each face as color (direction * 0.5 + 0.5).
 * Alpha stays 0 where nothing was drawn.
 * It repeats the vanilla executeSolid while NormalPipelineMixin returns pipelines that output normals:
 * Sodium terrain: cinema:normal/sodium_terrain
 * vanilla terrain (core/terrain): cinema:normal/terrain
 * entities (core/entity with normals): cinema:normal/entity
 * anything else, such as shadows and particles: writes nothing
 * Only drawn while it is needed (FaceOverlay#wantsNormals).
 */
public final class NormalBuffer {
    private NormalBuffer() {}

    /** True while drawing the normals */
    public static boolean drawing;

    private static boolean ready;
    private static boolean failed;
    private static boolean packFailed;   // Failed with a shader pack. Works again without the pack

    private static boolean off() {
        return failed || (packFailed && ShaderControl.inUse());
    }

    /** Only the translucent part with improved transparency failed. The opaque part is still used */
    public static boolean oitFailed;
    private static TextureTarget target;   // The target of the last begin
    // By size, so switching between the main screen and the preview does not create them on every frame
    private static final Map<Long, TextureTarget> TARGETS = new HashMap<>();

    private static final Map<VariantKey, RenderPipeline> VARIANTS = new HashMap<>();
    private static final Set<VariantKey> DESCRIBED = new HashSet<>();   // Already in the dev log
    private static final Set<RenderPipeline> OWN = Collections.newSetFromMap(new IdentityHashMap<>());

    /** The normals of this frame are ready and have this size */
    public static boolean available(int width, int height) {
        return ready && target != null && target.width == width && target.height == height;
    }

    public static void release() {
        for (TextureTarget t : TARGETS.values()) t.destroyBuffers();
        TARGETS.clear();
        target = null;
        ready = false;
    }

    static TextureTarget target() {
        return target;
    }

    public static GpuTextureView colorView() {
        return target.getColorTextureView();
    }

    /** Depth drawn with the normals. Comparing it with the screen shows where something without normals is in front */
    public static GpuTextureView depthView() {
        return target.getDepthTextureView();
    }

    /** Opens the pass, or returns null if it is not needed. Always call end afterwards */
    public static RenderPass begin(RenderTarget main) {
        ready = false;
        if (off() || main == null || !main.hasDepth() || !FaceOverlay.wantsNormals()) return null;
        try {
            long key = (long) main.width << 32 | main.height;
            target = TARGETS.get(key);
            if (target == null) {
                if (TARGETS.size() >= 3) {   // Drop sizes that are no longer used
                    for (TextureTarget t : TARGETS.values()) t.destroyBuffers();
                    TARGETS.clear();
                }
                target = new TextureTarget("Cinema face normals", main.width, main.height,
                        GpuFormat.RGBA8_UNORM, main.getDepthTexture().getFormat());
                TARGETS.put(key, target);
            }
            RenderPass pass = RenderSystem.getDevice().createCommandEncoder().createRenderPass(
                    () -> "Cinema face normals", target.getColorTextureView(), Optional.of(new Vector4f(0f, 0f, 0f, 0f)),
                    target.getDepthTextureView(), OptionalDouble.of(clearDepth()));
            RenderSystem.bindDefaultUniforms(pass);
            drawing = true;
            return pass;
        } catch (RuntimeException e) {
            fail(e);
            return null;
        }
    }

    /** The depth of the farthest point. 26.3 uses reversed Z, so it is 0. Derived from the default depth test in case that changes */
    static double clearDepth() {
        CompareOp op = DepthStencilState.DEFAULT.depthTest();
        return op == CompareOp.GREATER_THAN_OR_EQUAL || op == CompareOp.GREATER_THAN ? 0.0 : 1.0;
    }

    /** ok = false: drawing failed, so do not use the result */
    public static void end(RenderPass pass, boolean ok) {
        drawing = false;
        try {
            pass.close();
        } catch (RuntimeException e) {
            fail(e);
            return;
        }
        ready = ok;
        if (ok) startPick();
    }

    // The requested pixel, read right after the next normals of the main screen
    private static float pendingU, pendingV;
    private static Consumer<float[]> pendingCb;
    private static long pendingAt;
    private static final long PENDING_MS = 1000;
    private static final int PICK = 5;   // Reads PICK x PICK pixels and uses the closest one that was drawn

    /**
     * Asks for the direction at (u, v), from 0 to 1 with 0 at the bottom. After the next normals, cb gets the direction in the
     * world, or null if there is none nearby.
     * Returns false if another request is pending.
     */
    public static boolean pick(float u, float v, Consumer<float[]> cb) {
        if (off()) return false;
        pendingU = u;
        pendingV = v;
        pendingCb = cb;
        pendingAt = System.currentTimeMillis();
        return true;
    }

    /** Whether a request is waiting to be read */
    public static boolean hasPending() {
        return pendingCb != null;
    }

    /** Called at the end of end */
    private static void startPick() {
        Consumer<float[]> cb = pendingCb;
        if (cb == null) return;
        if (System.currentTimeMillis() - pendingAt > PENDING_MS) {
            pendingCb = null;
            return;
        }
        if (target == null || CameraPreview.capturing() != null) return;   // Captures do not count. Wait for the main screen
        Window win = Minecraft.getInstance().getWindow();
        if (target.width != win.getWidth() || target.height != win.getHeight()) return;   // Skip targets of another size, such as the preview
        pendingCb = null;
        final TextureTarget t = target;
        try {
            int w = t.width, h = t.height;
            int cx = Math.max(0, Math.min(w - 1, (int) (pendingU * w)));
            int cy = Math.max(0, Math.min(h - 1, (int) (pendingV * h)));
            int x0 = Math.max(0, Math.min(w - PICK, cx - PICK / 2));
            int y0 = Math.max(0, Math.min(h - PICK, cy - PICK / 2));
            int rw = Math.min(PICK, w), rh = Math.min(PICK, h);
            GpuBuffer buffer = RenderSystem.getDevice().createBuffer(
                    () -> "Cinema face pick", GpuBuffer.USAGE_MAP_READ | GpuBuffer.USAGE_COPY_DST, (long) rw * rh * 4);
            RenderSystem.getDevice().createCommandEncoder().copyTextureToBuffer(
                    t.getColorTexture(), buffer, 0L, () -> {
                        float[] result = null;
                        try (GpuBufferSlice.MappedView view = buffer.map(true, false)) {
                            double best = Double.MAX_VALUE;
                            for (int j = 0; j < rh; j++) {
                                for (int i = 0; i < rw; i++) {
                                    int o = (j * rw + i) * 4;
                                    int a = view.data().get(o + 3) & 0xFF;
                                    if (a < 128) continue;
                                    float nx = (view.data().get(o) & 0xFF) / 255f * 2f - 1f;
                                    float ny = (view.data().get(o + 1) & 0xFF) / 255f * 2f - 1f;
                                    float nz = (view.data().get(o + 2) & 0xFF) / 255f * 2f - 1f;
                                    if (nx * nx + ny * ny + nz * nz <= 0.25f) continue;
                                    double d = Math.pow(x0 + i - cx, 2) + Math.pow(y0 + j - cy, 2);
                                    if (d < best) {
                                        best = d;
                                        result = new float[] {nx, ny, nz};
                                    }
                                }
                            }
                        } catch (RuntimeException e) {
                            Cinema.LOGGER.warn("[Cinema][Pick] could not read the face normal under the cursor", e);
                        } finally {
                            buffer.close();
                        }
                        Dev.log("Pick", "({}, {}) of {}x{} -> {}", cx, cy, w, h,
                                result == null ? "no normal near the cursor" : String.format("(%.2f, %.2f, %.2f)", result[0], result[1], result[2]));
                        cb.accept(result);
                    }, 0, x0, y0, rw, rh);
        } catch (RuntimeException e) {
            Cinema.LOGGER.warn("[Cinema][Pick] could not start reading the face normal under the cursor", e);
            cb.accept(null);
        }
    }

    /** Stops using it, so the error is not logged on every frame */
    public static void fail(RuntimeException e) {
        boolean pack = ShaderControl.inUse();
        if (pack) packFailed = true;
        else failed = true;
        drawing = false;
        ready = false;
        Cinema.LOGGER.error("[Cinema] the face normal pass failed and was turned off" + (pack ? " (while a shader pack is in use)" : ""), e);
    }

    public static void failOit(RuntimeException e) {
        oitFailed = true;
        Cinema.LOGGER.error("[Cinema] the face normal pass could not draw translucent models with improved transparency; they are skipped", e);
    }

    /** The pipeline to use instead of p, or p itself */
    public static RenderPipeline variant(RenderPipeline p) {
        if (OWN.contains(p)) return p;
        VariantKey key = VariantKey.of(p);
        RenderPipeline v = VARIANTS.get(key);
        if (v == null) {
            try {
                v = build(p);
            } catch (RuntimeException e) {
                fail(e);
                return p;
            }
            OWN.add(v);
            VARIANTS.put(key, v);
        }
        if (Dev.on() && DESCRIBED.add(key)) describe(p);
        return v;
    }

    /** Logs each pipeline once, to find out why something cannot be selected */
    private static void describe(RenderPipeline p) {
        Dev.log("Normal", "pipeline {} (vertex {}, defines {}, color targets {}, layouts {})", p.getLocation(),
                p.getShaders().get(ShaderType.VERTEX), p.getShaderDefines(), p.getColorTargetStates().size(), p.getBindGroupLayouts().size());
        Dev.log("Normal", "  depth {} / cull {} / vertex format {}", p.getDepthStencilState(), p.isCull(),
                p.getVertexFormatBindings().isEmpty() ? "none" : p.getVertexFormatBinding(0));
    }

    private static RenderPipeline build(RenderPipeline p) {
        Identifier vs = p.getShaders().get(ShaderType.VERTEX);
        String ns = vs == null ? "" : vs.getNamespace();
        String path = vs == null ? "" : vs.getPath();
        if (ns.equals("sodium") && path.equals("blocks/block_layer_opaque")) {
            return finish(p, "sodium",
                    Identifier.fromNamespaceAndPath("cinema", "normal/sodium_terrain"),
                    Identifier.fromNamespaceAndPath("cinema", "normal/sodium_terrain"), true);
        }
        if (ns.equals("minecraft") && path.equals("core/terrain") && hasElements(p, "Position", "UV0")) {   // Vanilla terrain, without Sodium
            return finish(p, "terrain",
                    Identifier.fromNamespaceAndPath("cinema", "normal/terrain"),
                    Identifier.fromNamespaceAndPath("cinema", "normal/terrain"), true);
        }
        if (path.equals("core/entity") && hasElements(p, "Position", "UV0", "Normal")) {
            return finish(p, "entity",
                    Identifier.fromNamespaceAndPath("cinema", "normal/entity"),
                    Identifier.fromNamespaceAndPath("cinema", "normal/entity"), true);
        }
        if (path.equals("core/block") && hasElements(p, "Position", "UV0")) {   // Falling blocks and so on have no normals, so the shader derives them from the position
            return finish(p, "block",
                    Identifier.fromNamespaceAndPath("cinema", "normal/block"),
                    Identifier.fromNamespaceAndPath("cinema", "normal/block"), true);
        }
        if (path.equals("core/item") && hasElements(p, "Position", "UV0", "Normal")) {
            return finish(p, "item",
                    Identifier.fromNamespaceAndPath("cinema", "normal/item"),
                    Identifier.fromNamespaceAndPath("cinema", "normal/entity"), true);
        }
        // Everything else keeps its shaders and writes neither color nor depth. The comparison with the screen depth then
        // excludes those pixels
        return finish(p, "mask", vs, p.getShaders().get(ShaderType.FRAGMENT), false);
    }

    private static boolean hasElements(RenderPipeline p, String... names) {
        List<VertexFormat> bindings = p.getVertexFormatBindings();
        if (bindings.isEmpty()) return false;
        VertexFormat f = bindings.get(0);
        for (String n : names) {
            if (!f.contains(n)) return false;
        }
        return true;
    }

    private static RenderPipeline finish(RenderPipeline p, String kind, Identifier vs, Identifier fs, boolean writeColor) {
        RenderPipeline.Builder b = RenderPipeline.builder()
                .withLocation(Identifier.fromNamespaceAndPath("cinema",
                        "pipeline/normal/" + kind + "_" + Integer.toHexString(System.identityHashCode(p)) + VariantKey.suffix()))
                .withVertexShader(vs)
                .withFragmentShader(fs)
                .withCull(p.isCull())
                .withPolygonMode(p.getPolygonMode())
                .withPrimitiveTopology(p.getPrimitiveTopology())
                .withPushConstantSize(p.pushConstantSize());
        DepthStencilState depth = p.getDepthStencilState();
        if (depth != null) {
            // What writes no color, such as particles, must not write depth either, or the terrain behind it would keep its
            // normal with a closer depth.
            // What writes color also has to write depth, even translucent things that normally do not, or its pixels would be
            // excluded because the depth differs from the screen
            CompareOp op = depth.depthTest();
            if (writeColor && (op == CompareOp.ALWAYS_PASS || op == CompareOp.NEVER_PASS)) {
                op = DepthStencilState.DEFAULT.depthTest();   // Pipelines without a depth test get the normal one
            }
            b.withDepthStencilState(new DepthStencilState(op, writeColor,
                    depth.depthBiasScaleFactor(), depth.depthBiasConstant()));
        }
        for (BindGroupLayout layout : p.getBindGroupLayouts()) b.withBindGroupLayout(layout);
        List<VertexFormat> bindings = p.getVertexFormatBindings();
        for (int i = 0; i < bindings.size(); i++) b.withVertexBinding(i, bindings.get(i));

        ShaderDefines defines = p.getShaderDefines();
        for (String flag : defines.flags()) b.withShaderDefine(flag);
        for (Map.Entry<String, String> e : defines.values().entrySet()) {
            try {
                b.withShaderDefine(e.getKey(), Integer.parseInt(e.getValue()));
            } catch (NumberFormatException notInt) {
                try {
                    b.withShaderDefine(e.getKey(), Float.parseFloat(e.getValue()));
                } catch (NumberFormatException notFloat) {
                    // Defines that are not numbers are not needed for normals
                }
            }
        }
        b.withColorTargetState(new ColorTargetState(Optional.empty(), GpuFormat.RGBA8_UNORM,
                writeColor ? ColorTargetState.WRITE_ALL : ColorTargetState.WRITE_NONE));
        return b.build();
    }
}
