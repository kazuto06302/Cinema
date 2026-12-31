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
import com.mojang.renderpearl.api.pipeline.BlendFactor;
import com.mojang.renderpearl.api.pipeline.BlendFunction;
import com.mojang.renderpearl.api.pipeline.ColorTargetState;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import com.mojang.renderpearl.api.pipeline.UniformType;
import com.mojang.renderpearl.api.textures.FilterMode;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.function.Consumer;
import net.kztmc.mc.cinema.Cinema;
import net.kztmc.mc.cinema.ui.panel.CameraPreview;
import net.minecraft.client.renderer.MappableRingBuffer;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.resources.Identifier;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector4f;

/**
 * 面の上の線(FaceLines)に沿って、影(黒)か光(明るさ)を重ねる。FaceOverlay の描画のあとに、同じ画面に重ねる。
 * 画素の面の向きと位置を、シェーダー(face_line.fsh)で出して、線のある面の上で、線からの距離に応じて濃さを決める。
 * 線を引くときの、カーソルの下の面の向きと位置の読み取り(PICK)も、このシェーダーでする。
 */
public final class FaceLineOverlay {
    private FaceLineOverlay() {}

    private static final int UBO_SIZE = 64 * 4 + 16 + 16 + 16 * FaceLines.MAX * 6;
    private static final int PICK_FLOATS = 13;

    private static RenderPipeline.Builder base(String name) {
        return RenderPipeline.builder(RenderPipelines.GLOBALS_SNIPPET)
                .withLocation(Identifier.fromNamespaceAndPath("cinema", "pipeline/" + name))
                .withVertexShader("core/screenquad")
                .withFragmentShader(Identifier.fromNamespaceAndPath("cinema", "post/face_line"))
                .withBindGroupLayout(BindGroupLayout.builder()
                        .withUniform("DepthSampler", UniformType.COMBINED_IMAGE_SAMPLER)
                        .withUniform("ColorSampler", UniformType.COMBINED_IMAGE_SAMPLER)
                        .withUniform("NormalDepthSampler", UniformType.COMBINED_IMAGE_SAMPLER)
                        .withUniform("LineInfo", UniformType.UNIFORM_BUFFER)
                        .build())
                .withPrimitiveTopology(PrimitiveTopology.TRIANGLES);
    }

    // 影: 黒をアルファ合成
    private static final RenderPipeline DARK = RenderPipelines.register(base("face_line_dark")
            .withColorTargetState(new ColorTargetState(Optional.of(BlendFunction.TRANSLUCENT), GpuFormat.RGBA8_UNORM, 7))
            .build());

    // 光: 画面の色に (1 + 上げ幅) をかける(FaceOverlay の明るくする描画と同じ)
    private static final RenderPipeline BRIGHT = RenderPipelines.register(base("face_line_bright")
            .withShaderDefine("BRIGHT")
            .withColorTargetState(new ColorTargetState(
                    Optional.of(new BlendFunction(BlendFactor.DST_COLOR, BlendFactor.ONE, BlendFactor.ZERO, BlendFactor.ONE)),
                    GpuFormat.RGBA8_UNORM, 7))
            .build());

    // 目印: 線を引くモード中の、点の位置の丸
    private static final RenderPipeline MARKER = RenderPipelines.register(base("face_line_marker")
            .withShaderDefine("MARKER")
            .withColorTargetState(new ColorTargetState(Optional.of(BlendFunction.TRANSLUCENT), GpuFormat.RGBA8_UNORM, 7))
            .build());

    // 読み取り: 向きと位置を、float のビットのまま、6 画素に書く
    private static final RenderPipeline PICK = RenderPipelines.register(base("face_line_pick")
            .withShaderDefine("PICK")
            .withColorTargetState(new ColorTargetState(Optional.empty(), GpuFormat.RGBA8_UNORM, ColorTargetState.WRITE_ALL))
            .build());

    private static MappableRingBuffer ubo;
    private static TextureTarget pickTarget;
    private static boolean failed;

    // 頼まれた読み取り(次の描画で、まとめてする)
    private static float pendingU, pendingV;
    private static Consumer<double[]> pendingCb;
    private static long pendingAt;

    /** 起動時に呼ぶ(クラスを読み込んで、パイプラインを登録する) */
    public static void init() {}

    public static boolean hasPending() {
        return pendingCb != null && System.currentTimeMillis() - pendingAt <= 1000;
    }

    /**
     * 画素 (u, v)(0..1、下が 0)の面の向きと位置の読み取りを頼む。次の描画のあと、cb に、
     * {向き x, y, z(ワールド、長さ1)、位置 x, y, z(ワールド)} を渡す。向きが信頼できないときは null。頼めなければ false。
     */
    public static boolean requestPick(float u, float v, Consumer<double[]> cb) {
        if (failed) return false;
        pendingU = u;
        pendingV = v;
        pendingCb = cb;
        pendingAt = System.currentTimeMillis();
        return true;
    }

    /** 線を重ねる(線がなく、読み取りの頼みもなければ、何もしない) */
    static void draw(RenderTarget target, Matrix4f inverseProjection, Matrix4f toWorld, boolean remap, float skyDepth,
                     float mode, boolean exact, Vec3 camera) {
        boolean pick = hasPending();
        if (pendingCb != null && !pick) pendingCb = null;   // 古い頼みは、捨てる
        // 線の影・光は本物の線だけ。目印は、そのあとに、引きかけの線(1点目だけ)も足す
        final int effects = Math.min(FaceLines.MAX, FaceLines.all().size());
        java.util.List<FaceLines.Line> lines = new java.util.ArrayList<>(FaceLines.all());
        FaceLines.Line open = FaceLines.pending;
        if (open != null && lines.size() < FaceLines.MAX) lines.add(open);
        final boolean onScreen = FaceLines.drawMode && CameraPreview.capturing() == null;   // 目印は、プレビュー・撮影には出さない
        final int markers = onScreen ? lines.size() : 0;
        final boolean choosing = onScreen && open != null && lines.contains(open);   // 2点目を選んでいる
        if (failed || ((effects == 0 && markers == 0) && !pick)) return;
        try {
            if (ubo == null) {
                ubo = new MappableRingBuffer(() -> "Cinema face lines",
                        GpuBuffer.USAGE_UNIFORM | GpuBuffer.USAGE_MAP_WRITE, UBO_SIZE);
            }
            int n = Math.min(FaceLines.MAX, lines.size());   // UBO に入れる線の数(本物 + 引きかけ)
            try (GpuBufferSlice.MappedView view = ubo.currentBuffer().map(false, true)) {
                Std140Builder b = Std140Builder.intoBuffer(view.data())
                        .putMat4f(inverseProjection)
                        .putMat4f(toWorld)
                        .putMat4f(new Matrix4f(inverseProjection).invert())
                        .putMat4f(new Matrix4f(toWorld).invert())
                        .putVec4(remap ? 1f : 0f, skyDepth, mode, (float) effects)
                        .putVec4(pick ? pendingU : 0f, pick ? pendingV : 0f, (float) markers, choosing ? 1f : 0f);
                for (int i = 0; i < FaceLines.MAX; i++) {   // 面の向きと、-u 側の縁
                    FaceLines.Line l = i < n ? lines.get(i) : null;
                    b.putVec4(l == null ? 0f : l.nx, l == null ? 0f : l.ny, l == null ? 0f : l.nz, l == null ? 0f : l.e0);
                }
                for (int i = 0; i < FaceLines.MAX; i++) {   // 面の上の横方向と、+u 側の縁
                    FaceLines.Line l = i < n ? lines.get(i) : null;
                    b.putVec4(l == null ? 0f : l.ux, l == null ? 0f : l.uy, l == null ? 0f : l.uz, l == null ? 0f : l.e1);
                }
                for (int i = 0; i < FaceLines.MAX; i++) {   // 基準点(カメラからの相対)と、-v 側の縁
                    FaceLines.Line l = i < n ? lines.get(i) : null;
                    b.putVec4(l == null ? 0f : (float) (l.ox - camera.x), l == null ? 0f : (float) (l.oy - camera.y),
                            l == null ? 0f : (float) (l.oz - camera.z), l == null ? 0f : l.f0);
                }
                for (int i = 0; i < FaceLines.MAX; i++) {   // +v 側の縁・ぼかし・影の濃さ・光の上げ幅
                    FaceLines.Line l = i < n ? lines.get(i) : null;
                    b.putVec4(l == null ? 0f : l.f1, l == null ? 0f : l.blur, l == null ? 0f : l.dark(), l == null ? 0f : l.gain());
                }
                for (int i = 0; i < FaceLines.MAX; i++) {   // 1点目
                    FaceLines.Line l = i < n ? lines.get(i) : null;
                    b.putVec4(l == null ? 0f : (float) (l.ax - camera.x), l == null ? 0f : (float) (l.ay - camera.y),
                            l == null ? 0f : (float) (l.az - camera.z), 0f);
                }
                for (int i = 0; i < FaceLines.MAX; i++) {   // 2点目(引きかけの線は、カーソルの下の候補)
                    FaceLines.Line l = i < n ? lines.get(i) : null;
                    double[] q = l == null ? null : (l == open ? FaceLines.preview : new double[] {l.bx, l.by, l.bz});
                    b.putVec4(q == null ? 0f : (float) (q[0] - camera.x), q == null ? 0f : (float) (q[1] - camera.y),
                            q == null ? 0f : (float) (q[2] - camera.z), q == null ? 0f : 1f);
                }
            }
            if (effects > 0) {
                drawPass(target, BRIGHT, exact);   // 光(影より先)。1点目の後ろは明暗が反転するので、影だけの線でも描く
                drawPass(target, DARK, exact);
            }
            if (markers > 0) drawPass(target, MARKER, exact);
            if (pick) {
                Consumer<double[]> cb = pendingCb;
                pendingCb = null;
                readPick(target, exact, cb, camera);
            }
            ubo.rotate();
        } catch (RuntimeException e) {
            failed = true;   // 毎フレーム出続けないように、止める
            Cinema.LOGGER.error("[Cinema] the face line overlay failed and was turned off", e);
            Consumer<double[]> cb = pendingCb;
            pendingCb = null;
            if (cb != null) cb.accept(null);
        }
    }

    private static void bind(RenderPass pass, RenderTarget target, boolean exact) {
        pass.setUniform("LineInfo", ubo.currentBuffer());
        pass.setUniform("DepthSampler", target.getDepthTextureView(),
                RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST));
        pass.setUniform("ColorSampler", exact ? NormalBuffer.colorView() : target.getDepthTextureView(),
                RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST));
        pass.setUniform("NormalDepthSampler", exact ? NormalBuffer.depthView() : target.getDepthTextureView(),
                RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST));
    }

    private static void drawPass(RenderTarget target, RenderPipeline pipeline, boolean exact) {
        try (RenderPass pass = RenderSystem.getDevice().createCommandEncoder().createRenderPass(
                () -> "Cinema face lines", target.getColorTextureView(), Optional.empty(), null, OptionalDouble.empty())) {
            pass.setPipeline(RenderSystem.getCompiledPipeline(pipeline));
            RenderSystem.bindDefaultUniforms(pass);
            bind(pass, target, exact);
            pass.draw(3, 1, 0, 0);
        }
    }

    // 向きと位置を 6 画素に書いて、読み出す
    private static void readPick(RenderTarget target, boolean exact, Consumer<double[]> cb, Vec3 camera) {
        if (pickTarget == null) pickTarget = new TextureTarget("Cinema face line pick", PICK_FLOATS, 1, GpuFormat.RGBA8_UNORM, null);
        final TextureTarget t = pickTarget;
        try (RenderPass pass = RenderSystem.getDevice().createCommandEncoder().createRenderPass(
                () -> "Cinema face line pick", t.getColorTextureView(), Optional.of(new Vector4f(0f)), null, OptionalDouble.empty())) {
            pass.setPipeline(RenderSystem.getCompiledPipeline(PICK));
            RenderSystem.bindDefaultUniforms(pass);
            bind(pass, target, exact);
            pass.draw(3, 1, 0, 0);
        }
        final GpuBuffer buffer = RenderSystem.getDevice().createBuffer(
                () -> "Cinema face line pick", GpuBuffer.USAGE_MAP_READ | GpuBuffer.USAGE_COPY_DST, (long) PICK_FLOATS * 4L);
        final double cx = camera.x, cy = camera.y, cz = camera.z;
        RenderSystem.getDevice().createCommandEncoder().copyTextureToBuffer(t.getColorTexture(), buffer, 0L, () -> {
            double[] result = null;
            try (GpuBufferSlice.MappedView view = buffer.map(true, false)) {
                float[] v = new float[PICK_FLOATS];
                for (int i = 0; i < PICK_FLOATS; i++) {
                    int o = i * 4;
                    int bits = (view.data().get(o) & 0xFF) | (view.data().get(o + 1) & 0xFF) << 8
                            | (view.data().get(o + 2) & 0xFF) << 16 | (view.data().get(o + 3) & 0xFF) << 24;
                    v[i] = Float.intBitsToFloat(bits);
                }
                double len = Math.sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2]);
                if (len > 0.5 && len < 1.5 && !Float.isNaN(v[3]) && !Float.isInfinite(v[3])) {
                    result = new double[PICK_FLOATS];
                    for (int i = 0; i < PICK_FLOATS; i++) result[i] = v[i];
                    result[0] = v[0] / len;
                    result[1] = v[1] / len;
                    result[2] = v[2] / len;
                    result[3] = v[3] + cx;
                    result[4] = v[4] + cy;
                    result[5] = v[5] + cz;
                }
            } catch (RuntimeException e) {
                Cinema.LOGGER.warn("[Cinema][Line] could not read the face under the cursor", e);
            } finally {
                buffer.close();
            }
            cb.accept(result);
        }, 0, 0, 0, PICK_FLOATS, 1);
    }
}
