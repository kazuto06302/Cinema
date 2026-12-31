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
 * シェーダーパックを使っているときの、単色の空と、自分の画像の空。パックは、貼った画像にも自分の加工(地平線を黒くする、霧、
 * 色調整)をかけるので、描き終えた映像の「何も描かれていない所」に、画像(単色は 1x1)を描き直す。
 * ガラスなどの後ろの空にも出す(パックが黒くした空が、ガラス越しに残らないように。GlassLayer)。
 * 本画面と、カメラのプレビュー(撮影)の、どちらにも使う。深度は、レベルを描き終えた所で控える(keepDepth)。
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
                    .withColorTargetState(new ColorTargetState(Optional.of(BlendFunction.TRANSLUCENT), GpuFormat.RGBA8_UNORM, 7))   // 画像の透明な所は、下の空が見える
                    .withPrimitiveTopology(PrimitiveTopology.TRIANGLES)
                    .build());

    // 大きさごとの深度(本画面とプレビューで大きさが違うので、毎回の作り直しを避ける)
    private static final Map<Long, TextureTarget> DEPTHS = new HashMap<>();
    private static TextureTarget depth;   // 直前に控えた深度
    private static boolean depthReady;
    private static MappableRingBuffer ubo;
    private static boolean failed;

    /** 起動時に呼ぶ(クラスを読み込んで、パイプラインを登録する) */
    public static void init() {}

    /** 描画先を手放す(次に使うとき、作り直す) */
    public static void release() {
        for (TextureTarget t : DEPTHS.values()) t.destroyBuffers();
        DEPTHS.clear();
        depth = null;
        depthReady = false;
    }

    /** いま、描き直すか(単色か画像の空がオンで、シェーダーパックを使っている) */
    public static boolean active() {
        return !failed && CustomSky.active() && ShaderControl.inUse();
    }

    /** レベルを描き終えた所(深度が残っているうち)で呼ぶ */
    public static void keepDepth(RenderTarget main) {
        depthReady = false;
        if (!active() || main == null || !main.hasDepth()) return;
        try {
            long key = (long) main.width << 32 | main.height;
            depth = DEPTHS.get(key);
            if (depth == null) {
                if (DEPTHS.size() >= 3) {   // 使われなくなった大きさを捨てる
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
     * 描き終えた映像 target の、空の所に描き直す。
     * 色調整の前後で2回呼ぶ: 単色はあと(指定どおりの色にする)、画像は前(ほかの画面と同じように、色調整をかける)。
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
        failed = true;   // 毎フレーム出続けないように、止める
        Cinema.LOGGER.error("[Cinema] the solid sky overlay failed and was turned off", e);
    }
}
