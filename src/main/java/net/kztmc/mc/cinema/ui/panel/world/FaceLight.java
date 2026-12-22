package net.kztmc.mc.cinema.ui.panel.world;

import net.minecraft.client.Minecraft;
import net.minecraft.core.Direction;
import org.joml.Vector3f;
import org.joml.Vector3fc;

/**
 * 面ごとに、上から黒を重ねる(濃さ = 透明度の逆)。上・下・北・南・西・東の6面。
 * 黒を重ねる = 色に (1 − 濃さ) を掛けるのと同じなので、内部では、倍率として持つ。
 * ブロック: バニラの「面ごとの陰影」(CardinalLighting)の値に、倍率を掛ける(頂点色に焼かれるので、Iris のパックが頂点色を使っていれば、その上でも効く)。
 * エンティティ: バニラのシェーダーは、2つの光の向きから陰影を出すので、その2つの向きを組み替えて、6面それぞれの明るさにする
 * (シェーダーは変えない)。バニラの式は 明るさ = 0.4 + 0.6 × 光(最大 1)なので、エンティティは、0.4〜1.0 の範囲でしか変えられない。
 * 値を変えたら、少し待ってから、チャンクを作り直す(ブロックの反映)・ライトを送り直す(エンティティの反映)。
 */
public final class FaceLight {
    private FaceLight() {}

    public static final float MIN = 0f, MAX = 1f;   // 倍率(= 1 − 黒の濃さ)
    private static final float AMBIENT = 0.4f, POWER = 0.6f;   // バニラの、エンティティの陰影の式(light.glsl)
    private static final long SETTLE_MS = 300;                  // 最後の変更から、これだけ待って反映する

    // Direction.ordinal() の順: DOWN, UP, NORTH, SOUTH, WEST, EAST
    private static final float[] factors = {1f, 1f, 1f, 1f, 1f, 1f};
    private static boolean pending;
    private static long changedAt;

    public static float factor(Direction d) {
        return factors[d.ordinal()];
    }

    /** 面に重ねる黒の濃さ 0..1(0 = そのまま、1 = 真っ黒)。倍率 = 1 − 濃さ */
    public static float alpha(Direction d) {
        return 1f - factors[d.ordinal()];
    }

    /** 面に重ねる黒の濃さを決める(0..1) */
    public static void setAlpha(Direction d, float alpha) {
        set(d, 1f - alpha);
    }

    public static boolean isDefault() {
        for (float f : factors) if (f != 1f) return false;
        return true;
    }

    public static float[] all() {
        return factors.clone();
    }

    /** 保存した値の読み込み(反映の予約は、しない。ワールドを読み込むときに、その値で作られる) */
    public static void setAll(float[] values) {
        for (int i = 0; i < 6; i++) factors[i] = Math.clamp(values[i], MIN, MAX);
    }

    public static void set(Direction d, float value) {
        float v = Math.clamp(value, MIN, MAX);
        if (factors[d.ordinal()] == v) return;
        factors[d.ordinal()] = v;
        pending = true;
        changedAt = System.currentTimeMillis();
    }

    public static void reset() {
        for (int i = 0; i < 6; i++) factors[i] = 1f;
        pending = true;
        changedAt = System.currentTimeMillis();
    }

    /** 毎 tick 呼ぶ。変更が落ち着いたら、反映する */
    public static void tick(Minecraft mc) {
        if (!pending || System.currentTimeMillis() - changedAt < SETTLE_MS) return;
        pending = false;
        if (mc.level == null) return;
        // ブロックの陰影は、チャンクの作り直しで反映される(バイオームの切り替え(BiomeOverride)と同じ呼び方)
        mc.levelRenderer.invalidateCompiledGeometry(mc.level, mc.options, mc.gameRenderer.mainCamera(), mc.getBlockColors());
        mc.gameRenderer.lighting().updateLevel(mc.level.dimensionType().cardinalLightType());   // エンティティの光
    }

    /**
     * エンティティ用の、2つの光の向き。バニラの向き(d0, d1)を、6面それぞれの明るさ(元の明るさ × 倍率、0.4〜1.0)になる向きに組み替える。
     * 倍率が全部 1 のときは null(そのまま)。
     * 組み替え: d0 = (東, 上, 南)、d1 = (-西, -下, -北) の「光の強さ」にすると、各面には、どちらか片方の光だけが当たる。
     */
    public static Vector3f[] entityLights(Vector3fc d0, Vector3fc d1) {
        if (isDefault()) return null;
        float[] c = new float[6];
        for (Direction d : Direction.values()) {
            float nx = d.getStepX(), ny = d.getStepY(), nz = d.getStepZ();
            float light = Math.max(0f, d0.x() * nx + d0.y() * ny + d0.z() * nz)
                    + Math.max(0f, d1.x() * nx + d1.y() * ny + d1.z() * nz);
            float base = Math.min(1f, light * POWER + AMBIENT);
            float target = Math.clamp(base * factors[d.ordinal()], AMBIENT, 1f);
            c[d.ordinal()] = (target - AMBIENT) / POWER;
        }
        Vector3f a = new Vector3f(c[Direction.EAST.ordinal()], c[Direction.UP.ordinal()], c[Direction.SOUTH.ordinal()]);
        Vector3f b = new Vector3f(-c[Direction.WEST.ordinal()], -c[Direction.DOWN.ordinal()], -c[Direction.NORTH.ordinal()]);
        return new Vector3f[] {a, b};
    }
}
