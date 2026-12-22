package net.kztmc.mc.cinema.ui.panel.world;

import java.util.ArrayList;
import java.util.List;

/**
 * 向きごとに、上から重ねる黒の濃さ(0 = そのまま、1 = 真っ黒)。
 * 向きは、NMS(法線マップのシェーダー)がブロックに描く6つの面の向きだけ: 東西・上下・南北。(x, y, z) は、それぞれ -1・0・1 で、x: 東が +、y: 上が +、z: 南が +。
 * 色は、NMS と同じ(向きの x・y・z を赤・緑・青にした色)。実際に重ねるのは FaceOverlay。
 * 描き終わった画面の深度から、各画素の面の向きを割り出して、近い向きの濃さを混ぜて黒を重ねる(Iris のパックの上からでも効く)。
 * 配列は、3×3×3 の番号(index)で持つ。使うのは、6つの面の番号だけ。
 */
public final class FaceLight {
    private FaceLight() {}

    public static final int COUNT = 27;   // 3×3×3(まん中は使わない)
    private static final float[] alpha = new float[COUNT];

    public static int index(int x, int y, int z) {
        return (x + 1) * 9 + (y + 1) * 3 + (z + 1);
    }

    public static float alpha(int x, int y, int z) {
        return alpha[index(x, y, z)];
    }

    /** 向きに重ねる黒の濃さを決める(0..1) */
    public static void setAlpha(int x, int y, int z, float value) {
        alpha[index(x, y, z)] = Math.clamp(value, 0f, 1f);
    }

    public static boolean isDefault() {
        for (float a : alpha) if (a > 0f) return false;
        return true;
    }

    public static float[] all() {
        return alpha.clone();
    }

    public static void setAll(float[] values) {
        for (int i = 0; i < COUNT; i++) alpha[i] = Math.clamp(values[i], 0f, 1f);
    }

    public static void reset() {
        java.util.Arrays.fill(alpha, 0f);
    }

    /** 含む軸の数(1 = 面、2 = 辺、3 = 角)が kind の向きを、決まった順で並べる。{x, y, z} */
    public static List<int[]> directions(int kind) {
        List<int[]> list = new ArrayList<>();
        if (kind == 1) {   // 上・下・北・南・東・西
            list.add(new int[] {0, 1, 0});
            list.add(new int[] {0, -1, 0});
            list.add(new int[] {0, 0, -1});
            list.add(new int[] {0, 0, 1});
            list.add(new int[] {1, 0, 0});
            list.add(new int[] {-1, 0, 0});
            return list;
        }
        for (int z : new int[] {-1, 0, 1}) {
            for (int x : new int[] {1, -1, 0}) {
                for (int y : new int[] {1, -1, 0}) {
                    int n = (x != 0 ? 1 : 0) + (y != 0 ? 1 : 0) + (z != 0 ? 1 : 0);
                    if (n == kind) list.add(new int[] {x, y, z});
                }
            }
        }
        return list;
    }

    /** 向きの名前: 北(N)・南(S) → 東(E)・西(W) → 上(U)・下(D) の順に並べた頭文字 */
    public static String name(int x, int y, int z) {
        StringBuilder s = new StringBuilder();
        if (z < 0) s.append('N'); else if (z > 0) s.append('S');
        if (x > 0) s.append('E'); else if (x < 0) s.append('W');
        if (y > 0) s.append('U'); else if (y < 0) s.append('D');
        return s.toString();
    }

    /**
     * 向きの色(ARGB)。法線マップと同じ色分け: 向きの (x, y, z) を、赤・緑・青にする(-1..1 を 0..1 に直す)。
     * 東 = 赤が強い、上 = 緑が強い、南 = 青が強い(反対の向きは、その色が弱い)。辺・角は、向きを長さ1にそろえてから色にする。
     */
    public static int color(int x, int y, int z) {
        double len = Math.sqrt(x * x + y * y + z * z);
        int r = (int) Math.round((x / len * 0.5 + 0.5) * 255);
        int g = (int) Math.round((y / len * 0.5 + 0.5) * 255);
        int b = (int) Math.round((z / len * 0.5 + 0.5) * 255);
        return 0xFF000000 | r << 16 | g << 8 | b;
    }
}
