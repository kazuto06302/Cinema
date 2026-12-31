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
import net.kztmc.mc.cinema.Dev;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.resources.Identifier;

/**
 * Blends the rim light onto the main target.
 * Compares the depth of the NPC with the scene, so the rim does not shine through walls.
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

    // REVERSE: closer is larger, as in vanilla. FORWARD: closer is smaller
    private static final RenderPipeline REVERSE = RenderPipelines.register(base("rim_blend_reverse", false).withShaderDefine("REVERSE").build());
    private static final RenderPipeline FORWARD = RenderPipelines.register(base("rim_blend_forward", false).build());
    // With a colored rim, which also reads the color target
    private static final RenderPipeline REVERSE_COLOR = RenderPipelines.register(base("rim_blend_reverse_color", true).withShaderDefine("REVERSE").withShaderDefine("COLOR").build());
    private static final RenderPipeline FORWARD_COLOR = RenderPipelines.register(base("rim_blend_forward_color", true).withShaderDefine("COLOR").build());

    private static boolean failed;
    private static boolean logged;

    /** Registers the pipelines by loading the class at startup */
    public static void init() {}

    /** rim: the rim light with its depth. Without usable depth it is blended without a depth test */
    public static void draw(RenderTarget rim, RenderTarget npcDepth, RenderTarget sceneDepth, RenderTarget color, RenderTarget main) {
        if (Dev.on() && !logged) {
            logged = true;
            Dev.log("Rim", "depth blend: rim depth {}, main depth {}, reverse depth {}, failed {}",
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
            failed = true;   // Do not log it every frame, just fall back to blending without depth
            Cinema.LOGGER.error("[Cinema] the rim light depth blend failed and was turned off", e);
            rim.blitAndBlendToTexture(main.getColorTextureView(), main.getDepthTextureView());
        }
    }
}
