package net.kztmc.mc.cinema.ui.panel.world;

import java.util.ArrayList;
import java.util.List;

/**
 * A tone curve of straight lines. Channels: 0 = RGB, 1 = R, 2 = G, 3 = B.
 * Points are sorted by x, with x and y from 0 to 1. The first and last stay at x = 0 and x = 1 and only move in y. The default
 * (0,0) to (1,1) changes nothing.
 */
public final class ToneCurve {
    private ToneCurve() {}

    static final int CHANNELS = 4;
    public static final int MAX_POINTS = 16;
    /** Smallest distance in x between points */
    public static final float GAP = 0.02f;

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

    public static boolean isDefault(int c) {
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

    /** Returns the index, or -1 if there are too many points or another one is too close */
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

    /** The end points only move in y, and others cannot pass their neighbors */
    static void move(int c, int i, float x, float y) {
        List<float[]> l = CH.get(c);
        float[] p = l.get(i);
        p[1] = clamp01(y);
        if (i == 0 || i == l.size() - 1) return;
        float lo = l.get(i - 1)[0] + GAP, hi = l.get(i + 1)[0] - GAP;
        p[0] = Math.max(lo, Math.min(hi, clamp01(x)));
    }

    /** The end points cannot be removed */
    static boolean remove(int c, int i) {
        List<float[]> l = CH.get(c);
        if (i <= 0 || i >= l.size() - 1) return false;
        l.remove(i);
        return true;
    }

    /** Output for the input x */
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

    /** For saving: x, y, x, y, ... */
    public static float[] flat(int c) {
        List<float[]> l = CH.get(c);
        float[] f = new float[l.size() * 2];
        for (int i = 0; i < l.size(); i++) {
            f[i * 2] = l.get(i)[0];
            f[i * 2 + 1] = l.get(i)[1];
        }
        return f;
    }

    /** For loading. Invalid data becomes a straight line */
    public static void setFlat(int c, float[] f) {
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
