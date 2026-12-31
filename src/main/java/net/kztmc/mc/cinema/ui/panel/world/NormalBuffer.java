package net.kztmc.mc.cinema.ui.panel.world;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.pipeline.BindGroupLayout;
import com.mojang.renderpearl.api.pipeline.ColorTargetState;
import com.mojang.renderpearl.api.pipeline.CompareOp;
import com.mojang.renderpearl.api.pipeline.DepthStencilState;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import com.mojang.renderpearl.api.pipeline.ShaderType;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import com.mojang.renderpearl.api.vertex.VertexFormat;
import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.Set;
import java.util.function.Consumer;
import net.kztmc.mc.cinema.Cinema;
import net.kztmc.mc.cinema.compat.ShaderControl;
import net.kztmc.mc.cinema.compat.VariantKey;
import net.kztmc.mc.cinema.ui.panel.CameraPreview;
import net.minecraft.client.renderer.ShaderDefines;
import net.minecraft.resources.Identifier;
import org.joml.Vector4f;

/**
 * 面の選択のために、地形とエンティティを、もう一度、別の描画先に描く。色は、面の向き(ワールド)を「向き * 0.5 + 0.5」にしたもの。
 * 何も描かれなかった所は、アルファが 0 のまま。深度から推定する方式と違い、ポリゴンの本当の向きが入る。
 *
 * 描く中身は、バニラの executeSolid(地形とエンティティ)をもう一度呼ぶだけ。違うのは、そのあいだ、
 * RenderSystem.getCompiledPipeline が、法線を出す版のパイプラインを返すこと(NormalPipelineMixin)。
 *  - Sodium の地形: こちらの頂点・フラグメントシェーダー(cinema:normal/sodium_terrain)に差し替える
 *  - バニラの地形(core/terrain。Sodium がないとき): cinema:normal/terrain に差し替える
 *  - エンティティ(core/entity で、Normal を持つ形式): cinema:normal/entity に差し替える
 *  - それ以外(手持ちのアイテム、影、パーティクルなど): 色は書かず、深度だけ元のまま(手前のものが、後ろを隠すようにする)
 * 面の選択を使っているときだけ描く。Iris のシェーダーパックを使っているときは、描かない。
 */
public final class NormalBuffer {
    private NormalBuffer() {}

    /** 法線を描いているあいだだけ true */
    public static boolean drawing;

    private static boolean ready;
    private static boolean failed;
    private static boolean packFailed;   // シェーダーパックを使っているときに失敗した(パックを外せば、また使える)

    private static boolean off() {
        return failed || (packFailed && ShaderControl.inUse());
    }

    /** 「透明度の改善」の半透明の描画だけが失敗したとき(不透明の分は、使い続ける) */
    public static boolean oitFailed;
    private static TextureTarget target;   // いま使っている(最後に begin した)描画先
    // 大きさごとに持つ(本画面とプレビューで大きさが違うとき、毎フレーム作り直さないため)
    private static final Map<Long, TextureTarget> TARGETS = new HashMap<>();

    private static final Map<VariantKey, RenderPipeline> VARIANTS = new HashMap<>();
    private static final Set<RenderPipeline> OWN = Collections.newSetFromMap(new IdentityHashMap<>());

    /** このフレームに、法線を描き終えていて、その大きさが width x height か */
    public static boolean available(int width, int height) {
        return ready && target != null && target.width == width && target.height == height;
    }

    /** 描画先を手放す(次に使うとき、作り直す) */
    public static void release() {
        for (TextureTarget t : TARGETS.values()) t.destroyBuffers();
        TARGETS.clear();
        target = null;
        ready = false;
    }

    static TextureTarget target() {
        return target;
    }

    public static GpuTextureView colorView() {
        return target.getColorTextureView();
    }

    /** 法線を描いたときの深度。画面の深度と比べて、法線に入っていない物が手前にある画素を見分ける */
    public static GpuTextureView depthView() {
        return target.getDepthTextureView();
    }

    /**
     * 法線を描くためのパスを開く(描かないときは null)。開いたら、必ず end を呼ぶ。
     * パスを開く前に、描く必要があるかを確かめる(面の選択を使っていて、カーソルが世界の上にあるとき)。
     */
    public static RenderPass begin(RenderTarget main) {
        ready = false;
        if (off() || main == null || !main.hasDepth() || !FaceOverlay.wantsNormals()) return null;
        try {
            long key = (long) main.width << 32 | main.height;
            target = TARGETS.get(key);
            if (target == null) {
                if (TARGETS.size() >= 3) {   // 使われなくなった大きさを捨てる
                    for (TextureTarget t : TARGETS.values()) t.destroyBuffers();
                    TARGETS.clear();
                }
                target = new TextureTarget("Cinema face normals", main.width, main.height,
                        GpuFormat.RGBA8_UNORM, main.getDepthTexture().getFormat());
                TARGETS.put(key, target);
            }
            RenderPass pass = RenderSystem.getDevice().createCommandEncoder().createRenderPass(
                    () -> "Cinema face normals", target.getColorTextureView(), Optional.of(new Vector4f(0f, 0f, 0f, 0f)),
                    target.getDepthTextureView(), OptionalDouble.of(clearDepth()));
            RenderSystem.bindDefaultUniforms(pass);
            drawing = true;
            return pass;
        } catch (RuntimeException e) {
            fail(e);
            return null;
        }
    }

    /**
     * 深度を消すときの値(いちばん遠い所)。26.3 は、深度の判定が「以上」(逆Z)なので、遠いほど 0 に近い。
     * パイプラインの既定の判定から決める(「以下」「未満」なら、通常の Z で、1)。
     */
    static double clearDepth() {
        CompareOp op = DepthStencilState.DEFAULT.depthTest();
        return op == CompareOp.GREATER_THAN_OR_EQUAL || op == CompareOp.GREATER_THAN ? 0.0 : 1.0;
    }

    /** begin で開いたパスを閉じる。ok が false なら、描けなかったので、使わない */
    public static void end(RenderPass pass, boolean ok) {
        drawing = false;
        try {
            pass.close();
        } catch (RuntimeException e) {
            fail(e);
            return;
        }
        ready = ok;
        if (ok) startPick();
    }

    // クリックで頼まれた読み取り。次に法線を描き終えた直後(本画面)に、そのときのカーソルの位置で読む
    private static float pendingU, pendingV;
    private static Consumer<float[]> pendingCb;
    private static long pendingAt;
    private static final long PENDING_MS = 1000;
    private static final int PICK = 5;   // 画素の周りを、PICK x PICK 読んで、いちばん近い、描かれている画素を使う

    /**
     * 画素 (u, v)(0..1、下が 0)の向きの読み取りを頼む。読むのは、次に法線を描き終えた直後で、終わったら cb に、
     * 向き(ワールド、長さ1)を渡す。近くに法線が描かれた画素がなければ、cb には null を渡す。頼めなければ false。
     */
    public static boolean pick(float u, float v, Consumer<float[]> cb) {
        if (off()) return false;
        pendingU = u;
        pendingV = v;
        pendingCb = cb;
        pendingAt = System.currentTimeMillis();
        return true;
    }

    /** 頼まれて、まだ読んでいない読み取りがあるか */
    public static boolean hasPending() {
        return pendingCb != null;
    }

    /** end で、描き終えた直後に呼ぶ。頼まれていた読み取りを始める */
    private static void startPick() {
        Consumer<float[]> cb = pendingCb;
        if (cb == null) return;
        if (System.currentTimeMillis() - pendingAt > PENDING_MS) {
            pendingCb = null;
            return;
        }
        if (target == null || CameraPreview.capturing() != null) return;   // プレビューの描画では読まない(次の本画面で読む)
        com.mojang.blaze3d.platform.Window win = net.minecraft.client.Minecraft.getInstance().getWindow();
        if (target.width != win.getWidth() || target.height != win.getHeight()) return;   // 画面と違う大きさ(プレビューなど)の描画では読まない
        pendingCb = null;
        final TextureTarget t = target;
        try {
            int w = t.width, h = t.height;
            int cx = Math.max(0, Math.min(w - 1, (int) (pendingU * w)));
            int cy = Math.max(0, Math.min(h - 1, (int) (pendingV * h)));
            int x0 = Math.max(0, Math.min(w - PICK, cx - PICK / 2));
            int y0 = Math.max(0, Math.min(h - PICK, cy - PICK / 2));
            int rw = Math.min(PICK, w), rh = Math.min(PICK, h);
            GpuBuffer buffer = RenderSystem.getDevice().createBuffer(
                    () -> "Cinema face pick", GpuBuffer.USAGE_MAP_READ | GpuBuffer.USAGE_COPY_DST, (long) rw * rh * 4);
            RenderSystem.getDevice().createCommandEncoder().copyTextureToBuffer(
                    t.getColorTexture(), buffer, 0L, () -> {
                        float[] result = null;
                        try (GpuBufferSlice.MappedView view = buffer.map(true, false)) {
                            double best = Double.MAX_VALUE;
                            for (int j = 0; j < rh; j++) {
                                for (int i = 0; i < rw; i++) {
                                    int o = (j * rw + i) * 4;
                                    int a = view.data().get(o + 3) & 0xFF;
                                    if (a < 128) continue;
                                    float nx = (view.data().get(o) & 0xFF) / 255f * 2f - 1f;
                                    float ny = (view.data().get(o + 1) & 0xFF) / 255f * 2f - 1f;
                                    float nz = (view.data().get(o + 2) & 0xFF) / 255f * 2f - 1f;
                                    if (nx * nx + ny * ny + nz * nz <= 0.25f) continue;
                                    double d = Math.pow(x0 + i - cx, 2) + Math.pow(y0 + j - cy, 2);
                                    if (d < best) {
                                        best = d;
                                        result = new float[] {nx, ny, nz};
                                    }
                                }
                            }
                        } catch (RuntimeException e) {
                            Cinema.LOGGER.warn("[Cinema][Pick] could not read the face normal under the cursor", e);
                        } finally {
                            buffer.close();
                        }
                        Cinema.LOGGER.debug("[Cinema][Pick] ({}, {}) of {}x{} -> {}", cx, cy, w, h,
                                result == null ? "no normal near the cursor" : String.format("(%.2f, %.2f, %.2f)", result[0], result[1], result[2]));
                        cb.accept(result);
                    }, 0, x0, y0, rw, rh);
        } catch (RuntimeException e) {
            Cinema.LOGGER.warn("[Cinema][Pick] could not start reading the face normal under the cursor", e);
            cb.accept(null);
        }
    }

    /** 描いている途中の失敗。毎フレーム出続けないように、止める */
    public static void fail(RuntimeException e) {
        boolean pack = ShaderControl.inUse();
        if (pack) packFailed = true;
        else failed = true;
        drawing = false;
        ready = false;
        Cinema.LOGGER.error("[Cinema] the face normal pass failed and was turned off" + (pack ? " (while a shader pack is in use)" : ""), e);
    }

    public static void failOit(RuntimeException e) {
        oitFailed = true;
        Cinema.LOGGER.error("[Cinema] the face normal pass could not draw translucent models with improved transparency; they are skipped", e);
    }

    /** p を描くとき、代わりに使うパイプライン(差し替えないなら p のまま) */
    public static RenderPipeline variant(RenderPipeline p) {
        if (OWN.contains(p)) return p;
        VariantKey key = VariantKey.of(p);
        RenderPipeline v = VARIANTS.get(key);
        if (v == null) {
            try {
                v = build(p);
            } catch (RuntimeException e) {
                fail(e);
                return p;
            }
            OWN.add(v);
            VARIANTS.put(key, v);
        }
        return v;
    }

    private static RenderPipeline build(RenderPipeline p) {
        Identifier vs = p.getShaders().get(ShaderType.VERTEX);
        String ns = vs == null ? "" : vs.getNamespace();
        String path = vs == null ? "" : vs.getPath();
        // どのパイプラインを、どう差し替えたか(最初の1回ずつ)。スキンなどが選べないときの手がかり
        Cinema.LOGGER.info("[Cinema][Normal] pipeline {} (vertex {}, defines {}, color targets {}, layouts {})",
                p.getLocation(), vs, p.getShaderDefines(), p.getColorTargetStates().size(), p.getBindGroupLayouts().size());
        Cinema.LOGGER.info("[Cinema][Normal]   depth {} / cull {} / vertex format {}", p.getDepthStencilState(), p.isCull(),
                p.getVertexFormatBindings().isEmpty() ? "none" : p.getVertexFormatBinding(0));

        if (ns.equals("sodium") && path.equals("blocks/block_layer_opaque")) {
            return finish(p, "sodium",
                    Identifier.fromNamespaceAndPath("cinema", "normal/sodium_terrain"),
                    Identifier.fromNamespaceAndPath("cinema", "normal/sodium_terrain"), true);
        }
        if (ns.equals("minecraft") && path.equals("core/terrain") && hasElements(p, "Position", "UV0")) {   // バニラの地形(Sodium がないとき)
            return finish(p, "terrain",
                    Identifier.fromNamespaceAndPath("cinema", "normal/terrain"),
                    Identifier.fromNamespaceAndPath("cinema", "normal/terrain"), true);
        }
        if (path.equals("core/entity") && hasElements(p, "Position", "UV0", "Normal")) {
            return finish(p, "entity",
                    Identifier.fromNamespaceAndPath("cinema", "normal/entity"),
                    Identifier.fromNamespaceAndPath("cinema", "normal/entity"), true);
        }
        if (path.equals("core/block") && hasElements(p, "Position", "UV0")) {   // 落下ブロックなど(Normal なし。位置の微分で出す)
            return finish(p, "block",
                    Identifier.fromNamespaceAndPath("cinema", "normal/block"),
                    Identifier.fromNamespaceAndPath("cinema", "normal/block"), true);
        }
        if (path.equals("core/item") && hasElements(p, "Position", "UV0", "Normal")) {
            return finish(p, "item",
                    Identifier.fromNamespaceAndPath("cinema", "normal/item"),
                    Identifier.fromNamespaceAndPath("cinema", "normal/entity"), true);
        }
        // それ以外: 元のシェーダーのまま、色も深度も書かない(手前にあっても、法線には入らない。画面の深度との比較で、除かれる)
        return finish(p, "mask", vs, p.getShaders().get(ShaderType.FRAGMENT), false);
    }

    private static boolean hasElements(RenderPipeline p, String... names) {
        List<VertexFormat> bindings = p.getVertexFormatBindings();
        if (bindings.isEmpty()) return false;
        VertexFormat f = bindings.get(0);
        for (String n : names) {
            if (!f.contains(n)) return false;
        }
        return true;
    }

    private static RenderPipeline finish(RenderPipeline p, String kind, Identifier vs, Identifier fs, boolean writeColor) {
        RenderPipeline.Builder b = RenderPipeline.builder()
                .withLocation(Identifier.fromNamespaceAndPath("cinema",
                        "pipeline/normal/" + kind + "_" + Integer.toHexString(System.identityHashCode(p)) + VariantKey.suffix()))
                .withVertexShader(vs)
                .withFragmentShader(fs)
                .withCull(p.isCull())
                .withPolygonMode(p.getPolygonMode())
                .withPrimitiveTopology(p.getPrimitiveTopology())
                .withPushConstantSize(p.pushConstantSize());
        DepthStencilState depth = p.getDepthStencilState();
        if (depth != null) {
            // 色を書かないもの(手持ちのアイテムの影、パーティクルなど)は、深度も書かない。書くと、その後ろの地形の向きが残ったまま、手前の深度になる
            // 色を書くもの(法線を出すもの)は、深度も書く。半透明のもの(OIT の最初の段など)は、元は深度を書かないが、
            // 書かないと、法線の深度が後ろの地形のままになり、画面の深度(手前にスキンがある)と食い違って、除かれてしまう
            CompareOp op = depth.depthTest();
            if (writeColor && (op == CompareOp.ALWAYS_PASS || op == CompareOp.NEVER_PASS)) {
                op = DepthStencilState.DEFAULT.depthTest();   // 深度で判定しない設定は、ふつうの判定に直す
            }
            b.withDepthStencilState(new DepthStencilState(op, writeColor,
                    depth.depthBiasScaleFactor(), depth.depthBiasConstant()));
        }
        for (BindGroupLayout layout : p.getBindGroupLayouts()) b.withBindGroupLayout(layout);
        List<VertexFormat> bindings = p.getVertexFormatBindings();
        for (int i = 0; i < bindings.size(); i++) b.withVertexBinding(i, bindings.get(i));

        ShaderDefines defines = p.getShaderDefines();
        for (String flag : defines.flags()) b.withShaderDefine(flag);
        for (Map.Entry<String, String> e : defines.values().entrySet()) {
            try {
                b.withShaderDefine(e.getKey(), Integer.parseInt(e.getValue()));
            } catch (NumberFormatException notInt) {
                try {
                    b.withShaderDefine(e.getKey(), Float.parseFloat(e.getValue()));
                } catch (NumberFormatException notFloat) {
                    // 数でない定義は、法線の描画には要らないので、飛ばす
                }
            }
        }
        b.withColorTargetState(new ColorTargetState(Optional.empty(), GpuFormat.RGBA8_UNORM,
                writeColor ? ColorTargetState.WRITE_ALL : ColorTargetState.WRITE_NONE));
        return b.build();
    }
}
