package net.kztmc.mc.cinema.ui.panel.world;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.pipeline.BindGroupLayout;
import com.mojang.renderpearl.api.pipeline.BlendFactor;
import com.mojang.renderpearl.api.pipeline.BlendFunction;
import com.mojang.renderpearl.api.pipeline.ColorTargetState;
import com.mojang.renderpearl.api.pipeline.CompareOp;
import com.mojang.renderpearl.api.pipeline.DepthStencilState;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import com.mojang.renderpearl.api.pipeline.ShaderType;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import com.mojang.renderpearl.api.vertex.VertexFormat;
import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.Set;
import java.util.function.Consumer;
import net.kztmc.mc.cinema.Cinema;
import net.kztmc.mc.cinema.compat.VariantKey;
import net.kztmc.mc.cinema.ui.panel.CameraPreview;
import net.minecraft.client.renderer.ShaderDefines;
import net.minecraft.resources.Identifier;
import org.joml.Vector4f;

/**
 * Draws only translucent things (glass, water, faded NPCs, skins, text, lines) into their own target, as color multiplied with
 * alpha.
 * The screen already has the sky mixed in, so this is needed to replace the sky behind glass (SkyKey) or to make it transparent
 * (TerrainMask).
 * First the depth of opaque things is drawn (solid), where an untouched pixel means sky. Then translucent things are drawn in the
 * same order as on screen.
 * cover gets the depth of all translucent faces, because the clear part of glass has no color but shader packs still draw their
 * sky there.
 * Draws with the vanilla shaders even if a shader pack is in use (NormalPipelineMixin swaps the pipelines).
 */
public final class GlassLayer {
    private GlassLayer() {}

    private enum Phase { NONE, DEPTH, COLOR, COVER }

    private static Phase phase = Phase.NONE;
    private static TextureTarget target;
    private static TextureTarget cover;
    private static TextureTarget solid;   // Depth of opaque things only
    /** {target, cover, solid} by size, because the main screen and the preview differ */
    private static final Map<Long, TextureTarget[]> TARGETS = new HashMap<>();
    private static boolean ready;
    private static boolean failed;

    private static final Map<VariantKey, RenderPipeline> DEPTH_VARIANTS = new HashMap<>();
    private static final Map<VariantKey, RenderPipeline> COLOR_VARIANTS = new HashMap<>();
    private static final Map<VariantKey, RenderPipeline> COVER_VARIANTS = new HashMap<>();
    private static final Set<RenderPipeline> OWN = Collections.newSetFromMap(new IdentityHashMap<>());

    /** Whether the current frame needs it */
    public static boolean wanted() {
        return !failed && (CameraPreview.cuttingTerrain() || !CameraPreview.cutting() && SkyKey.active());
    }

    /** It was drawn in this frame and has the right size */
    public static boolean available(RenderTarget main) {
        return ready && target.width == main.width && target.height == main.height;
    }

    /** Color multiplied with alpha */
    public static GpuTextureView colorView() {
        return target.getColorTextureView();
    }

    /**
     * Depth of opaque things. Sky where it still has the clear value, which is 0, or 1 with a shader pack because Iris reverses
     * the depth
     */
    public static GpuTextureView depthView() {
        return solid.getDepthTextureView();
    }

    /** Depth of translucent faces, with the clear value where there are none. Does not tell whether something opaque is in front */
    public static GpuTextureView coverView() {
        return cover.getDepthTextureView();
    }

    /** Called for every level. translucent draws in the same order as on screen */
    public static void draw(RenderTarget main, Consumer<RenderPass> opaque,
                            Consumer<RenderPass> translucent) {
        ready = false;
        if (!wanted() || main == null || !main.hasDepth()) return;
        try {
            use(main);
            // The depth of NormalBuffer also contains translucent NPCs, so it cannot be reused
            try (RenderPass pass = open(target, true)) {
                phase = Phase.DEPTH;
                opaque.accept(pass);
            }
            solid.copyDepthFrom(target);
            try (RenderPass pass = open(target, false)) {
                phase = Phase.COLOR;
                translucent.accept(pass);
            }
            try (RenderPass pass = open(cover, true)) {
                phase = Phase.COVER;
                translucent.accept(pass);
            }
            ready = true;
        } catch (RuntimeException e) {
            failed = true;   // Do not log it on every frame. The sky behind glass is not replaced then
            Cinema.LOGGER.error("[Cinema] could not draw the glass layer; the sky behind glass is left as it is", e);
        } finally {
            phase = Phase.NONE;
        }
    }

    // Switches to the targets with the size of main
    private static void use(RenderTarget main) {
        long key = (long) main.width << 32 | main.height;
        TextureTarget[] pair = TARGETS.get(key);
        if (pair == null) {
            if (TARGETS.size() >= 3) {   // Drop sizes that are no longer used
                for (TextureTarget[] old : TARGETS.values()) for (TextureTarget t : old) t.destroyBuffers();
                TARGETS.clear();
            }
            pair = new TextureTarget[] {
                    new TextureTarget("Cinema glass layer", main.width, main.height, GpuFormat.RGBA8_UNORM, main.getDepthTexture().getFormat()),
                    new TextureTarget("Cinema glass cover", main.width, main.height, GpuFormat.RGBA8_UNORM, main.getDepthTexture().getFormat()),
                    new TextureTarget("Cinema glass solid", main.width, main.height, GpuFormat.RGBA8_UNORM, main.getDepthTexture().getFormat())};
            TARGETS.put(key, pair);
        }
        target = pair[0];
        cover = pair[1];
        solid = pair[2];
    }

    // A pass that clears the color, and the depth if clearDepth is set
    private static RenderPass open(RenderTarget to, boolean clearDepth) {
        RenderPass pass = RenderSystem.getDevice().createCommandEncoder().createRenderPass(
                () -> "Cinema glass layer", to.getColorTextureView(), Optional.of(new Vector4f(0f, 0f, 0f, 0f)),
                to.getDepthTextureView(), clearDepth ? OptionalDouble.of(NormalBuffer.clearDepth()) : OptionalDouble.empty());
        RenderSystem.bindDefaultUniforms(pass);
        return pass;
    }

    public static void release() {
        for (TextureTarget[] pair : TARGETS.values()) for (TextureTarget t : pair) t.destroyBuffers();
        TARGETS.clear();
        target = null;
        cover = null;
        solid = null;
        ready = false;
    }

    /** Whether pipelines should be swapped */
    public static boolean drawing() {
        return phase != Phase.NONE;
    }

    /** The pipeline to use instead of p */
    public static RenderPipeline variant(RenderPipeline p) {
        if (OWN.contains(p)) return p;
        Map<VariantKey, RenderPipeline> variants = switch (phase) {
            case COLOR -> COLOR_VARIANTS;
            case COVER -> COVER_VARIANTS;
            default -> DEPTH_VARIANTS;
        };
        VariantKey key = VariantKey.of(p);
        RenderPipeline v = variants.get(key);
        if (v == null) {
            v = build(p, phase);
            OWN.add(v);
            variants.put(key, v);
        }
        return v;
    }

    // Same shaders and settings as p, but it writes differently. The new name keeps shader packs from replacing it
    private static RenderPipeline build(RenderPipeline p, Phase phase) {
        boolean color = phase == Phase.COLOR;
        RenderPipeline.Builder b = RenderPipeline.builder()
                .withLocation(Identifier.fromNamespaceAndPath("cinema",
                        "pipeline/glass/" + phase.name().toLowerCase(Locale.ROOT) + "_" + Integer.toHexString(System.identityHashCode(p)) + VariantKey.suffix()))
                .withVertexShader(p.getShaders().get(ShaderType.VERTEX))
                .withFragmentShader(p.getShaders().get(ShaderType.FRAGMENT))
                .withCull(p.isCull())
                .withPolygonMode(p.getPolygonMode())
                .withPrimitiveTopology(p.getPrimitiveTopology())
                .withPushConstantSize(p.pushConstantSize());
        DepthStencilState depth = p.getDepthStencilState();
        if (phase == Phase.COVER) {   // Also covers types without a depth test, such as lines drawn in front
            b.withDepthStencilState(depth == null ? new DepthStencilState(CompareOp.ALWAYS_PASS, true)
                    : new DepthStencilState(depth.depthTest(), true, depth.depthBiasScaleFactor(), depth.depthBiasConstant()));
        } else if (depth != null) {
            b.withDepthStencilState(depth);   // As on screen, so faces behind a closer NPC stay hidden
        }
        for (BindGroupLayout layout : p.getBindGroupLayouts()) b.withBindGroupLayout(layout);
        List<VertexFormat> bindings = p.getVertexFormatBindings();
        for (int i = 0; i < bindings.size(); i++) b.withVertexBinding(i, bindings.get(i));
        ShaderDefines defines = p.getShaderDefines();
        for (String flag : defines.flags()) b.withShaderDefine(flag);
        for (Map.Entry<String, String> e : defines.values().entrySet()) {
            if (phase == Phase.COVER && e.getKey().equals("ALPHA_CUTOUT")) continue;   // Keep transparent pixels, since there is a face
            try {
                b.withShaderDefine(e.getKey(), Integer.parseInt(e.getValue()));
            } catch (NumberFormatException notInt) {
                b.withShaderDefine(e.getKey(), Float.parseFloat(e.getValue()));
            }
        }
        b.withColorTargetState(color
                ? new ColorTargetState(Optional.of(blend(p)), GpuFormat.RGBA8_UNORM, ColorTargetState.WRITE_ALL)
                : new ColorTargetState(Optional.empty(), GpuFormat.RGBA8_UNORM, ColorTargetState.WRITE_NONE));
        return b.build();
    }

    // Additive types such as the enchantment glint only add color and do not change the alpha
    private static BlendFunction blend(RenderPipeline p) {
        for (ColorTargetState state : p.getColorTargetStates()) {
            if (state == null || state.blendFunction().isEmpty()) continue;
            BlendFunction own = state.blendFunction().get();
            if (own.color().destFactor() == BlendFactor.ONE) {
                return new BlendFunction(own.color().sourceFactor(), BlendFactor.ONE, BlendFactor.ZERO, BlendFactor.ONE);
            }
        }
        return BlendFunction.TRANSLUCENT;
    }
}
