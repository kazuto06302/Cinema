package net.kztmc.mc.cinema.ui.panel.world;

import com.mojang.blaze3d.buffers.Std140Builder;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.pipeline.BindGroupLayout;
import com.mojang.renderpearl.api.pipeline.BlendFunction;
import com.mojang.renderpearl.api.pipeline.ColorTargetState;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import com.mojang.renderpearl.api.pipeline.UniformType;
import com.mojang.renderpearl.api.textures.FilterMode;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalDouble;
import net.kztmc.mc.cinema.Cinema;
import net.kztmc.mc.cinema.compat.ShaderControl;
import net.minecraft.client.renderer.MappableRingBuffer;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.resources.Identifier;

/**
 * Draws a solid or custom sky with a shader pack.
 * Packs apply their own effects to a sky image, such as a black horizon or fog, so the image is drawn into the empty pixels of
 * the finished frame instead, also behind glass (GlassLayer).
 * Used for the main screen and captures. The depth is copied right after the level (keepDepth).
 */
public final class SkyKey {
    private SkyKey() {}

    private static final RenderPipeline PIPELINE = RenderPipelines.register(
            RenderPipeline.builder(RenderPipelines.GLOBALS_SNIPPET)
                    .withLocation(Identifier.fromNamespaceAndPath("cinema", "pipeline/sky_key"))
                    .withVertexShader("core/screenquad")
                    .withFragmentShader(Identifier.fromNamespaceAndPath("cinema", "post/sky_key"))
                    .withBindGroupLayout(BindGroupLayout.builder()
                            .withUniform("DepthSampler", UniformType.COMBINED_IMAGE_SAMPLER)
                            .withUniform("ImageSampler", UniformType.COMBINED_IMAGE_SAMPLER)
                            .withUniform("GlassSampler", UniformType.COMBINED_IMAGE_SAMPLER)
                            .withUniform("GlassDepthSampler", UniformType.COMBINED_IMAGE_SAMPLER)
                            .withUniform("GlassCoverSampler", UniformType.COMBINED_IMAGE_SAMPLER)
                            .withUniform("SkyKeyInfo", UniformType.UNIFORM_BUFFER)
                            .build())
                    .withColorTargetState(new ColorTargetState(Optional.of(BlendFunction.TRANSLUCENT), GpuFormat.RGBA8_UNORM, 7))   // The sky shows through transparent parts
                    .withPrimitiveTopology(PrimitiveTopology.TRIANGLES)
                    .build());

    // By size, because the main screen and the preview differ
    private static final Map<Long, TextureTarget> DEPTHS = new HashMap<>();
    private static TextureTarget depth;   // The last copy
    private static boolean depthReady;
    private static MappableRingBuffer ubo;
    private static boolean failed;

    /** Loads the class, which registers the pipelines */
    public static void init() {}

    public static void release() {
        for (TextureTarget t : DEPTHS.values()) t.destroyBuffers();
        DEPTHS.clear();
        depth = null;
        depthReady = false;
    }

    /** A solid or custom sky is on and a shader pack is in use */
    public static boolean active() {
        return !failed && CustomSky.active() && ShaderControl.inUse();
    }

    /** Call it after the level while the depth still exists */
    public static void keepDepth(RenderTarget main) {
        depthReady = false;
        if (!active() || main == null || !main.hasDepth()) return;
        try {
            long key = (long) main.width << 32 | main.height;
            depth = DEPTHS.get(key);
            if (depth == null) {
                if (DEPTHS.size() >= 3) {   // Drop sizes that are no longer used
                    for (TextureTarget t : DEPTHS.values()) t.destroyBuffers();
                    DEPTHS.clear();
                }
                depth = new TextureTarget("Cinema sky depth", main.width, main.height, GpuFormat.RGBA8_UNORM,
                        main.getDepthTexture().getFormat());
                DEPTHS.put(key, depth);
            }
            depth.copyDepthFrom(main);
            depthReady = true;
        } catch (RuntimeException e) {
            fail(e);
        }
    }

    /**
     * Called before and after the color grading. Images are drawn before it, so they are graded too, and solid colors after it to
     * stay exact.
     */
    public static void apply(RenderTarget target, boolean afterColorGrade) {
        if (!depthReady || !active() || ClientOverrides.skySolid != afterColorGrade) return;
        if (target == null || depth.width != target.width || depth.height != target.height) return;
        depthReady = false;
        try {
            if (ubo == null) {
                ubo = new MappableRingBuffer(() -> "Cinema sky key", GpuBuffer.USAGE_UNIFORM | GpuBuffer.USAGE_MAP_WRITE, 32);
            }
            boolean glass = GlassLayer.available(target);
            float[] rect = CustomSky.screenRect();
            try (GpuBufferSlice.MappedView view = ubo.currentBuffer().map(false, true)) {
                Std140Builder.intoBuffer(view.data())
                        .putVec4(rect[0], rect[1], rect[2], rect[3])
                        .putVec4(CustomSky.light(), glass ? 1f : 0f, 0f, 0f);
            }
            try (RenderPass pass = RenderSystem.getDevice().createCommandEncoder().createRenderPass(
                    () -> "Cinema sky key", target.getColorTextureView(), Optional.empty(), null, OptionalDouble.empty())) {
                pass.setPipeline(RenderSystem.getCompiledPipeline(PIPELINE));
                RenderSystem.bindDefaultUniforms(pass);
                pass.setUniform("SkyKeyInfo", ubo.currentBuffer());
                pass.setUniform("DepthSampler", depth.getDepthTextureView(),
                        RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST));
                pass.setUniform("GlassSampler", glass ? GlassLayer.colorView() : CustomSky.textureView(),
                        RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST));
                pass.setUniform("GlassDepthSampler", glass ? GlassLayer.depthView() : depth.getDepthTextureView(),
                        RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST));
                pass.setUniform("GlassCoverSampler", glass ? GlassLayer.coverView() : depth.getDepthTextureView(),
                        RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST));
                pass.setUniform("ImageSampler", CustomSky.textureView(), CustomSky.sampler());
                pass.draw(3, 1, 0, 0);
            }
            ubo.rotate();
        } catch (RuntimeException e) {
            fail(e);
        }
    }

    private static void fail(RuntimeException e) {
        failed = true;   // Do not log it on every frame
        Cinema.LOGGER.error("[Cinema] the solid sky overlay failed and was turned off", e);
    }
}
