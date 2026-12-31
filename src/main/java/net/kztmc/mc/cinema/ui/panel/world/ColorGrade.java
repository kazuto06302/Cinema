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
import java.util.Map;
import java.util.Optional;
import java.util.OptionalDouble;
import net.kztmc.mc.cinema.Cinema;
import net.minecraft.client.renderer.MappableRingBuffer;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.resources.Identifier;

/**
 * 画面全体の色の調整(明るさ・彩度・輝度・色相・トーンカーブ)。世界を描き終えた画面(手を描く前)の色を、まるごと変える。
 * 本画面にも、カメラのプレビュー(撮影)にも、効く。どれも 0 なら、何もしない。
 * 色は、描画先に書きながら読めないので、コピーを読んで、元の描画先に書き戻す。
 */
public final class ColorGrade {
    private ColorGrade() {}

    /** 明るさ(-1..1)。色全体に (1 + 値) をかける。-1 で真っ黒、1 で2倍 */
    public static float brightness;
    /** 彩度(-1..1)。色味の大きさに (1 + 値) をかける。-1 で白黒、1 で2倍 */
    public static float saturation;
    /** 輝度(-1..1)。明暗の成分(色味は、そのまま)に、値の半分を足す */
    public static float luminance;
    /** 色相(度、-180..180)。色味を回す */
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
                    .withColorTargetState(new ColorTargetState(Optional.empty(), GpuFormat.RGBA8_UNORM, 7))   // 合成せず、色だけ書き換える
                    .withPrimitiveTopology(PrimitiveTopology.TRIANGLES)
                    .build());

    private static final Map<Long, TextureTarget> COPIES = new HashMap<>();
    /** 明るさなどの vec4(16) + 点の数の vec4(16) + 点の vec4 × (4 チャンネル × MAX_POINTS) */
    private static final int UBO_SIZE = 32 + ToneCurve.CHANNELS * ToneCurve.MAX_POINTS * 16;
    private static MappableRingBuffer ubo;
    private static boolean failed;

    /** 起動時に呼ぶ(クラスを読み込んで、パイプラインを登録する) */
    public static void init() {}

    /** 描画先を手放す(次に使うとき、作り直す) */
    public static void release() {
        for (TextureTarget t : COPIES.values()) t.destroyBuffers();
        COPIES.clear();
    }

    /** target に描かれたレベルの色を、調整する */
    public static void apply(RenderTarget target) {
        if (failed || (isDefault() && ToneCurve.isDefault()) || target == null || target.width <= 0 || target.height <= 0) return;
        try {
            draw(target);
        } catch (RuntimeException e) {
            failed = true;   // 毎フレーム出続けないように、止める
            Cinema.LOGGER.error("[Cinema] the color adjustment failed and was turned off", e);
        }
    }

    private static void draw(RenderTarget target) {
        long key = (long) target.width << 32 | target.height;
        TextureTarget copy = COPIES.get(key);
        if (copy == null) {
            if (COPIES.size() >= 3) {   // 使われなくなった大きさを捨てる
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
            // トーンカーブ: 点の数(RGB, R, G, B)と、点(チャンネルごとに MAX_POINTS 個。足りない分は 0)
            b.putVec4(ToneCurve.points(0).size(), ToneCurve.points(1).size(),
                    ToneCurve.points(2).size(), ToneCurve.points(3).size());
            for (int c = 0; c < ToneCurve.CHANNELS; c++) {
                java.util.List<float[]> pts = ToneCurve.points(c);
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
