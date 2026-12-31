package net.kztmc.mc.cinema.ui.panel;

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
import java.util.Optional;
import java.util.OptionalDouble;
import net.kztmc.mc.cinema.Cinema;
import net.minecraft.client.renderer.MappableRingBuffer;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.resources.Identifier;

/** Blurs the right side behind the editor while no panel is open there. Two passes, with a soft left edge. */
public final class SideBlur {
    private SideBlur() {}

    /** Relative to the screen height */
    private static final float RADIUS = 0.025f;
    /** Darkens the blurred part to keep text readable */
    private static final float DARKEN = 0.25f;

    private static final RenderPipeline PIPELINE = RenderPipelines.register(
            RenderPipeline.builder(RenderPipelines.GLOBALS_SNIPPET)
                    .withLocation(Identifier.fromNamespaceAndPath("cinema", "pipeline/side_blur"))
                    .withVertexShader("core/screenquad")
                    .withFragmentShader(Identifier.fromNamespaceAndPath("cinema", "post/side_blur"))
                    .withBindGroupLayout(BindGroupLayout.builder()
                            .withUniform("SourceSampler", UniformType.COMBINED_IMAGE_SAMPLER)
                            .withUniform("OriginalSampler", UniformType.COMBINED_IMAGE_SAMPLER)
                            .withUniform("BlurInfo", UniformType.UNIFORM_BUFFER)
                            .build())
                    .withColorTargetState(new ColorTargetState(Optional.empty(), GpuFormat.RGBA8_UNORM, 7))
                    .withPrimitiveTopology(PrimitiveTopology.TRIANGLES)
                    .build());

    private static TextureTarget original;   // Before blurring
    private static TextureTarget half;       // After the horizontal pass
    private static MappableRingBuffer firstInfo;
    private static MappableRingBuffer secondInfo;
    private static boolean failed;

    /** Loads the class, which registers the pipelines */
    public static void init() {}

    /** left, feather: relative to the screen width. amount: strength from 0 to 1 */
    public static void apply(RenderTarget target, float left, float feather, float amount) {
        if (failed || amount <= 0.001f || target == null || target.width <= 0 || target.height <= 0) return;
        try {
            draw(target, left, feather, amount);
        } catch (RuntimeException e) {
            failed = true;   // Do not log it on every frame
            Cinema.LOGGER.error("[Cinema] the side blur failed and was turned off", e);
        }
    }

    private static TextureTarget sized(TextureTarget t, RenderTarget like) {
        if (t == null) {
            return new TextureTarget("Cinema side blur", like.width, like.height,
                    like.getColorTexture().getFormat(), like.getDepthTexture().getFormat());
        }
        if (t.width != like.width || t.height != like.height) t.resize(like.width, like.height);
        return t;
    }

    private static MappableRingBuffer info() {
        return new MappableRingBuffer(() -> "Cinema side blur",
                GpuBuffer.USAGE_UNIFORM | GpuBuffer.USAGE_MAP_WRITE, 32);
    }

    private static void draw(RenderTarget target, float left, float feather, float amount) {
        original = sized(original, target);
        half = sized(half, target);
        original.copyColorFrom(target);
        if (firstInfo == null) {
            firstInfo = info();
            secondInfo = info();
        }
        float radius = RADIUS * target.height;
        pass(half, original, firstInfo, left, feather, amount, radius / 12f / target.width, 0f, false);
        pass(target, half, secondInfo, left, feather, amount, 0f, radius / 12f / target.height, true);
    }

    private static void pass(RenderTarget dest, RenderTarget source, MappableRingBuffer ubo,
                             float left, float feather, float amount, float stepX, float stepY, boolean last) {
        try (GpuBufferSlice.MappedView view = ubo.currentBuffer().map(false, true)) {
            Std140Builder.intoBuffer(view.data())
                    .putVec4(left, feather, amount, DARKEN)
                    .putVec4(stepX, stepY, last ? 1f : 0f, 0f);
        }
        try (RenderPass pass = RenderSystem.getDevice().createCommandEncoder().createRenderPass(
                () -> "Cinema side blur", dest.getColorTextureView(), Optional.empty(), null, OptionalDouble.empty())) {
            pass.setPipeline(RenderSystem.getCompiledPipeline(PIPELINE));
            RenderSystem.bindDefaultUniforms(pass);
            pass.setUniform("BlurInfo", ubo.currentBuffer());
            pass.setUniform("SourceSampler", source.getColorTextureView(),
                    RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR));
            pass.setUniform("OriginalSampler", original.getColorTextureView(),
                    RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST));
            pass.draw(3, 1, 0, 0);
        }
        ubo.rotate();
    }
}
