package net.kztmc.mc.cinema.ui.panel.world;

import java.util.ArrayList;
import java.util.List;

/**
 * 折れ線のトーンカーブ。チャンネルは、0 = RGB(全体)、1 = R、2 = G、3 = B。
 * 各チャンネルは、x(入力)の小さい順に並んだ点(x, y。どちらも 0..1)で、点と点の間は、まっすぐつなぐ。
 * 先頭は x = 0、最後は x = 1 に固定(y だけ動かせる)。最初は (0,0) と (1,1)(=何も変えない)。
 */
final class ToneCurve {
    private ToneCurve() {}

    static final int CHANNELS = 4;
    static final int MAX_POINTS = 16;
    /** 点と点の、x の最小の間隔 */
    static final float GAP = 0.02f;

    private static final List<List<float[]>> CH = new ArrayList<>();

    static {
        for (int c = 0; c < CHANNELS; c++) CH.add(identity());
    }

    private static List<float[]> identity() {
        List<float[]> l = new ArrayList<>();
        l.add(new float[] {0f, 0f});
        l.add(new float[] {1f, 1f});
        return l;
    }

    static List<float[]> points(int c) {
        return CH.get(c);
    }

    static boolean isDefault(int c) {
        List<float[]> l = CH.get(c);
        return l.size() == 2 && l.get(0)[1] == 0f && l.get(1)[1] == 1f;
    }

    static boolean isDefault() {
        for (int c = 0; c < CHANNELS; c++) if (!isDefault(c)) return false;
        return true;
    }

    static void reset(int c) {
        CH.set(c, identity());
    }

    static void reset() {
        for (int c = 0; c < CHANNELS; c++) reset(c);
    }

    private static float clamp01(float v) {
        return v < 0f ? 0f : Math.min(v, 1f);
    }

    /** 点を足す。足した点の番号。いっぱい・近すぎるときは -1 */
    static int add(int c, float x, float y) {
        List<float[]> l = CH.get(c);
        if (l.size() >= MAX_POINTS) return -1;
        x = clamp01(x);
        y = clamp01(y);
        int at = 0;
        while (at < l.size() && l.get(at)[0] < x) at++;
        if (at > 0 && x - l.get(at - 1)[0] < GAP) return -1;
        if (at < l.size() && l.get(at)[0] - x < GAP) return -1;
        l.add(at, new float[] {x, y});
        return at;
    }

    /** i 番目の点を動かす(両端は y だけ。間の点は、隣の点を越えない) */
    static void move(int c, int i, float x, float y) {
        List<float[]> l = CH.get(c);
        float[] p = l.get(i);
        p[1] = clamp01(y);
        if (i == 0 || i == l.size() - 1) return;
        float lo = l.get(i - 1)[0] + GAP, hi = l.get(i + 1)[0] - GAP;
        p[0] = Math.max(lo, Math.min(hi, clamp01(x)));
    }

    /** 間の点を消す(両端は消せない) */
    static boolean remove(int c, int i) {
        List<float[]> l = CH.get(c);
        if (i <= 0 || i >= l.size() - 1) return false;
        l.remove(i);
        return true;
    }

    /** 入力 x での出力 */
    static float eval(int c, float x) {
        List<float[]> l = CH.get(c);
        float[] p0 = l.get(0);
        if (x <= p0[0]) return p0[1];
        for (int i = 1; i < l.size(); i++) {
            float[] p1 = l.get(i);
            if (x <= p1[0]) {
                float t = (x - p0[0]) / Math.max(p1[0] - p0[0], 1e-5f);
                return p0[1] + (p1[1] - p0[1]) * t;
            }
            p0 = p1;
        }
        return p0[1];
    }

    /** 保存用: x, y, x, y, ... */
    static float[] flat(int c) {
        List<float[]> l = CH.get(c);
        float[] f = new float[l.size() * 2];
        for (int i = 0; i < l.size(); i++) {
            f[i * 2] = l.get(i)[0];
            f[i * 2 + 1] = l.get(i)[1];
        }
        return f;
    }

    /** 読み込み用。壊れていたり、足りなかったりしたら、何も変えない形(まっすぐ)にする */
    static void setFlat(int c, float[] f) {
        reset(c);
        if (f == null || f.length < 4 || f.length % 2 != 0 || f.length / 2 > MAX_POINTS) return;
        List<float[]> l = new ArrayList<>();
        for (int i = 0; i < f.length; i += 2) {
            if (Float.isNaN(f[i]) || Float.isNaN(f[i + 1])) return;
            l.add(new float[] {clamp01(f[i]), clamp01(f[i + 1])});
        }
        if (l.get(0)[0] != 0f || l.get(l.size() - 1)[0] != 1f) return;
        for (int i = 1; i < l.size(); i++) if (l.get(i)[0] - l.get(i - 1)[0] < GAP * 0.5f) return;
        CH.set(c, l);
    }
}
