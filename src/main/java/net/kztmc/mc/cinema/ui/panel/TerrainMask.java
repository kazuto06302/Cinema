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
import java.util.Optional;
import java.util.OptionalDouble;
import net.kztmc.mc.cinema.Cinema;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.resources.Identifier;

/**
 * cut の地形だけの撮影で、空の所を透明にするための型(地形のある画素が白、空は 0)。
 * 空は深度を書かないので、レベルを描き終えた所の深度から作る。
 */
public final class TerrainMask {
    private TerrainMask() {}

    private static final RenderPipeline PIPELINE = RenderPipelines.register(
            RenderPipeline.builder(RenderPipelines.GLOBALS_SNIPPET)
                    .withLocation(Identifier.fromNamespaceAndPath("cinema", "pipeline/terrain_mask"))
                    .withVertexShader("core/screenquad")
                    .withFragmentShader(Identifier.fromNamespaceAndPath("cinema", "post/terrain_mask"))
                    .withBindGroupLayout(BindGroupLayout.builder()
                            .withUniform("DepthSampler", UniformType.COMBINED_IMAGE_SAMPLER)
                            .build())
                    .withColorTargetState(new ColorTargetState(Optional.empty(), GpuFormat.RGBA8_UNORM, ColorTargetState.WRITE_ALL))
                    .withPrimitiveTopology(PrimitiveTopology.TRIANGLES)
                    .build());

    private static TextureTarget mask;
    private static boolean ready;

    /** 起動時に呼ぶ(クラスを読み込んで、パイプラインを登録する) */
    public static void init() {}

    /** レベルを描き終えた所(深度が残っているうち)で呼ぶ。地形だけの撮影中でなければ、何もしない */
    public static void capture(RenderTarget main) {
        if (!CameraPreview.cuttingTerrain()) return;
        ready = false;
        if (main == null || !main.hasDepth()) return;
        try {
            if (mask == null) {
                mask = new TextureTarget("Cinema terrain mask", main.width, main.height, GpuFormat.RGBA8_UNORM, null);
            } else if (mask.width != main.width || mask.height != main.height) {
                mask.resize(main.width, main.height);
            }
            try (RenderPass pass = RenderSystem.getDevice().createCommandEncoder().createRenderPass(
                    () -> "Cinema terrain mask", mask.getColorTextureView(), Optional.empty(), null, OptionalDouble.empty())) {
                pass.setPipeline(RenderSystem.getCompiledPipeline(PIPELINE));
                RenderSystem.bindDefaultUniforms(pass);
                pass.setUniform("DepthSampler", main.getDepthTextureView(),
                        RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST));
                pass.draw(3, 1, 0, 0);
            }
            ready = true;
        } catch (RuntimeException e) {
            Cinema.LOGGER.error("[Cinema] could not make the terrain mask", e);
        }
    }

    /** いまの撮影の型。作れなかったときは null */
    public static RenderTarget target() {
        return ready ? mask : null;
    }
}
