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
import com.mojang.renderpearl.api.pipeline.ColorTargetState;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import com.mojang.renderpearl.api.pipeline.UniformType;
import com.mojang.renderpearl.api.textures.FilterMode;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalDouble;
import net.kztmc.mc.cinema.Cinema;
import net.minecraft.client.renderer.MappableRingBuffer;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.resources.Identifier;

/**
 * Color grading of the whole image (brightness, saturation, luminance, hue, tone curve), applied after the world and before the
 * hand.
 * Works for the main screen and for captures. Does nothing if everything is 0.
 * The target cannot be read while writing to it, so it reads from a copy.
 */
public final class ColorGrade {
    private ColorGrade() {}

    /** -1 to 1. Multiplies the color with 1 + value */
    public static float brightness;
    /** -1 to 1. Multiplies the chroma with 1 + value */
    public static float saturation;
    /** -1 to 1. Adds half of the value to the luma and keeps the chroma */
    public static float luminance;
    /** In degrees, -180 to 180. Rotates the chroma */
    public static float hue;

    public static boolean isDefault() {
        return brightness == 0f && saturation == 0f && luminance == 0f && hue == 0f;
    }

    public static void reset() {
        brightness = 0f;
        saturation = 0f;
        luminance = 0f;
        hue = 0f;
    }

    private static final RenderPipeline PIPELINE = RenderPipelines.register(
            RenderPipeline.builder(RenderPipelines.GLOBALS_SNIPPET)
                    .withLocation(Identifier.fromNamespaceAndPath("cinema", "pipeline/color_grade"))
                    .withVertexShader("core/screenquad")
                    .withFragmentShader(Identifier.fromNamespaceAndPath("cinema", "post/color_grade"))
                    .withBindGroupLayout(BindGroupLayout.builder()
                            .withUniform("SourceSampler", UniformType.COMBINED_IMAGE_SAMPLER)
                            .withUniform("GradeInfo", UniformType.UNIFORM_BUFFER)
                            .build())
                    .withColorTargetState(new ColorTargetState(Optional.empty(), GpuFormat.RGBA8_UNORM, 7))   // Replace the color without blending
                    .withPrimitiveTopology(PrimitiveTopology.TRIANGLES)
                    .build());

    private static final Map<Long, TextureTarget> COPIES = new HashMap<>();
    /** vec4 with the values (16), vec4 with the point counts (16), then a vec4 per point (4 channels * MAX_POINTS) */
    private static final int UBO_SIZE = 32 + ToneCurve.CHANNELS * ToneCurve.MAX_POINTS * 16;
    private static MappableRingBuffer ubo;
    private static boolean failed;

    /** Loads the class, which registers the pipelines */
    public static void init() {}

    public static void release() {
        for (TextureTarget t : COPIES.values()) t.destroyBuffers();
        COPIES.clear();
    }

    public static void apply(RenderTarget target) {
        if (failed || (isDefault() && ToneCurve.isDefault()) || target == null || target.width <= 0 || target.height <= 0) return;
        try {
            draw(target);
        } catch (RuntimeException e) {
            failed = true;   // Do not log it on every frame
            Cinema.LOGGER.error("[Cinema] the color adjustment failed and was turned off", e);
        }
    }

    private static void draw(RenderTarget target) {
        long key = (long) target.width << 32 | target.height;
        TextureTarget copy = COPIES.get(key);
        if (copy == null) {
            if (COPIES.size() >= 3) {   // Drop sizes that are no longer used
                for (TextureTarget t : COPIES.values()) t.destroyBuffers();
                COPIES.clear();
            }
            copy = new TextureTarget("Cinema color grade", target.width, target.height,
                    target.getColorTexture().getFormat(), target.getDepthTexture().getFormat());
            COPIES.put(key, copy);
        }
        copy.copyColorFrom(target);

        if (ubo == null) {
            ubo = new MappableRingBuffer(() -> "Cinema color grade",
                    GpuBuffer.USAGE_UNIFORM | GpuBuffer.USAGE_MAP_WRITE, UBO_SIZE);
        }
        try (GpuBufferSlice.MappedView view = ubo.currentBuffer().map(false, true)) {
            Std140Builder b = Std140Builder.intoBuffer(view.data()).putVec4(
                    Math.max(0f, 1f + brightness),
                    Math.max(0f, 1f + saturation),
                    luminance * 0.5f,
                    (float) Math.toRadians(hue));
            // Tone curve: number of points for RGB, R, G and B, then MAX_POINTS points per channel, filled up with 0
            b.putVec4(ToneCurve.points(0).size(), ToneCurve.points(1).size(),
                    ToneCurve.points(2).size(), ToneCurve.points(3).size());
            for (int c = 0; c < ToneCurve.CHANNELS; c++) {
                List<float[]> pts = ToneCurve.points(c);
                for (int i = 0; i < ToneCurve.MAX_POINTS; i++) {
                    if (i < pts.size()) b.putVec4(pts.get(i)[0], pts.get(i)[1], 0f, 0f);
                    else b.putVec4(0f, 0f, 0f, 0f);
                }
            }
        }
        try (RenderPass pass = RenderSystem.getDevice().createCommandEncoder().createRenderPass(
                () -> "Cinema color grade", target.getColorTextureView(), Optional.empty(), null, OptionalDouble.empty())) {
            pass.setPipeline(RenderSystem.getCompiledPipeline(PIPELINE));
            RenderSystem.bindDefaultUniforms(pass);
            pass.setUniform("GradeInfo", ubo.currentBuffer());
            pass.setUniform("SourceSampler", copy.getColorTextureView(),
                    RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST));
            pass.draw(3, 1, 0, 0);
        }
        ubo.rotate();
    }
}
