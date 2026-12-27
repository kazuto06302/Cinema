package net.kztmc.mc.cinema.entity;

import com.mojang.blaze3d.pipeline.RenderTarget;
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

/**
 * リムライトをメインの画面に重ねる。NPCの深度(リムライトを塗ったときの深度)と、メインの画面の深度を比べて、
 * NPCの手前に別の物があって隠れている所には、重ねない(壁の向こうのNPCの縁が、透けて光らない)。
 */
public final class RimBlend {
    private RimBlend() {}

    private static RenderPipeline.Builder base(String name, boolean color) {
        return RenderPipeline.builder(RenderPipelines.GLOBALS_SNIPPET)
                .withLocation(Identifier.fromNamespaceAndPath("cinema", "pipeline/" + name))
                .withVertexShader("core/screenquad")
                .withFragmentShader(Identifier.fromNamespaceAndPath("cinema", "post/rim_blend"))
                .withBindGroupLayout(layout(color))
                .withPrimitiveTopology(PrimitiveTopology.TRIANGLES)
                .withColorTargetState(new ColorTargetState(Optional.of(BlendFunction.TRANSLUCENT), GpuFormat.RGBA8_UNORM, 7));
    }

    private static BindGroupLayout layout(boolean color) {
        BindGroupLayout.Builder b = BindGroupLayout.builder()
                .withUniform("RimSampler", UniformType.COMBINED_IMAGE_SAMPLER)
                .withUniform("NpcDepthSampler", UniformType.COMBINED_IMAGE_SAMPLER)
                .withUniform("MainDepthSampler", UniformType.COMBINED_IMAGE_SAMPLER);
        if (color) b.withUniform("ColorSampler", UniformType.COMBINED_IMAGE_SAMPLER);
        return b.build();
    }

    // 手前ほど深度が大きい(バニラの深度)ときと、小さいときと
    private static final RenderPipeline REVERSE = RenderPipelines.register(base("rim_blend_reverse", false).withShaderDefine("REVERSE").build());
    private static final RenderPipeline FORWARD = RenderPipelines.register(base("rim_blend_forward", false).build());
    // 縁に色をつけるとき(色を塗った描画先も読む)
    private static final RenderPipeline REVERSE_COLOR = RenderPipelines.register(base("rim_blend_reverse_color", true).withShaderDefine("REVERSE").withShaderDefine("COLOR").build());
    private static final RenderPipeline FORWARD_COLOR = RenderPipelines.register(base("rim_blend_forward_color", true).withShaderDefine("COLOR").build());

    private static boolean failed;
    private static boolean logged;

    /** 起動時に呼ぶ(クラスを読み込んで、パイプラインを登録する) */
    public static void init() {}

    /** rim(縁を出したリムライト。深度つき)を main に重ねる。深度が使えないときは、従来どおり、そのまま重ねる */
    public static void draw(RenderTarget rim, RenderTarget npcDepth, RenderTarget sceneDepth, RenderTarget color, RenderTarget main) {
        if (!logged) {
            logged = true;
            Cinema.LOGGER.info("[Cinema][Rim] depth blend: rim depth {}, main depth {}, reverse depth {}, failed {}",
                    rim.hasDepth(), main.hasDepth(), RimPass.reverseDepth(), failed);
        }
        if (failed || !rim.hasDepth() || !npcDepth.hasDepth() || !sceneDepth.hasDepth() || !main.hasDepth()) {
            rim.blitAndBlendToTexture(main.getColorTextureView(), main.getDepthTextureView());
            return;
        }
        try (RenderPass pass = RenderSystem.getDevice().createCommandEncoder().createRenderPass(
                () -> "Cinema rim blend", main.getColorTextureView(), Optional.empty(), null, OptionalDouble.empty())) {
            boolean reverse = RimPass.reverseDepth();
            boolean colored = color != null && color.getColorTextureView() != null;
            pass.setPipeline(RenderSystem.getCompiledPipeline(colored ? (reverse ? REVERSE_COLOR : FORWARD_COLOR) : (reverse ? REVERSE : FORWARD)));
            RenderSystem.bindDefaultUniforms(pass);
            pass.setUniform("RimSampler", rim.getColorTextureView(),
                    RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST));
            pass.setUniform("NpcDepthSampler", npcDepth.getDepthTextureView(),
                    RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST));
            pass.setUniform("MainDepthSampler", sceneDepth.getDepthTextureView(),
                    RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST));
            if (colored) {
                pass.setUniform("ColorSampler", color.getColorTextureView(),
                        RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST));
            }
            pass.draw(3, 1, 0, 0);
        } catch (RuntimeException e) {
            failed = true;   // 毎フレーム出続けないように、止めて、従来の重ね方に戻す
            Cinema.LOGGER.error("[Cinema] the rim light depth blend failed and was turned off", e);
            rim.blitAndBlendToTexture(main.getColorTextureView(), main.getDepthTextureView());
        }
    }
}
