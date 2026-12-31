package net.kztmc.mc.cinema.ui.panel.world;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.pipeline.BindGroupLayout;
import com.mojang.renderpearl.api.pipeline.BlendFactor;
import com.mojang.renderpearl.api.pipeline.BlendFunction;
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
import net.kztmc.mc.cinema.Cinema;
import net.kztmc.mc.cinema.compat.VariantKey;
import net.kztmc.mc.cinema.ui.panel.CameraPreview;
import net.minecraft.client.renderer.ShaderDefines;
import net.minecraft.resources.Identifier;
import org.joml.Vector4f;

/**
 * 半透明の物(ガラス・水などのブロックと、不透明度を下げた NPC・スキン・文字・線など)だけの、色(アルファを掛けた値)と透け具合。使うときだけ、別の描画先に描く。
 * 画面の色は、後ろの空と混ざったあとなので、ガラス越しの空を差し替える・透明にするには、混ざる前のものが要る。
 *  - シェーダーパック使用中の、自分の画像の空(SkyKey): ガラスや薄くした NPC の後ろにも、画像を出す
 *  - cut の地形だけの画像(TerrainMask): ガラス越しの空の所を、半透明にする
 * 1段目で不透明な物の深度だけを書いて控え(solid。深度が、消したときの値のままの画素 = 後ろが空)、2段目で半透明の物を、画面と同じ順に重ねる。
 * ふつうのスキンも半透明の種類で描かれるが、透けていない画素(アルファが 1)は、使う側で、画面の色をそのまま残す。
 * もう1つの描画先(cover)には、半透明の物の面がある画素の深度を書く。色のないガラスの内側は、色では「何もない」のと見分けられないため
 * (パックは、そこにも黒くした空を塗る)。
 * パックを使っていても、パックのシェーダーは通さず、もとの描き方で描く(パイプラインの差し替えは NormalPipelineMixin)。
 */
public final class GlassLayer {
    private GlassLayer() {}

    private enum Phase { NONE, DEPTH, COLOR, COVER }

    private static Phase phase = Phase.NONE;
    private static TextureTarget target;
    private static TextureTarget cover;
    private static TextureTarget solid;   // 不透明な物だけの深度
    /** 大きさごとの { target, cover, solid }(本画面とプレビューで大きさが違うので、毎回の作り直しを避ける) */
    private static final Map<Long, TextureTarget[]> TARGETS = new HashMap<>();
    private static boolean ready;
    private static boolean failed;

    private static final Map<VariantKey, RenderPipeline> DEPTH_VARIANTS = new HashMap<>();
    private static final Map<VariantKey, RenderPipeline> COLOR_VARIANTS = new HashMap<>();
    private static final Map<VariantKey, RenderPipeline> COVER_VARIANTS = new HashMap<>();
    private static final Set<RenderPipeline> OWN = Collections.newSetFromMap(new IdentityHashMap<>());

    /** いまの描画で、要るか */
    public static boolean wanted() {
        return !failed && (CameraPreview.cuttingTerrain() || !CameraPreview.cutting() && SkyKey.active());
    }

    /** いまの描画で描けていて、大きさが合うか */
    public static boolean available(RenderTarget main) {
        return ready && target.width == main.width && target.height == main.height;
    }

    /** 半透明の物の色(アルファを掛けた値)と、透け具合 */
    public static GpuTextureView colorView() {
        return target.getColorTextureView();
    }

    /** 不透明な物の深度。消したときの値(0。シェーダーパック使用中は、Iris が深度の向きを逆にするので 1)のままなら、後ろは空 */
    public static GpuTextureView depthView() {
        return solid.getDepthTextureView();
    }

    /** 半透明の物の面の深度。消したときの値のままなら、面がない(手前に不透明な物があるかは、見ていない) */
    public static GpuTextureView coverView() {
        return cover.getDepthTextureView();
    }

    /** レベルを描くたびに呼ぶ。opaque は不透明な物、translucent は半透明の物(画面と同じ順)を、渡したパスに描く */
    public static void draw(RenderTarget main, java.util.function.Consumer<RenderPass> opaque,
                            java.util.function.Consumer<RenderPass> translucent) {
        ready = false;
        if (!wanted() || main == null || !main.hasDepth()) return;
        try {
            use(main);
            // NormalBuffer の深度は、半透明の NPC も書かれているので、使い回せない
            try (RenderPass pass = open(target, true)) {
                phase = Phase.DEPTH;
                opaque.accept(pass);
            }
            solid.copyDepthFrom(target);
            try (RenderPass pass = open(target, false)) {
                phase = Phase.COLOR;
                translucent.accept(pass);
            }
            try (RenderPass pass = open(cover, true)) {
                phase = Phase.COVER;
                translucent.accept(pass);
            }
            ready = true;
        } catch (RuntimeException e) {
            failed = true;   // 毎回出続けないように、止める(ガラス越しの空は、差し替えない)
            Cinema.LOGGER.error("[Cinema] could not draw the glass layer; the sky behind glass is left as it is", e);
        } finally {
            phase = Phase.NONE;
        }
    }

    // main と同じ大きさの描画先に切り替える
    private static void use(RenderTarget main) {
        long key = (long) main.width << 32 | main.height;
        TextureTarget[] pair = TARGETS.get(key);
        if (pair == null) {
            if (TARGETS.size() >= 3) {   // 使われなくなった大きさを捨てる
                for (TextureTarget[] old : TARGETS.values()) for (TextureTarget t : old) t.destroyBuffers();
                TARGETS.clear();
            }
            pair = new TextureTarget[] {
                    new TextureTarget("Cinema glass layer", main.width, main.height, GpuFormat.RGBA8_UNORM, main.getDepthTexture().getFormat()),
                    new TextureTarget("Cinema glass cover", main.width, main.height, GpuFormat.RGBA8_UNORM, main.getDepthTexture().getFormat()),
                    new TextureTarget("Cinema glass solid", main.width, main.height, GpuFormat.RGBA8_UNORM, main.getDepthTexture().getFormat())};
            TARGETS.put(key, pair);
        }
        target = pair[0];
        cover = pair[1];
        solid = pair[2];
    }

    // 色を消してから描くパス。clearDepth なら、深度も消す
    private static RenderPass open(RenderTarget to, boolean clearDepth) {
        RenderPass pass = RenderSystem.getDevice().createCommandEncoder().createRenderPass(
                () -> "Cinema glass layer", to.getColorTextureView(), Optional.of(new Vector4f(0f, 0f, 0f, 0f)),
                to.getDepthTextureView(), clearDepth ? OptionalDouble.of(NormalBuffer.clearDepth()) : OptionalDouble.empty());
        RenderSystem.bindDefaultUniforms(pass);
        return pass;
    }

    /** 描画先を手放す(次に使うとき、作り直す) */
    public static void release() {
        for (TextureTarget[] pair : TARGETS.values()) for (TextureTarget t : pair) t.destroyBuffers();
        TARGETS.clear();
        target = null;
        cover = null;
        solid = null;
        ready = false;
    }

    /** 描いているあいだか(パイプラインを差し替えるか) */
    public static boolean drawing() {
        return phase != Phase.NONE;
    }

    /** p を描くとき、代わりに使うパイプライン */
    public static RenderPipeline variant(RenderPipeline p) {
        if (OWN.contains(p)) return p;
        Map<VariantKey, RenderPipeline> variants = switch (phase) {
            case COLOR -> COLOR_VARIANTS;
            case COVER -> COVER_VARIANTS;
            default -> DEPTH_VARIANTS;
        };
        VariantKey key = VariantKey.of(p);
        RenderPipeline v = variants.get(key);
        if (v == null) {
            v = build(p, phase);
            OWN.add(v);
            variants.put(key, v);
        }
        return v;
    }

    // シェーダーも設定も p と同じで、書き込み方だけを変えたもの。名前が違うので、シェーダーパックには差し替えられない
    private static RenderPipeline build(RenderPipeline p, Phase phase) {
        boolean color = phase == Phase.COLOR;
        RenderPipeline.Builder b = RenderPipeline.builder()
                .withLocation(Identifier.fromNamespaceAndPath("cinema",
                        "pipeline/glass/" + phase.name().toLowerCase(java.util.Locale.ROOT) + "_" + Integer.toHexString(System.identityHashCode(p)) + VariantKey.suffix()))
                .withVertexShader(p.getShaders().get(ShaderType.VERTEX))
                .withFragmentShader(p.getShaders().get(ShaderType.FRAGMENT))
                .withCull(p.isCull())
                .withPolygonMode(p.getPolygonMode())
                .withPrimitiveTopology(p.getPrimitiveTopology())
                .withPushConstantSize(p.pushConstantSize());
        DepthStencilState depth = p.getDepthStencilState();
        if (phase == Phase.COVER) {   // 深度を見ない種類(手前に出す線など)も、面があることを残す
            b.withDepthStencilState(depth == null ? new DepthStencilState(CompareOp.ALWAYS_PASS, true)
                    : new DepthStencilState(depth.depthTest(), true, depth.depthBiasScaleFactor(), depth.depthBiasConstant()));
        } else if (depth != null) {
            b.withDepthStencilState(depth);   // 画面と同じ(手前の NPC の後ろの面は、画面と同じように隠れる)
        }
        for (BindGroupLayout layout : p.getBindGroupLayouts()) b.withBindGroupLayout(layout);
        List<VertexFormat> bindings = p.getVertexFormatBindings();
        for (int i = 0; i < bindings.size(); i++) b.withVertexBinding(i, bindings.get(i));
        ShaderDefines defines = p.getShaderDefines();
        for (String flag : defines.flags()) b.withShaderDefine(flag);
        for (Map.Entry<String, String> e : defines.values().entrySet()) {
            if (phase == Phase.COVER && e.getKey().equals("ALPHA_CUTOUT")) continue;   // 透明な画素も捨てずに、面があることを残す
            try {
                b.withShaderDefine(e.getKey(), Integer.parseInt(e.getValue()));
            } catch (NumberFormatException notInt) {
                b.withShaderDefine(e.getKey(), Float.parseFloat(e.getValue()));
            }
        }
        b.withColorTargetState(color
                ? new ColorTargetState(Optional.of(blend(p)), GpuFormat.RGBA8_UNORM, ColorTargetState.WRITE_ALL)
                : new ColorTargetState(Optional.empty(), GpuFormat.RGBA8_UNORM, ColorTargetState.WRITE_NONE));
        return b.build();
    }

    // 重ね方。光を足すだけの種類(エンチャントの光沢など)は、色だけを足して、透け具合は変えない
    private static BlendFunction blend(RenderPipeline p) {
        for (ColorTargetState state : p.getColorTargetStates()) {
            if (state == null || state.blendFunction().isEmpty()) continue;
            BlendFunction own = state.blendFunction().get();
            if (own.color().destFactor() == BlendFactor.ONE) {
                return new BlendFunction(own.color().sourceFactor(), BlendFactor.ONE, BlendFactor.ZERO, BlendFactor.ONE);
            }
        }
        return BlendFunction.TRANSLUCENT;
    }
}
