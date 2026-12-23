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
import java.util.Optional;
import java.util.OptionalDouble;
import com.mojang.blaze3d.platform.Window;
import net.kztmc.mc.cinema.Cinema;
import net.kztmc.mc.cinema.ui.CinemaScreen;
import net.kztmc.mc.cinema.ui.panel.CameraPreview;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MappableRingBuffer;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.resources.Identifier;
import org.joml.Matrix4f;
import org.joml.Vector4f;

/**
 * 世界を描き終わった画面(Iris のパックを通したあと)に、面の向きごとの濃さで黒を重ねる。
 * 画素の面の向きは、深度バッファから、画素の位置を復元して、隣の画素との差(外積)で出す。
 * 向きは、カメラの回転でワールドの向きに直して、26方向(面・辺・角)のうち近いものの濃さを混ぜる。
 * 本画面と、カメラのプレビュー(撮影)の、どちらにも使う。
 */
public final class FaceOverlay {
    private FaceOverlay() {}

    private static final int UBO_SIZE = 64 + 64 + 16 + 16 * 7 + 16 + 16;   // 逆投影・向き・設定・向きごとの濃さ(vec4 が7つ)・カーソル・光らせる色

    // バニラの ENTITY_OUTLINE_BLIT と同じ作り(全画面の三角形、色だけ書く、アルファ合成)。起動時に登録する(あとからは、使えない)
    private static final RenderPipeline PIPELINE = RenderPipelines.register(
            RenderPipeline.builder(RenderPipelines.GLOBALS_SNIPPET)
                    .withLocation(Identifier.fromNamespaceAndPath("cinema", "pipeline/face_darkness"))
                    .withVertexShader("core/screenquad")
                    .withFragmentShader(Identifier.fromNamespaceAndPath("cinema", "post/face_darkness"))
                    .withBindGroupLayout(BindGroupLayout.builder()
                            .withUniform("DepthSampler", UniformType.COMBINED_IMAGE_SAMPLER)
                            .withUniform("ColorSampler", UniformType.COMBINED_IMAGE_SAMPLER)
                            .withUniform("NormalDepthSampler", UniformType.COMBINED_IMAGE_SAMPLER)
                            .withUniform("FaceInfo", UniformType.UNIFORM_BUFFER)
                            .build())
                    .withColorTargetState(new ColorTargetState(
                            Optional.of(BlendFunction.TRANSLUCENT), GpuFormat.RGBA8_UNORM, 7))
                    .withPrimitiveTopology(PrimitiveTopology.TRIANGLES)
                    .build());

    // 最後に描いたレベルのカメラ(本画面のあとも、プレビューのあとも、その直前のレベルの描画のもの)
    private static final Matrix4f projection = new Matrix4f();
    private static final Matrix4f viewRotation = new Matrix4f();
    private static float far = 256f;
    private static boolean captured;
    private static boolean failed;
    private static MappableRingBuffer ubo;
    private static TextureTarget colorCopy;   // NMS の色で判定するとき、描き終わった色を読むための写し(描画先は、同じパスで読めない)

    /** 起動時に呼ぶ(クラスを読み込んで、パイプラインを登録する) */
    public static void init() {}

    /** レベルの描画のたびに、そのカメラを控える */
    public static void capture(CameraRenderState camera) {
        if (camera == null || camera.projectionMatrix == null || camera.viewRotationMatrix == null) return;
        projection.set(camera.projectionMatrix);
        viewRotation.set(camera.viewRotationMatrix);
        far = camera.depthFar > 0f ? camera.depthFar : 256f;
        captured = true;
    }

    /** target に描かれたレベル(色と深度)の上に、面ごとの黒を重ねる */
    public static void apply(RenderTarget target) {
        if (failed || !captured || target == null || !target.hasDepth()) return;
        float[] cursor = cursor();   // 面の選択で光らせるときだけ、カーソルの位置が入る
        if (cursor == null && FaceLight.isDefault()) return;
        try {
            draw(target, cursor);
        } catch (RuntimeException e) {
            failed = true;   // 毎フレーム出続けないように、止める
            Cinema.LOGGER.error("[Cinema] the face darkness overlay failed and was turned off", e);
        }
    }

    /**
     * 面の選択で光らせるときの、カーソルの位置(0..1、下が 0)。光らせないときは null。
     * CinemaScreen を開いていて、カーソルが世界の上にあり、撮影(プレビュー)の最中ではないときだけ。
     */
    private static float[] cursor() {
        if (!FaceSelect.active || CameraPreview.capturing() != null) return null;
        Minecraft mc = Minecraft.getInstance();
        if (!(mc.gui.screen() instanceof CinemaScreen screen) || !screen.cursorOverWorld()) return null;
        Window window = mc.getWindow();
        float u = (float) (mc.mouseHandler.getScaledXPos(window) / window.getGuiScaledWidth());
        float v = 1f - (float) (mc.mouseHandler.getScaledYPos(window) / window.getGuiScaledHeight());
        if (u < 0f || u > 1f || v < 0f || v > 1f) return null;
        return new float[] {u, v};
    }

    /** 面の選択で、正確な向き(NormalBuffer)が要るか(NormalPassMixin が、法線を描く前に聞く) */
    static boolean wantsExact() {
        return !failed && FaceSelect.active && FaceSelect.exact && cursor() != null;
    }

    private static void draw(RenderTarget target, float[] cursor) {
        Matrix4f inverseProjection = new Matrix4f(projection).invert();
        Matrix4f toWorld = new Matrix4f(viewRotation).invert();

        // 深度の値の決まり方(-1..1 を 0..1 に直して保存するか、そのまま 0..1 か)は、投影行列から判断する
        Vector4f nearPoint = projection.transform(new Vector4f(0f, 0f, -0.05f, 1f));
        boolean remap = nearPoint.z / nearPoint.w < -0.5f;
        Vector4f farPoint = projection.transform(new Vector4f(0f, 0f, -far, 1f));
        float ndcFar = farPoint.z / farPoint.w;
        float skyDepth = remap ? ndcFar * 0.5f + 0.5f : ndcFar;   // 空(何も描かれていない)の深度

        if (ubo == null) {
            ubo = new MappableRingBuffer(() -> "Cinema face darkness",
                    GpuBuffer.USAGE_UNIFORM | GpuBuffer.USAGE_MAP_WRITE, UBO_SIZE);
        }
        // 向きの判定の仕方: 2 = 法線を描いた色(正確)/ 1 = NMS の色 / 0 = 深度
        boolean exact = cursor != null && FaceSelect.exact && NormalBuffer.available(target.width, target.height);
        boolean useColor = !exact && cursor != null && FaceSelect.byColor;
        float mode = exact ? 2f : useColor ? 1f : 0f;
        if (useColor) {
            if (colorCopy == null) {
                colorCopy = new TextureTarget("Cinema face colour", target.width, target.height,
                        target.getColorTexture().getFormat(), target.getDepthTexture().getFormat());
            } else if (colorCopy.width != target.width || colorCopy.height != target.height) {
                colorCopy.resize(target.width, target.height);
            }
            colorCopy.copyColorFrom(target);   // パスを開く前に写す
        }

        try (GpuBufferSlice.MappedView view = ubo.currentBuffer().map(false, true)) {
            Std140Builder b = Std140Builder.intoBuffer(view.data())
                    .putMat4f(inverseProjection)
                    .putMat4f(toWorld)
                    .putVec4(remap ? 1f : 0f, skyDepth, mode, 0f);
            float[] a = FaceLight.all();
            for (int i = 0; i < 28; i += 4) {
                b.putVec4(i < a.length ? a[i] : 0f, i + 1 < a.length ? a[i + 1] : 0f,
                        i + 2 < a.length ? a[i + 2] : 0f, i + 3 < a.length ? a[i + 3] : 0f);
            }
            float inner = (float) Math.cos(Math.toRadians(FaceSelect.tolerance));
            float outer = (float) Math.cos(Math.toRadians(Math.min(89f, FaceSelect.tolerance + FaceSelect.SOFT)));
            b.putVec4(cursor != null ? cursor[0] : 0f, cursor != null ? cursor[1] : 0f, inner, outer);
            b.putVec4(0.15f, 0.85f, 1.0f, cursor != null ? 0.55f : 0f);   // 光らせる色(水色)
        }

        try (RenderPass pass = RenderSystem.getDevice().createCommandEncoder().createRenderPass(
                () -> "Cinema face darkness", target.getColorTextureView(), Optional.empty(), null, OptionalDouble.empty())) {
            pass.setPipeline(RenderSystem.getCompiledPipeline(PIPELINE));
            RenderSystem.bindDefaultUniforms(pass);
            pass.setUniform("FaceInfo", ubo.currentBuffer());
            pass.setUniform("DepthSampler", target.getDepthTextureView(),
                    RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST));
            // 色は、NMS の色で判定するときだけ読む(読まないときは、使わない見せかけとして、深度を渡す)
            pass.setUniform("ColorSampler", exact ? NormalBuffer.colorView() : useColor ? colorCopy.getColorTextureView() : target.getDepthTextureView(),
                    RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST));
            // 法線を描いたときの深度(正確な向きのときだけ使う。使わないときは、見せかけとして、画面の深度を渡す)
            pass.setUniform("NormalDepthSampler", exact ? NormalBuffer.depthView() : target.getDepthTextureView(),
                    RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST));
            pass.draw(3, 1, 0, 0);
        }
        ubo.rotate();
    }
}
