package net.kztmc.mc.cinema.entity;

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
import java.util.Optional;
import java.util.OptionalDouble;
import net.kztmc.mc.cinema.Cinema;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.resources.Identifier;

/**
 * リムライトの「光の広がり」を、メインの画面に足す。画面の色に足し算するので、足す前の画面を控えてから描く。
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

    private static TextureTarget source;   // 足す前の画面
    private static boolean failed;

    /** 起動時に呼ぶ(クラスを読み込んで、パイプラインを登録する) */
    public static void init() {}

    static void draw(RenderTarget shape, RenderTarget npcDepth, RenderTarget sceneDepth, RenderTarget color, RenderTarget main) {
        if (failed || !npcDepth.hasDepth() || !sceneDepth.hasDepth() || !main.hasDepth()) return;
        try {
            if (source == null) {
                source = new TextureTarget("Cinema rim glow", main.width, main.height,
                        main.getColorTexture().getFormat(), main.getDepthTexture().getFormat());
            } else if (source.width != main.width || source.height != main.height) {
                source.resize(main.width, main.height);
            }
            source.copyColorFrom(main);
            try (RenderPass pass = RenderSystem.getDevice().createCommandEncoder().createRenderPass(
                    () -> "Cinema rim glow", main.getColorTextureView(), Optional.empty(), null, OptionalDouble.empty())) {
                boolean reverse = RimPass.reverseDepth();
                boolean colored = color != null && color.getColorTextureView() != null;
                pass.setPipeline(RenderSystem.getCompiledPipeline(colored ? (reverse ? REVERSE_COLOR : FORWARD_COLOR) : (reverse ? REVERSE : FORWARD)));
                RenderSystem.bindDefaultUniforms(pass);
                var nearest = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST);
                pass.setUniform("ShapeSampler", shape.getColorTextureView(), nearest);
                pass.setUniform("SourceSampler", source.getColorTextureView(), nearest);
                pass.setUniform("NpcDepthSampler", npcDepth.getDepthTextureView(), nearest);
                pass.setUniform("MainDepthSampler", sceneDepth.getDepthTextureView(), nearest);
                if (colored) pass.setUniform("ColorSampler", color.getColorTextureView(), nearest);
                pass.draw(3, 1, 0, 0);
            }
        } catch (RuntimeException e) {
            failed = true;   // 毎フレーム出続けないように、止める
            Cinema.LOGGER.error("[Cinema] the rim glow failed and was turned off", e);
        }
    }
}
