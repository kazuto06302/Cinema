package net.kztmc.mc.cinema.entity;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.pipeline.BindGroupLayout;
import com.mojang.renderpearl.api.pipeline.BlendFunction;
import com.mojang.renderpearl.api.pipeline.ColorTargetState;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import com.mojang.renderpearl.api.pipeline.UniformType;
import com.mojang.renderpearl.api.textures.FilterMode;
import java.util.Optional;
import java.util.OptionalDouble;
import net.kztmc.mc.cinema.Cinema;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.resources.Identifier;
import org.joml.Vector4f;

/**
 * Adds the soft glow of the rim light on top of the main target, reading a copy of it made beforehand.
 * For the camera preview the glow is computed at half size and scaled up, a quarter of the pixels.
 */
public final class RimGlow {
    private RimGlow() {}

    private static RenderPipeline.Builder base(String name, boolean color) {
        BindGroupLayout.Builder b = BindGroupLayout.builder()
                .withUniform("ShapeSampler", UniformType.COMBINED_IMAGE_SAMPLER)
                .withUniform("SourceSampler", UniformType.COMBINED_IMAGE_SAMPLER)
                .withUniform("NpcDepthSampler", UniformType.COMBINED_IMAGE_SAMPLER)
                .withUniform("MainDepthSampler", UniformType.COMBINED_IMAGE_SAMPLER);
        if (color) b.withUniform("ColorSampler", UniformType.COMBINED_IMAGE_SAMPLER);
        return RenderPipeline.builder(RenderPipelines.GLOBALS_SNIPPET)
                .withLocation(Identifier.fromNamespaceAndPath("cinema", "pipeline/" + name))
                .withVertexShader("core/screenquad")
                .withFragmentShader(Identifier.fromNamespaceAndPath("cinema", "post/rim_glow"))
                .withBindGroupLayout(b.build())
                .withColorTargetState(new ColorTargetState(Optional.empty(), GpuFormat.RGBA8_UNORM, 7))
                .withPrimitiveTopology(PrimitiveTopology.TRIANGLES);
    }

    private static final RenderPipeline REVERSE = RenderPipelines.register(base("rim_glow_reverse", false).withShaderDefine("REVERSE").build());
    private static final RenderPipeline FORWARD = RenderPipelines.register(base("rim_glow_forward", false).build());
    private static final RenderPipeline REVERSE_COLOR = RenderPipelines.register(base("rim_glow_reverse_color", true).withShaderDefine("REVERSE").withShaderDefine("COLOR").build());
    private static final RenderPipeline FORWARD_COLOR = RenderPipelines.register(base("rim_glow_forward_color", true).withShaderDefine("COLOR").build());

    // For the preview: LOW computes the glow at half size, ADD scales it up onto the target
    private static RenderPipeline.Builder low(String name, boolean color) {
        BindGroupLayout.Builder b = BindGroupLayout.builder()
                .withUniform("ShapeSampler", UniformType.COMBINED_IMAGE_SAMPLER)
                .withUniform("NpcDepthSampler", UniformType.COMBINED_IMAGE_SAMPLER)
                .withUniform("MainDepthSampler", UniformType.COMBINED_IMAGE_SAMPLER);
        if (color) b.withUniform("ColorSampler", UniformType.COMBINED_IMAGE_SAMPLER);
        return RenderPipeline.builder(RenderPipelines.GLOBALS_SNIPPET)
                .withLocation(Identifier.fromNamespaceAndPath("cinema", "pipeline/" + name))
                .withVertexShader("core/screenquad")
                .withFragmentShader(Identifier.fromNamespaceAndPath("cinema", "post/rim_glow"))
                .withShaderDefine("LOW")
                .withBindGroupLayout(b.build())
                .withColorTargetState(new ColorTargetState(Optional.empty(), GpuFormat.RGBA8_UNORM, ColorTargetState.WRITE_ALL))
                .withPrimitiveTopology(PrimitiveTopology.TRIANGLES);
    }

    private static RenderPipeline.Builder add(String name) {
        return RenderPipeline.builder(RenderPipelines.GLOBALS_SNIPPET)
                .withLocation(Identifier.fromNamespaceAndPath("cinema", "pipeline/" + name))
                .withVertexShader("core/screenquad")
                .withFragmentShader(Identifier.fromNamespaceAndPath("cinema", "post/rim_glow"))
                .withShaderDefine("ADD")
                .withBindGroupLayout(BindGroupLayout.builder()
                        .withUniform("ShapeSampler", UniformType.COMBINED_IMAGE_SAMPLER)
                        .withUniform("SourceSampler", UniformType.COMBINED_IMAGE_SAMPLER)
                        .withUniform("NpcDepthSampler", UniformType.COMBINED_IMAGE_SAMPLER)
                        .withUniform("MainDepthSampler", UniformType.COMBINED_IMAGE_SAMPLER)
                        .build())
                .withColorTargetState(new ColorTargetState(Optional.of(BlendFunction.ADDITIVE), GpuFormat.RGBA8_UNORM, 7))
                .withPrimitiveTopology(PrimitiveTopology.TRIANGLES);
    }

    private static final RenderPipeline LOW_REVERSE = RenderPipelines.register(low("rim_glow_low_reverse", false).withShaderDefine("REVERSE").build());
    private static final RenderPipeline LOW_FORWARD = RenderPipelines.register(low("rim_glow_low_forward", false).build());
    private static final RenderPipeline LOW_REVERSE_COLOR = RenderPipelines.register(low("rim_glow_low_reverse_color", true).withShaderDefine("REVERSE").withShaderDefine("COLOR").build());
    private static final RenderPipeline LOW_FORWARD_COLOR = RenderPipelines.register(low("rim_glow_low_forward_color", true).withShaderDefine("COLOR").build());
    private static final RenderPipeline ADD_REVERSE = RenderPipelines.register(add("rim_glow_add_reverse").withShaderDefine("REVERSE").build());
    private static final RenderPipeline ADD_FORWARD = RenderPipelines.register(add("rim_glow_add_forward").build());

    // Copy of the target before the glow. Screenshots have another size, so they use their own
    private static TextureTarget mainSource;
    private static TextureTarget shotSource;
    private static TextureTarget half;   // Half-size glow for the preview
    private static boolean failed;

    /** Registers the pipelines by loading the class at startup */
    public static void init() {}

    static void close() {
        for (TextureTarget t : new TextureTarget[] {mainSource, shotSource, half}) {
            if (t != null) t.destroyBuffers();
        }
        mainSource = null;
        shotSource = null;
        half = null;
    }

    /** preview: during a camera capture, coarse: the live preview, at fewer pixels */
    static void draw(RenderTarget shape, RenderTarget npcDepth, RenderTarget sceneDepth, RenderTarget color, RenderTarget main,
                     boolean preview, boolean coarse) {
        if (failed || !npcDepth.hasDepth() || !sceneDepth.hasDepth() || !main.hasDepth()) return;
        try {
            if (coarse) {
                drawCoarse(shape, npcDepth, sceneDepth, color, main);
                return;
            }
            TextureTarget source = preview ? shotSource : mainSource;
            if (source == null) {
                source = new TextureTarget("Cinema rim glow", main.width, main.height,
                        main.getColorTexture().getFormat(), main.getDepthTexture().getFormat());
            } else if (source.width != main.width || source.height != main.height) {
                source.resize(main.width, main.height);
            }
            if (preview) shotSource = source;
            else mainSource = source;
            final TextureTarget before = source;
            before.copyColorFrom(main);
            try (RenderPass pass = RenderSystem.getDevice().createCommandEncoder().createRenderPass(
                    () -> "Cinema rim glow", main.getColorTextureView(), Optional.empty(), null, OptionalDouble.empty())) {
                boolean reverse = RimPass.reverseDepth();
                boolean colored = color != null && color.getColorTextureView() != null;
                pass.setPipeline(RenderSystem.getCompiledPipeline(colored ? (reverse ? REVERSE_COLOR : FORWARD_COLOR) : (reverse ? REVERSE : FORWARD)));
                RenderSystem.bindDefaultUniforms(pass);
                var nearest = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST);
                pass.setUniform("ShapeSampler", shape.getColorTextureView(), nearest);
                pass.setUniform("SourceSampler", before.getColorTextureView(), nearest);
                pass.setUniform("NpcDepthSampler", npcDepth.getDepthTextureView(), nearest);
                pass.setUniform("MainDepthSampler", sceneDepth.getDepthTextureView(), nearest);
                if (colored) pass.setUniform("ColorSampler", color.getColorTextureView(), nearest);
                pass.draw(3, 1, 0, 0);
            }
        } catch (RuntimeException e) {
            failed = true;   // Do not log it every frame
            Cinema.LOGGER.error("[Cinema] the rim glow failed and was turned off", e);
        }
    }

    private static void drawCoarse(RenderTarget shape, RenderTarget npcDepth, RenderTarget sceneDepth, RenderTarget color, RenderTarget main) {
        int w = Math.max(1, main.width / 2);
        int h = Math.max(1, main.height / 2);
        if (half == null) half = new TextureTarget("Cinema rim glow (half)", w, h, GpuFormat.RGBA8_UNORM, null);
        else if (half.width != w || half.height != h) half.resize(w, h);
        boolean reverse = RimPass.reverseDepth();
        boolean colored = color != null && color.getColorTextureView() != null;
        var nearest = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST);
        try (RenderPass pass = RenderSystem.getDevice().createCommandEncoder().createRenderPass(
                () -> "Cinema rim glow (half)", half.getColorTextureView(), Optional.of(new Vector4f(0.0F)), null, OptionalDouble.empty())) {
            pass.setPipeline(RenderSystem.getCompiledPipeline(colored ? (reverse ? LOW_REVERSE_COLOR : LOW_FORWARD_COLOR) : (reverse ? LOW_REVERSE : LOW_FORWARD)));
            RenderSystem.bindDefaultUniforms(pass);
            pass.setUniform("ShapeSampler", shape.getColorTextureView(), nearest);
            pass.setUniform("NpcDepthSampler", npcDepth.getDepthTextureView(), nearest);
            pass.setUniform("MainDepthSampler", sceneDepth.getDepthTextureView(), nearest);
            if (colored) pass.setUniform("ColorSampler", color.getColorTextureView(), nearest);
            pass.draw(3, 1, 0, 0);
        }
        try (RenderPass pass = RenderSystem.getDevice().createCommandEncoder().createRenderPass(
                () -> "Cinema rim glow (add)", main.getColorTextureView(), Optional.empty(), null, OptionalDouble.empty())) {
            pass.setPipeline(RenderSystem.getCompiledPipeline(reverse ? ADD_REVERSE : ADD_FORWARD));
            RenderSystem.bindDefaultUniforms(pass);
            pass.setUniform("ShapeSampler", shape.getColorTextureView(), nearest);
            pass.setUniform("SourceSampler", half.getColorTextureView(),
                    RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR));
            pass.setUniform("NpcDepthSampler", npcDepth.getDepthTextureView(), nearest);
            pass.setUniform("MainDepthSampler", sceneDepth.getDepthTextureView(), nearest);
            pass.draw(3, 1, 0, 0);
        }
    }
}
