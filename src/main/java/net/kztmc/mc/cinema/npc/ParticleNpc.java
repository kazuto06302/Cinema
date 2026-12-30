package net.kztmc.mc.cinema.npc;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Camera;
import net.minecraft.client.particle.SingleQuadParticle;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.state.level.QuadParticleRenderState;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.kztmc.mc.cinema.mixin.world.ParticleAccessor;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.Particle;
import net.minecraft.client.particle.ParticleEngine;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleType;
import net.minecraft.core.particles.SimpleParticleType;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gizmos.Gizmos;
import net.minecraft.resources.Identifier;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * パーティクルのNPC。エンティティは作らず、位置を中心にした直方体の範囲の中に、指定した種類のパーティクルを、
 * 指定した数だけ置く。置いたパーティクルは、動かない(tick されず、寿命も進まない)。
 *   entityType : パーティクルの種類(例 "minecraft:end_rod")。引数のいらない種類だけ
 *   options    : count(数)、sx / sy / sz(範囲の大きさ。0.1ブロック単位)、seed(並び方)
 * 並び方は、seed と id から決まる(数を増やしても、すでにあるものは動かない)。
 */
public final class ParticleNpc {
    private ParticleNpc() {}

    public static final String DEFAULT_TYPE = "minecraft:end_rod";
    public static final String COUNT = "count";
    public static final String SIZE_X = "sx";
    public static final String SIZE_Y = "sy";
    public static final String SIZE_Z = "sz";
    public static final String SEED = "seed";
    public static final String HUE = "hue";                  // 色(0〜100%)。note のように、色を引数で決める種類だけ
    public static final String HUE_RANDOM = "hue_random";    // 1 なら、1つずつ、色をばらばらにする
    public static final int DEFAULT_COUNT = 50;
    public static final int MAX_COUNT = 1000;
    public static final int DEFAULT_SIZE = 40;   // 4.0 ブロック
    public static final int MAX_SIZE = 320;      // 32.0 ブロック

    private static final int COLOR = 0xAAE8EEF7;
    private static final int SELECTED_COLOR = 0xFFFFD83D;

    private static final class State {
        final String type;
        final int seed;
        final int color;   // 色の設定(random は -1)
        final List<Particle> list = new ArrayList<>();
        long signature = Long.MIN_VALUE;

        State(String type, int seed, int color) {
            this.type = type;
            this.seed = seed;
            this.color = color;
        }
    }

    private static final Map<UUID, State> LIVE = new HashMap<>();
    /** 動かさないパーティクル(ParticleGroup の mixin が、これらの tick を止める) */
    private static final Set<Particle> FROZEN = ConcurrentHashMap.newKeySet();
    private static volatile boolean spawning;
    private static List<String> types;

    public static boolean is(NpcData d) {
        return NpcData.PARTICLE.equals(d.kind());
    }

    public static boolean is(UUID id) {
        return NpcManager.get(id).map(ParticleNpc::is).orElse(false);
    }

    /** mixin から。このパーティクルは、動かさない */
    public static boolean isFrozen(Particle p) {
        return FROZEN.contains(p);
    }

    /** mixin から。自分でパーティクルを足している最中か(「固定中は、新しいパーティクルを出さない」の例外にする) */
    public static boolean spawning() {
        return spawning;
    }

    public static int count(NpcData d) {
        return Math.clamp(d.option(COUNT, DEFAULT_COUNT), 1, MAX_COUNT);
    }

    /** 範囲の大きさ(ブロック) */
    public static double size(NpcData d, String key) {
        return Math.clamp(d.option(key, DEFAULT_SIZE), 1, MAX_SIZE) / 10.0;
    }

    /** 選べる種類(引数のいらないパーティクルだけ)。名前順 */
    public static synchronized List<String> types() {
        if (types == null) {
            List<String> list = new ArrayList<>();
            for (Map.Entry<net.minecraft.resources.ResourceKey<ParticleType<?>>, ParticleType<?>> e
                    : BuiltInRegistries.PARTICLE_TYPE.entrySet()) {
                if (e.getValue() instanceof SimpleParticleType) list.add(e.getKey().identifier().toString());
            }
            list.sort(null);
            types = List.copyOf(list);
        }
        return types;
    }

    /** 表示用の名前(minecraft: は省く) */
    public static String shortName(String type) {
        return type.startsWith("minecraft:") ? type.substring("minecraft:".length()) : type;
    }

    /** 色を引数(速度の X)で決める種類か(note: 0〜1 で、色相が変わる) */
    public static boolean hasColor(String type) {
        return "minecraft:note".equals(type);
    }

    public static int hue(NpcData d) {
        return Math.clamp(d.option(HUE, 0), 0, 100);
    }

    public static boolean hueRandom(NpcData d) {
        return d.option(HUE_RANDOM, 0) == 1;
    }

    /** 色の設定を、1つの数にする(ばらばらなら -1) */
    private static int colorKey(NpcData d) {
        if (!hasColor(d.entityType())) return 0;
        return hueRandom(d) ? -1 : hue(d);
    }

    /** n 番目のパーティクルに渡す、速度の X(= 色) */
    private static double colorArg(NpcData d, int index) {
        if (!hasColor(d.entityType())) return 0;
        return hueRandom(d) ? unit(d.id(), d.option(SEED, 0), index, 3) + 0.5 : hue(d) / 100.0;
    }

    private static ParticleOptions options(String type) {
        Identifier id = Identifier.tryParse(type);
        if (id == null) return null;
        return BuiltInRegistries.PARTICLE_TYPE.getOptional(id)
                .filter(t -> t instanceof SimpleParticleType)
                .map(t -> (SimpleParticleType) t).orElse(null);
    }

    /** n 番目のパーティクルの、範囲の中での位置(-0.5〜0.5)。seed と id から決まる */
    private static double unit(UUID id, int seed, int index, int axis) {
        long z = (id.getLeastSignificantBits() ^ ((long) seed * 0x9E3779B97F4A7C15L))
                + (index * 3L + axis + 1) * 0xBF58476D1CE4E5B9L;
        z = (z ^ (z >>> 30)) * 0xBF58476D1CE4E5B9L;
        z = (z ^ (z >>> 27)) * 0x94D049BB133111EBL;
        z ^= z >>> 31;
        return ((z >>> 11) * (1.0 / (1L << 53))) - 0.5;
    }

    private static Vec3 positionOf(NpcData d, int index) {
        return new Vec3(
                d.x() + unit(d.id(), d.option(SEED, 0), index, 0) * size(d, SIZE_X),
                d.y() + unit(d.id(), d.option(SEED, 0), index, 1) * size(d, SIZE_Y),
                d.z() + unit(d.id(), d.option(SEED, 0), index, 2) * size(d, SIZE_Z));
    }

    /** 定義に合わせて、パーティクルを足す・減らす・動かす。毎tickと、編集のたびに呼ぶ */
    public static void sync(ClientLevel level, NpcData d) {
        Minecraft mc = Minecraft.getInstance();
        ParticleEngine engine = mc.particleEngine;
        if (engine == null) return;
        if (NpcManager.isHidden(d)) {   // 非表示: 出しているパーティクルを消す
            remove(d.id());
            return;
        }
        String type = d.entityType();
        int seed = d.option(SEED, 0);
        int count = count(d);

        State s = LIVE.get(d.id());
        // 種類が変わった・エンジンが片付けられた(寿命切れ・画面切り替え)ときは、作り直す
        int colorKey = colorKey(d);
        if (s != null && (!s.type.equals(type) || s.seed != seed || s.color != colorKey
                || (!s.list.isEmpty() && !s.list.get(0).isAlive()))) {
            remove(d.id());
            s = null;
        }
        ParticleOptions opts = options(type);
        if (opts == null) return;
        if (s == null) {
            s = new State(type, seed, colorKey);
            LIVE.put(d.id(), s);
        }

        spawning = true;
        try {
            while (s.list.size() < count) {
                Vec3 at = positionOf(d, s.list.size());
                Particle p = engine.createParticle(opts, at.x, at.y, at.z, colorArg(d, s.list.size()), 0, 0);
                if (p == null) break;   // この種類は、出せない
                FROZEN.add(p);
                // 寿命は、そのままにする(MAX にすると、経過÷寿命で大きさが決まる種類が、0 になって見えない。例: note)。
                // 動かないので、寿命は進まない。経過は 1 にして、生まれた直後の「大きさ 0」を避ける
                ((ParticleAccessor) (Object) p).cinema$setAge(Math.min(1, p.getLifetime()));
                applyAlpha(p, NpcManager.opacity(d));
                engine.add(p);
                s.list.add(p);
            }
        } finally {
            spawning = false;
        }
        while (s.list.size() > count) {
            Particle p = s.list.remove(s.list.size() - 1);
            FROZEN.remove(p);
            p.remove();
        }

        // 位置や範囲が変わったら、置き直す(前回の位置も揃えて、補間で滑らないようにする)
        long sig = java.util.Objects.hash(d.x(), d.y(), d.z(), d.option(SIZE_X, DEFAULT_SIZE),
                d.option(SIZE_Y, DEFAULT_SIZE), d.option(SIZE_Z, DEFAULT_SIZE), s.list.size(), d.option(NpcManager.OPACITY, 100));
        if (sig != s.signature) {
            for (int i = 0; i < s.list.size(); i++) {
                Vec3 at = positionOf(d, i);
                Particle p = s.list.get(i);
                p.setPos(at.x, at.y, at.z);
                ParticleAccessor a = (ParticleAccessor) (Object) p;
                a.cinema$setXo(at.x);
                a.cinema$setYo(at.y);
                a.cinema$setZo(at.z);
                applyAlpha(p, NpcManager.opacity(d));
            }
            s.signature = sig;
        }
    }

    /** 透明度を、パーティクルに反映する(板のパーティクルだけ。それ以外は、そのまま) */
    private static void applyAlpha(Particle p, float alpha) {
        if (p instanceof net.minecraft.client.particle.SingleQuadParticle) {
            ((net.kztmc.mc.cinema.mixin.world.SingleQuadParticleAccessor) (Object) p).cinema$setAlpha(alpha);
        }
    }

    // ---- cut(パーティクルのNPCを、1体ずつ切り抜く) ----

    /** cut で、いま撮っているのがパーティクルのNPCなら、その分だけの描画の情報。違えば null */
    public static QuadParticleRenderState cutState() {
        if (!net.kztmc.mc.cinema.ui.panel.CameraPreview.cuttingNpc()) return null;
        UUID id = net.kztmc.mc.cinema.ui.panel.CameraPreview.cutNpc();
        return id != null && LIVE.containsKey(id) ? renderState(id) : null;
    }

    /** このNPCの板のパーティクルを、いまのカメラから見た、描画の情報にする */
    private static QuadParticleRenderState renderState(UUID id) {
        QuadParticleRenderState out = new QuadParticleRenderState();
        State s = LIVE.get(id);
        if (s == null) return out;
        Camera camera = Minecraft.getInstance().gameRenderer.mainCamera();
        for (Particle p : s.list) {
            if (p.isAlive() && p instanceof SingleQuadParticle quad) quad.extract(out, camera, 1f);
        }
        return out;
    }

    /** cut の型用に、このNPCのパーティクルを、色と透け具合つきで塗る描画に出す */
    public static void submitLayer(PoseStack ps, SubmitNodeCollector out, NpcData d) {
        QuadParticleRenderState state = renderState(d.id());
        float sky = net.kztmc.mc.cinema.ui.panel.world.CustomSky.worldBrightness(Minecraft.getInstance());
        for (SingleQuadParticle.Layer layer : state.layers()) {
            out.submitCustomGeometry(ps, RenderTypes.outline(layer.textureAtlasLocation()),
                    (pose, vc) -> state.buildLayer(layer, new LitVertices(vc, layer.translucent(), sky)));
        }
    }

    /** パーティクルの頂点(位置, UV, 色, 明るさの順)の色に、明るさを掛けて渡す。型の描画は、明るさを受け取らないため */
    private static final class LitVertices implements VertexConsumer {
        private final VertexConsumer to;
        private final boolean blend;
        private final float sky;
        private int color = -1;

        LitVertices(VertexConsumer to, boolean blend, float sky) {
            this.to = to;
            this.blend = blend;
            this.sky = sky;
        }

        private static float curve(float level) {   // バニラの、明るさの段階(0〜1)から、実際の明るさ
            return level / (4f - 3f * level);
        }

        @Override public VertexConsumer addVertex(float x, float y, float z) { to.addVertex(x, y, z); return this; }
        @Override public VertexConsumer setColor(int r, int g, int b, int a) { return setColor(a << 24 | r << 16 | g << 8 | b); }
        @Override public VertexConsumer setColor(int argb) { color = argb; return this; }
        @Override public VertexConsumer setUv(float u, float v) { to.setUv(u, v); return this; }
        @Override public VertexConsumer setUv1(int u, int v) { return this; }
        @Override public VertexConsumer setUv2(int block, int skyLevel) {
            float light = Math.clamp(Math.max(curve(Math.min(block, 240) / 240f), curve(Math.min(skyLevel, 240) / 240f) * sky), 0.05f, 1f);
            int rgb = Math.round((color >> 16 & 255) * light) << 16 | Math.round((color >> 8 & 255) * light) << 8 | Math.round((color & 255) * light);
            to.setColor(blend ? CutCollector.blend(color & 0xFF000000 | rgb) : CutCollector.CUTOUT & 0xFF000000 | rgb);
            return this;
        }
        @Override public VertexConsumer setUv3(float u, float v) { return this; }
        @Override public VertexConsumer setNormal(float x, float y, float z) { return this; }
        @Override public VertexConsumer setLineWidth(float width) { return this; }
    }

    public static void remove(UUID id) {
        State s = LIVE.remove(id);
        if (s == null) return;
        for (Particle p : s.list) {
            FROZEN.remove(p);
            p.remove();
        }
    }

    /** ワールドを出入りしたとき(エンジンの中身は、別に片付けられる) */
    public static void reset() {
        LIVE.clear();
        FROZEN.clear();
    }

    /**
     * ワンドの選択: パーティクル1つずつの大きさ(絵の半分の幅)を、そのまま当たり判定にして、視線との交点のうち、いちばん近いもの。
     * 範囲の箱ぜんぶではなく、パーティクルに当たったときだけ選べる
     */
    public static java.util.Optional<Vec3> hit(NpcData d, Vec3 from, Vec3 to) {
        State s = LIVE.get(d.id());
        if (s == null) return java.util.Optional.empty();
        Vec3 best = null;
        double bestDist = Double.MAX_VALUE;
        for (int i = 0; i < s.list.size(); i++) {
            Particle p = s.list.get(i);
            double half = p instanceof net.minecraft.client.particle.SingleQuadParticle q ? q.getQuadSize(0f) : 0.1;
            half = Math.max(half, 0.03);   // 0 だと、当たらない
            Vec3 at = positionOf(d, i);
            AABB box = new AABB(at.x - half, at.y - half, at.z - half, at.x + half, at.y + half, at.z + half);
            java.util.Optional<Vec3> h = box.clip(from, to);
            if (h.isEmpty()) continue;
            double dist = from.distanceToSqr(h.get());
            if (dist < bestDist) {
                bestDist = dist;
                best = h.get();
            }
        }
        return java.util.Optional.ofNullable(best);
    }

    /** ギズモの位置に使う範囲(ワンドの選択は、hit を使う) */
    static AABB bounds(NpcData d) {
        double hx = Math.max(size(d, SIZE_X) / 2.0, 0.25);
        double hy = Math.max(size(d, SIZE_Y) / 2.0, 0.25);
        double hz = Math.max(size(d, SIZE_Z) / 2.0, 0.25);
        return new AABB(d.x() - hx, d.y() - hy, d.z() - hz, d.x() + hx, d.y() + hy, d.z() + hz);
    }

    /** 毎フレーム、Gizmos の収集中に呼ぶ。範囲の枠を線で出す。HUDを隠している(F1)間は、出さない */
    public static void emitGizmos() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.gui.hud.isHidden()) return;
        String dimension = mc.level.dimension().identifier().toString();
        UUID selected = NpcManager.highlightedId();
        for (NpcData d : NpcManager.defs()) {
            if (!is(d) || NpcManager.isHidden(d) || !d.dimension().equals(dimension)) continue;
            int color = d.id().equals(selected) ? SELECTED_COLOR : COLOR;
            double hx = size(d, SIZE_X) / 2.0;
            double hy = size(d, SIZE_Y) / 2.0;
            double hz = size(d, SIZE_Z) / 2.0;
            Vec3[] c = new Vec3[8];
            for (int i = 0; i < 8; i++) {
                c[i] = new Vec3(d.x() + ((i & 1) == 0 ? -hx : hx), d.y() + ((i & 2) == 0 ? -hy : hy),
                        d.z() + ((i & 4) == 0 ? -hz : hz));
            }
            for (int i = 0; i < 8; i++) {
                for (int bit = 1; bit < 8; bit <<= 1) {
                    if ((i & bit) == 0) Gizmos.line(c[i], c[i | bit], color, 2f);
                }
            }
        }
    }
}
