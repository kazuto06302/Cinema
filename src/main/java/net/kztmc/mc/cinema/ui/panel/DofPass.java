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
import net.kztmc.mc.cinema.npc.CameraNpc;
import net.kztmc.mc.cinema.npc.NpcData;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MappableRingBuffer;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.resources.Identifier;

/**
 * 背景ぼかし(被写界深度、DoF)。定点カメラの映像(プレビュー・撮影)だけにかける。本画面には、かけない。
 * 手を描く前に深度が消されるので、レベルを描き終えた所で深度を控えておき(keepDepth)、
 * 映像ができたあとで、ピントから外れた所をぼかす(apply)。
 * シェーダーpackを使っている間は、Iris が深度の向きを戻す(手前が 0)ので、その向きで読む。
 */
public final class DofPass {
    private DofPass() {}

    private static final RenderPipeline PIPELINE = RenderPipelines.register(
            RenderPipeline.builder(RenderPipelines.GLOBALS_SNIPPET)
                    .withLocation(Identifier.fromNamespaceAndPath("cinema", "pipeline/dof"))
                    .withVertexShader("core/screenquad")
                    .withFragmentShader(Identifier.fromNamespaceAndPath("cinema", "post/dof"))
                    .withBindGroupLayout(BindGroupLayout.builder()
                            .withUniform("SourceSampler", UniformType.COMBINED_IMAGE_SAMPLER)
                            .withUniform("DepthSampler", UniformType.COMBINED_IMAGE_SAMPLER)
                            .withUniform("DofInfo", UniformType.UNIFORM_BUFFER)
                            .build())
                    .withColorTargetState(new ColorTargetState(Optional.empty(), GpuFormat.RGBA8_UNORM, 7))   // 合成せず、色だけ書き換える
                    .withPrimitiveTopology(PrimitiveTopology.TRIANGLES)
                    .build());

    private static TextureTarget color;   // ぼかす前の色
    private static TextureTarget depth;   // レベルを描き終えた所の深度
    private static boolean depthReady;
    private static MappableRingBuffer ubo;
    private static boolean failed;

    /** 起動時に呼ぶ(クラスを読み込んで、パイプラインを登録する) */
    public static void init() {}

    // このカメラの映像に、かけるか(切り抜きの撮影では、かけない)
    private static boolean wanted(NpcData d) {
        return !failed && d != null && CameraNpc.dof(d) && !CameraPreview.cutting();
    }

    /** レベルを描き終えた所(深度が残っているうち)で呼ぶ。カメラの撮影中でなければ、何もしない */
    public static void keepDepth(RenderTarget main) {
        if (!wanted(CameraPreview.capturing()) || main == null || !main.hasDepth()) return;
        try {
            if (depth == null) {
                depth = new TextureTarget("Cinema DoF depth", main.width, main.height, GpuFormat.RGBA8_UNORM,
                        main.getDepthTexture().getFormat());
            } else if (depth.width != main.width || depth.height != main.height) {
                depth.resize(main.width, main.height);
            }
            depth.copyDepthFrom(main);
            depthReady = true;
        } catch (RuntimeException e) {
            fail(e);
        }
    }

    /**
     * 撮った映像 target を、カメラ d の設定でぼかす。view は、カメラの比率の大きさ { 横, 縦 }。
     * シェーダー使用中のプレビューは、target に縦横に伸びて入っているので、ぼけの円は view の大きさで測る。
     */
    public static void apply(RenderTarget target, NpcData d, int[] view) {
        boolean ready = depthReady;
        depthReady = false;
        if (!ready || !wanted(d) || depth.width != target.width || depth.height != target.height) return;
        try {
            draw(target, d, view);
        } catch (RuntimeException e) {
            fail(e);
        }
    }

    private static void fail(RuntimeException e) {
        failed = true;   // 毎フレーム出続けないように、止める
        Cinema.LOGGER.error("[Cinema] the depth of field failed and was turned off", e);
    }

    private static void draw(RenderTarget target, NpcData d, int[] size) {
        if (color == null) {
            color = new TextureTarget("Cinema DoF color", target.width, target.height, target.getColorTexture().getFormat(), null);
        } else if (color.width != target.width || color.height != target.height) {
            color.resize(target.width, target.height);
        }
        color.copyColorFrom(target);

        if (ubo == null) {
            ubo = new MappableRingBuffer(() -> "Cinema DoF", GpuBuffer.USAGE_UNIFORM | GpuBuffer.USAGE_MAP_WRITE, 32);
        }
        float far = Minecraft.getInstance().gameRenderer.gameRenderState().levelRenderState.cameraRenderState.depthFar;
        // ぼけの半径は、映像の高さに対する割合(プレビューと撮影で、同じ見た目になる)。100% で高さの 2.5%
        float radius = CameraNpc.dofBlur(d) / 100f * 0.025f * size[1];
        float reverse = net.kztmc.mc.cinema.compat.ShaderControl.inUse() ? 0f : 1f;   // 深度の向き
        try (GpuBufferSlice.MappedView view = ubo.currentBuffer().map(false, true)) {
            Std140Builder.intoBuffer(view.data())
                    .putVec4(CameraNpc.dofFocus(d), CameraNpc.dofRange(d), radius, far)
                    .putVec4(1f / size[0], 1f / size[1], net.minecraft.client.Camera.PROJECTION_Z_NEAR, reverse);
        }
        try (RenderPass pass = RenderSystem.getDevice().createCommandEncoder().createRenderPass(
                () -> "Cinema DoF", target.getColorTextureView(), Optional.empty(), null, OptionalDouble.empty())) {
            pass.setPipeline(RenderSystem.getCompiledPipeline(PIPELINE));
            RenderSystem.bindDefaultUniforms(pass);
            pass.setUniform("DofInfo", ubo.currentBuffer());
            pass.setUniform("SourceSampler", color.getColorTextureView(),
                    RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR));
            pass.setUniform("DepthSampler", depth.getDepthTextureView(),
                    RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST));
            pass.draw(3, 1, 0, 0);
        }
        ubo.rotate();
    }
}
