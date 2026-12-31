package net.kztmc.mc.cinema.ui.panel;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.pipeline.BindGroupLayout;
import com.mojang.renderpearl.api.pipeline.ColorTargetState;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import com.mojang.renderpearl.api.pipeline.UniformType;
import com.mojang.renderpearl.api.textures.FilterMode;
import com.mojang.renderpearl.api.textures.GpuSampler;
import java.util.Optional;
import java.util.OptionalDouble;
import net.kztmc.mc.cinema.Cinema;
import net.kztmc.mc.cinema.ui.panel.world.ColorGrade;
import net.kztmc.mc.cinema.ui.panel.world.GlassLayer;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.resources.Identifier;
import org.joml.Vector4f;

/**
 * The mask for the terrain image of cut: alpha 1 where there is terrain, 0 for the sky.
 * Made from the depth right after the level, since the sky writes none.
 * Glass and so on in front of the sky has the sky mixed into its color, so it is replaced with the glass-only image (GlassLayer).
 */
public final class TerrainMask {
    private TerrainMask() {}

    private static final RenderPipeline SHAPE = pipeline("terrain_mask", "DepthSampler", "GlassSampler", "GlassDepthSampler", "GlassCoverSampler");
    private static final RenderPipeline PREMULTIPLY = pipeline("terrain_mask_premultiply", "SourceSampler");

    private static RenderPipeline pipeline(String name, String... samplers) {
        BindGroupLayout.Builder layout = BindGroupLayout.builder();
        for (String s : samplers) layout.withUniform(s, UniformType.COMBINED_IMAGE_SAMPLER);
        return RenderPipelines.register(RenderPipeline.builder(RenderPipelines.GLOBALS_SNIPPET)
                .withLocation(Identifier.fromNamespaceAndPath("cinema", "pipeline/" + name))
                .withVertexShader("core/screenquad")
                .withFragmentShader(Identifier.fromNamespaceAndPath("cinema", "post/" + name))
                .withBindGroupLayout(layout.build())
                .withColorTargetState(new ColorTargetState(Optional.empty(), GpuFormat.RGBA8_UNORM, ColorTargetState.WRITE_ALL))
                .withPrimitiveTopology(PrimitiveTopology.TRIANGLES)
                .build());
    }

    private static TextureTarget raw;    // Before the color is multiplied with alpha
    private static TextureTarget mask;
    private static TextureTarget empty;  // One transparent pixel, used if there is no glass image
    private static boolean captured;
    private static boolean ready;

    /** Loads the class, which registers the pipelines */
    public static void init() {}

    /** Call it after the level while the depth still exists. Only does something for the terrain image */
    public static void capture(RenderTarget main) {
        if (!CameraPreview.cuttingTerrain()) return;
        captured = false;
        ready = false;
        if (main == null || !main.hasDepth()) return;
        try {
            raw = sized(raw, "Cinema terrain mask (raw)", main);
            boolean glass = GlassLayer.available(main);
            if (!glass && empty == null) {
                empty = new TextureTarget("Cinema empty", 1, 1, GpuFormat.RGBA8_UNORM, null);
                RenderSystem.getDevice().createCommandEncoder().clearColorTexture(empty.getColorTexture(), new Vector4f(0f));
            }
            GpuSampler nearest = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST);
            try (RenderPass pass = open(raw)) {
                pass.setPipeline(RenderSystem.getCompiledPipeline(SHAPE));
                RenderSystem.bindDefaultUniforms(pass);
                pass.setUniform("DepthSampler", main.getDepthTextureView(), nearest);
                pass.setUniform("GlassSampler", glass ? GlassLayer.colorView() : empty.getColorTextureView(), nearest);
                pass.setUniform("GlassDepthSampler", glass ? GlassLayer.depthView() : main.getDepthTextureView(), nearest);
                pass.setUniform("GlassCoverSampler", glass ? GlassLayer.coverView() : main.getDepthTextureView(), nearest);
                pass.draw(3, 1, 0, 0);
            }
            captured = true;
        } catch (RuntimeException e) {
            fail(e);
        }
    }

    /** Call it after the color grading, so the glass gets the same grading */
    public static void finish() {
        if (!captured || !CameraPreview.cuttingTerrain()) return;
        captured = false;
        try {
            ColorGrade.apply(raw);
            mask = sized(mask, "Cinema terrain mask", raw);
            try (RenderPass pass = open(mask)) {
                pass.setPipeline(RenderSystem.getCompiledPipeline(PREMULTIPLY));
                RenderSystem.bindDefaultUniforms(pass);
                pass.setUniform("SourceSampler", raw.getColorTextureView(),
                        RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST));
                pass.draw(3, 1, 0, 0);
            }
            ready = true;
        } catch (RuntimeException e) {
            fail(e);
        }
    }

    // The depth is unused, but ColorGrade needs a target that has one
    private static TextureTarget sized(TextureTarget t, String name, RenderTarget like) {
        if (t == null) return new TextureTarget(name, like.width, like.height, GpuFormat.RGBA8_UNORM, like.getDepthTexture().getFormat());
        if (t.width != like.width || t.height != like.height) t.resize(like.width, like.height);
        return t;
    }

    private static RenderPass open(RenderTarget to) {
        return RenderSystem.getDevice().createCommandEncoder().createRenderPass(
                () -> "Cinema terrain mask", to.getColorTextureView(), Optional.empty(), null, OptionalDouble.empty());
    }

    private static void fail(RuntimeException e) {
        Cinema.LOGGER.error("[Cinema] could not make the terrain mask", e);
    }

    static void release() {
        if (raw != null) raw.destroyBuffers();
        if (mask != null) mask.destroyBuffers();
        raw = mask = null;
        captured = ready = false;
    }

    /** Colors are multiplied with alpha. Null if it failed */
    public static RenderTarget target() {
        return ready ? mask : null;
    }
}
