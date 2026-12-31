package net.kztmc.mc.cinema.ui.panel.world;

import com.mojang.blaze3d.buffers.Std140Builder;
import com.mojang.blaze3d.pipeline.RenderTarget;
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
import com.mojang.blaze3d.platform.Window;
import net.kztmc.mc.cinema.Cinema;
import net.kztmc.mc.cinema.ui.CinemaScreen;
import net.kztmc.mc.cinema.ui.panel.CameraPreview;
import net.kztmc.mc.cinema.ui.panel.UiSounds;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MappableRingBuffer;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvents;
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

    private static final int UBO_SIZE = 64 + 64 + 16 + 16 * FaceRules.MAX + 16 + 16 + 16 * FaceRules.MAX;   // 逆投影・向き・設定・ルール(vec4 が MAX 個)・カーソル・光らせる色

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

    // 明るくする描画: 画面の色に (1 + 上げ幅) をかける(結果 = 元の色 * 出す色 + 元の色)。黒の描画の前に、別に描く。BRIGHT を定義して、同じシェーダーを使う
    private static final RenderPipeline PIPELINE_BRIGHT = RenderPipelines.register(
            RenderPipeline.builder(RenderPipelines.GLOBALS_SNIPPET)
                    .withLocation(Identifier.fromNamespaceAndPath("cinema", "pipeline/face_brighten"))
                    .withVertexShader("core/screenquad")
                    .withFragmentShader(Identifier.fromNamespaceAndPath("cinema", "post/face_darkness"))
                    .withShaderDefine("BRIGHT")
                    .withBindGroupLayout(BindGroupLayout.builder()
                            .withUniform("DepthSampler", UniformType.COMBINED_IMAGE_SAMPLER)
                            .withUniform("ColorSampler", UniformType.COMBINED_IMAGE_SAMPLER)
                            .withUniform("NormalDepthSampler", UniformType.COMBINED_IMAGE_SAMPLER)
                            .withUniform("FaceInfo", UniformType.UNIFORM_BUFFER)
                            .build())
                    .withColorTargetState(new ColorTargetState(
                            Optional.of(new BlendFunction(BlendFactor.DST_COLOR, BlendFactor.ONE, BlendFactor.ZERO, BlendFactor.ONE)),
                            GpuFormat.RGBA8_UNORM, 7))
                    .withPrimitiveTopology(PrimitiveTopology.TRIANGLES)
                    .build());

    // 最後に描いたレベルのカメラ(本画面のあとも、プレビューのあとも、その直前のレベルの描画のもの)
    private static final Matrix4f projection = new Matrix4f();
    private static final Matrix4f viewRotation = new Matrix4f();
    private static float far = 256f;
    private static net.minecraft.world.phys.Vec3 cameraPos = net.minecraft.world.phys.Vec3.ZERO;   // 最後に描いたレベルのカメラの位置(ワールド)
    private static boolean captured;
    private static boolean failed;
    private static int previewLogs;
    private static MappableRingBuffer ubo;

    // カーソルの下の面の向き(右パネルに見せる)。少し間をあけて、読み取りを頼む
    private static float[] hoverN;
    private static long hoverAt, hoverAsked;
    private static final long HOVER_ASK_MS = 90, HOVER_KEEP_MS = 400;

    private static void updateHover(float[] cursor) {
        if (CameraPreview.capturing() != null) return;   // プレビューの描画では、本画面の表示を消さない
        long now = System.currentTimeMillis();
        if (cursor == null) {
            hoverN = null;
            return;
        }
        if (now - hoverAsked >= HOVER_ASK_MS && !NormalBuffer.hasPending()) {
            hoverAsked = now;
            NormalBuffer.pick(cursor[0], cursor[1], n -> {
                hoverN = n;
                hoverAt = System.currentTimeMillis();
            });
        }
        if (hoverN != null && now - hoverAt > HOVER_KEEP_MS) hoverN = null;
    }

    /** いまカーソルの下にある面の向き(ワールド、長さ1)。無ければ null */
    public static float[] hoverNormal() {
        float[] n = hoverN;
        return n == null ? null : FaceRules.snap(n[0], n[1], n[2]);   // 追加されるときと同じ、軸に揃えた向き
    }

    /** カーソルの下の面と、同じ向きとみなす(許容角度の内)ルールの番号。無ければ -1 */
    public static int hoverRule() {
        float[] n = hoverNormal();
        if (n == null) return -1;
        float cos = (float) Math.cos(Math.toRadians(FaceSelect.tolerance));
        java.util.List<FaceRules.Rule> rules = FaceRules.all();
        for (int i = 0; i < rules.size(); i++) {
            FaceRules.Rule r = rules.get(i);
            if (n[0] * r.x + n[1] * r.y + n[2] * r.z >= cos) return i;
        }
        return -1;
    }

    /** 起動時に呼ぶ(クラスを読み込んで、パイプラインを登録する) */
    public static void init() {
        FaceLineOverlay.init();
        net.kztmc.mc.cinema.entity.RimBlend.init();   // リムライトの重ね(深度で隠す)のパイプラインを登録
    }

    /** レベルの描画のたびに、そのカメラを控える */
    public static void capture(CameraRenderState camera) {
        if (camera == null || camera.projectionMatrix == null || camera.viewRotationMatrix == null) return;
        projection.set(camera.projectionMatrix);
        viewRotation.set(camera.viewRotationMatrix);
        far = camera.depthFar > 0f ? camera.depthFar : 256f;
        if (camera.pos != null) cameraPos = camera.pos;
        captured = true;
    }

    /** target に描かれたレベル(色と深度)の上に、面ごとの黒を重ねる */
    public static void apply(RenderTarget target) {
        if (failed || !captured || target == null || !target.hasDepth()) return;
        float[] cursor = cursor();   // 面の選択で光らせるときだけ、カーソルの位置が入る
        updateHover(cursor);
        if (cursor == null && FaceRules.isEmpty() && FaceLines.isEmpty() && !FaceLineOverlay.hasPending()) return;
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

    /**
     * 正確な向き(NormalBuffer)が要るか(NormalPassMixin が、法線を描く前に聞く)。
     * 面の選択でカーソルが世界の上にあるとき、または、黒のルールがあるとき(撮影・プレビューも含む)。
     */
    static boolean wantsNormals() {
        if (failed || !FaceSelect.exact) return false;
        return !FaceRules.isEmpty() || !FaceLines.isEmpty() || (FaceSelect.active && cursor() != null);
    }

    /**
     * 面の選択中のクリック: カーソルの下の面の向きを読んで、ルールに加える。加えたら(読み取りは少し遅れて終わる)、画面の更新を頼む。
     * 向きが読めない(シェーダーパック、正確に判定しない、世界の上ではない)ときは、false。
     */
    public static boolean pickAtCursor() {
        float[] c = cursor();
        if (c == null || !FaceSelect.exact) return false;
        boolean started = NormalBuffer.pick(c[0], c[1], n -> {
            int before = FaceRules.all().size();
            int i = n == null ? -1 : FaceRules.add(n[0], n[1], n[2], -0.5f);
            boolean added = i >= 0 && FaceRules.all().size() != before;
            if (added) WorldSettings.markDirty();
            Minecraft.getInstance().execute(() -> {
                if (added) {
                    if (Minecraft.getInstance().gui.screen() instanceof CinemaScreen s) s.refresh();
                } else {
                    UiSounds.play(SoundEvents.UI_BUTTON_CLICK, 0.6f, 1.0f);   // 加わらなかった(同じ向きがある・上限)
                }
            });
        });
        if (started) UiSounds.play(SoundEvents.UI_BUTTON_CLICK, 1.5f, 1.0f);   // 右クリックの音
        return started;
    }

    /**
     * 線を引くモード中のクリック: カーソルの下の面の向きと位置を読んで、始点・終点にする。
     * 読めない(世界の上ではない、など)ときは false。
     */
    public static boolean pickLineAtCursor() {
        float[] c = cursor();
        if (c == null || !FaceLines.drawMode) return false;
        if (FaceLines.waitingForEnd()) {
            // 2点目: カーソルの下の面ではなく、カーソルから伸ばした視線が、1点目の面(の延長)と交わる点にする。
            // 別の面や空を指しても、1点目の面の上の、見えている通りの位置になる
            double[] hit = rayOnPlane(c[0], c[1], FaceLines.pending);
            boolean ok = hit != null && FaceLines.finish(hit[0], hit[1], hit[2]);
            UiSounds.play(SoundEvents.UI_BUTTON_CLICK, ok ? 1.5f : 0.6f, 1.0f);
            if (ok && Minecraft.getInstance().gui.screen() instanceof CinemaScreen s) s.refresh();
            return ok;
        }
        return FaceLineOverlay.requestPick(c[0], c[1], r -> {
            boolean ok = FaceLines.onPicked(r);
            Minecraft.getInstance().execute(() -> {
                if (ok) {
                    UiSounds.play(SoundEvents.UI_BUTTON_CLICK, 1.5f, 1.0f);
                    if (Minecraft.getInstance().gui.screen() instanceof CinemaScreen s) s.refresh();
                } else {
                    UiSounds.play(SoundEvents.UI_BUTTON_CLICK, 0.6f, 1.0f);   // 読めなかった・違う面
                }
            });
        });
    }

    // 画面の位置 (u, v)(0..1、下が 0)から伸ばした視線が、線の面と交わる点(ワールド)。平行・後ろ向きなら null
    private static double[] rayOnPlane(float u, float v, FaceLines.Line l) {
        float x = u * 2f - 1f, y = v * 2f - 1f;
        Matrix4f inverse = new Matrix4f(projection).invert();
        Vector4f a = inverse.transform(new Vector4f(x, y, 0f, 1f));
        Vector4f b = inverse.transform(new Vector4f(x, y, 1f, 1f));
        if (a.w == 0f || b.w == 0f) return null;
        org.joml.Vector3f d = new org.joml.Vector3f(b.x / b.w - a.x / a.w, b.y / b.w - a.y / a.w, b.z / b.w - a.z / a.w);
        if (d.lengthSquared() < 1e-12f) return null;
        if (d.z > 0f) d.negate();   // 画面の向きは、-Z が前
        Vector4f w = new Matrix4f(viewRotation).invert().transform(new Vector4f(d.x, d.y, d.z, 0f));
        double dx = w.x, dy = w.y, dz = w.z;
        double len = Math.sqrt(dx * dx + dy * dy + dz * dz);
        dx /= len;
        dy /= len;
        dz /= len;
        double denom = dx * l.nx + dy * l.ny + dz * l.nz;
        if (Math.abs(denom) < 1e-3) return null;
        double t = ((l.ox - cameraPos.x) * l.nx + (l.oy - cameraPos.y) * l.ny + (l.oz - cameraPos.z) * l.nz) / denom;
        if (!(t > 0.0) || t > 512.0) return null;
        return new double[] {cameraPos.x + dx * t, cameraPos.y + dy * t, cameraPos.z + dz * t};
    }

    // ワールドの点の、画面の位置(0..1、下が 0)。後ろ・画面の外なら null
    private static float[] screenOf(double x, double y, double z) {
        Vector4f v = new Vector4f((float) (x - cameraPos.x), (float) (y - cameraPos.y), (float) (z - cameraPos.z), 0f);
        new Matrix4f(viewRotation).transform(v);
        Vector4f c = new Vector4f(v.x, v.y, v.z, 1f);
        projection.transform(c);
        if (c.w <= 0f) return null;
        return new float[] {c.x / c.w * 0.5f + 0.5f, c.y / c.w * 0.5f + 0.5f};
    }

    /** 線を引くモード中の左クリック: カーソルの近くの点(1点目・2点目)をつかむ。つかめたら true */
    public static boolean grabPointAtCursor() {
        float[] c = cursor();
        if (c == null || !FaceLines.drawMode) return false;
        Window w = Minecraft.getInstance().getWindow();
        double best = 9.0 * 9.0;   // 画面上で、この距離(GUI の画素)より近い点だけ
        FaceLines.Line found = null;
        int which = 0;
        java.util.List<FaceLines.Line> all = new java.util.ArrayList<>(FaceLines.all());
        if (FaceLines.pending != null) all.add(FaceLines.pending);
        for (FaceLines.Line l : all) {
            for (int k = 0; k < 2; k++) {
                if (k == 1 && l == FaceLines.pending) continue;   // 2点目は、まだない
                float[] s = k == 0 ? screenOf(l.ax, l.ay, l.az) : screenOf(l.bx, l.by, l.bz);
                if (s == null) continue;
                double dx = (s[0] - c[0]) * w.getGuiScaledWidth(), dy = (s[1] - c[1]) * w.getGuiScaledHeight();
                double d = dx * dx + dy * dy;
                if (d < best) {
                    best = d;
                    found = l;
                    which = k;
                }
            }
        }
        if (found == null) return false;
        FaceLines.dragLine = found;
        FaceLines.dragWhich = which;
        UiSounds.play(SoundEvents.UI_BUTTON_CLICK, 1.2f, 1.0f);
        return true;
    }

    /** つかんでいる点を、カーソルの位置(その点の面の上)へ動かす */
    public static void dragPointToCursor() {
        FaceLines.Line l = FaceLines.dragLine;
        float[] c = cursor();
        if (l == null || c == null) return;
        double[] hit = rayOnPlane(c[0], c[1], l);
        if (hit != null) FaceLines.movePoint(l, FaceLines.dragWhich, hit);
    }

    private static void draw(RenderTarget target, float[] cursor) {
        // 2点目の候補(1点目の面の上で、カーソルの下)。目印と線の、プレビューに使う
        FaceLines.preview = null;
        if (cursor != null && FaceLines.drawMode && FaceLines.pending != null) {
            double[] h = rayOnPlane(cursor[0], cursor[1], FaceLines.pending);
            if (h != null && FaceLines.inside(FaceLines.pending, h, 0.0)) FaceLines.preview = h;
        }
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
        // 向きの判定の仕方: 2 = 法線を描いた色(正確)/ 0 = 深度(シェーダーパックを使っているときなど)
        boolean exact = FaceSelect.exact && NormalBuffer.available(target.width, target.height);
        // 3 = シェーダーパックを使っている(画面の深度は、世界の深度ではないので、法線を描いたときの深度だけを使う)
        float mode = exact ? (net.kztmc.mc.cinema.compat.ShaderControl.inUse() ? 3f : 2f) : 0f;

        try (GpuBufferSlice.MappedView view = ubo.currentBuffer().map(false, true)) {
            Std140Builder b = Std140Builder.intoBuffer(view.data())
                    .putMat4f(inverseProjection)
                    .putMat4f(toWorld)
                    .putVec4(remap ? 1f : 0f, skyDepth, mode, (float) Math.min(FaceRules.MAX, FaceRules.all().size()));
            for (int i = 0; i < FaceRules.MAX; i++) {
                if (i < FaceRules.all().size()) {
                    FaceRules.Rule r = FaceRules.all().get(i);
                    b.putVec4(r.x, r.y, r.z, r.dark());
                } else {
                    b.putVec4(0f, 0f, 0f, 0f);
                }
            }
            float inner = (float) Math.cos(Math.toRadians(FaceSelect.tolerance));
            float outer = (float) Math.cos(Math.toRadians(Math.min(89f, FaceSelect.tolerance + FaceSelect.SOFT)));
            b.putVec4(cursor != null ? cursor[0] : 0f, cursor != null ? cursor[1] : 0f, inner, outer);
            b.putVec4(0.15f, 0.85f, 1.0f, cursor != null && !FaceLines.waitingForEnd() ? 0.55f : 0f);   // 光らせる色(水色)。線の2点目を選ぶときは、置ける面だけを FaceLineOverlay が光らせる
            for (int i = 0; i < FaceRules.MAX; i++) {   // 明るさの上げ幅(x)
                b.putVec4(i < FaceRules.all().size() ? FaceRules.all().get(i).gain() : 0f, 0f, 0f, 0f);
            }
        }

        if (CameraPreview.capturing() != null && previewLogs++ < 4) {
            Cinema.LOGGER.info("[Cinema][Preview] face overlay drawn on the camera preview: {}x{}, rules {}, exact {}, shader pack {}",
                    target.width, target.height, FaceRules.all().size(), exact, net.kztmc.mc.cinema.compat.ShaderControl.inUse());
        }
        boolean bright = false;
        for (FaceRules.Rule r : FaceRules.all()) if (r.gain() > 0f) bright = true;
        if (bright) drawPass(target, PIPELINE_BRIGHT, exact);   // 明るくする(黒より先)
        drawPass(target, PIPELINE, exact);
        ubo.rotate();
        FaceLineOverlay.draw(target, inverseProjection, toWorld, remap, skyDepth, mode, exact, cameraPos);   // 面の上の線
    }

    private static void drawPass(RenderTarget target, RenderPipeline pipeline, boolean exact) {
        try (RenderPass pass = RenderSystem.getDevice().createCommandEncoder().createRenderPass(
                () -> "Cinema face darkness", target.getColorTextureView(), Optional.empty(), null, OptionalDouble.empty())) {
            pass.setPipeline(RenderSystem.getCompiledPipeline(pipeline));
            RenderSystem.bindDefaultUniforms(pass);
            pass.setUniform("FaceInfo", ubo.currentBuffer());
            pass.setUniform("DepthSampler", target.getDepthTextureView(),
                    RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST));
            // 法線を描いた色(正確な向きのときだけ使う。使わないときは、見せかけとして、深度を渡す)
            pass.setUniform("ColorSampler", exact ? NormalBuffer.colorView() : target.getDepthTextureView(),
                    RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST));
            // 法線を描いたときの深度(正確な向きのときだけ使う。使わないときは、見せかけとして、画面の深度を渡す)
            pass.setUniform("NormalDepthSampler", exact ? NormalBuffer.depthView() : target.getDepthTextureView(),
                    RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST));
            pass.draw(3, 1, 0, 0);
        }
    }
}
