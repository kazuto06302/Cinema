package net.kztmc.mc.cinema.ui.panel.world;

import java.util.ArrayList;
import java.util.List;

/**
 * The list of faces to darken or brighten: a direction in the world and a level.
 * Clicking a face adds its direction. FaceOverlay draws them, and WorldSettings saves them.
 */
public final class FaceRules {
    private FaceRules() {}

    /** Same as the array size in the shader */
    public static final int MAX = 32;

    public static final class Rule {
        public float x, y, z;
        public float level = -0.5f;        // -1 to 1. Negative = darker (-1 = black), positive = brighter (1 = twice as bright), 0 = unchanged

        public float dark() {
            return Math.max(0f, -level);
        }

        public float gain() {
            return Math.max(0f, level);
        }

        public Rule() {}

        Rule(float x, float y, float z, float level) {
            this.x = x;
            this.y = y;
            this.z = z;
            this.level = level;
        }

        /** ARGB. x, y and z become red, green and blue, like in a normal map */
        public int color() {
            int r = Math.round((clamp(x) * 0.5f + 0.5f) * 255);
            int g = Math.round((clamp(y) * 0.5f + 0.5f) * 255);
            int b = Math.round((clamp(z) * 0.5f + 0.5f) * 255);
            return 0xFF000000 | r << 16 | g << 8 | b;
        }

        private static float clamp(float v) {
            return Math.max(-1f, Math.min(1f, v));
        }
    }

    private static final List<Rule> RULES = new ArrayList<>();

    public static List<Rule> all() {
        return RULES;
    }

    public static boolean isEmpty() {
        return RULES.isEmpty();
    }

    /** Also corrects lengths and levels */
    public static void setAll(List<Rule> list) {
        RULES.clear();
        if (list == null) return;
        for (Rule r : list) {
            if (r == null || RULES.size() >= MAX) continue;
            float len = (float) Math.sqrt(r.x * r.x + r.y * r.y + r.z * r.z);
            if (!(len > 0.5f) || Float.isInfinite(len)) continue;
            RULES.add(new Rule(r.x / len, r.y / len, r.z / len, Math.clamp(r.level, -1f, 1f)));
        }
    }

    /** Adds a direction. Returns the new index, the index of an existing rule with the same direction, or -1 if there are too many */
    /** Sets the length to 1 and snaps to an axis within SNAP degrees. Null if it is unusable */
    public static float[] snap(float nx, float ny, float nz) {
        float len = (float) Math.sqrt(nx * nx + ny * ny + nz * nz);
        if (!(len > 0.5f)) return null;
        nx /= len;
        ny /= len;
        nz /= len;
        float ax = Math.abs(nx), ay = Math.abs(ny), az = Math.abs(nz);
        float m = Math.max(ax, Math.max(ay, az));
        if (m > Math.cos(Math.toRadians(FaceSelect.SNAP))) {
            if (ax == m) {
                nx = Math.signum(nx); ny = 0f; nz = 0f;
            } else if (ay == m) {
                nx = 0f; ny = Math.signum(ny); nz = 0f;
            } else {
                nx = 0f; ny = 0f; nz = Math.signum(nz);
            }
        }
        return new float[] {nx, ny, nz};
    }

    public static int add(float nx, float ny, float nz, float level) {
        float[] n = snap(nx, ny, nz);
        if (n == null) return -1;
        nx = n[0];
        ny = n[1];
        nz = n[2];
        float same = (float) Math.cos(Math.toRadians(FaceSelect.tolerance));
        for (int i = 0; i < RULES.size(); i++) {
            Rule r = RULES.get(i);
            if (r.x * nx + r.y * ny + r.z * nz > same) return i;
        }
        if (RULES.size() >= MAX) return -1;
        RULES.add(new Rule(nx, ny, nz, Math.clamp(level, -1f, 1f)));
        return RULES.size() - 1;
    }

    public static void remove(int index) {
        if (index >= 0 && index < RULES.size()) RULES.remove(index);
    }

    public static void clear() {
        RULES.clear();
    }

    /** Up, down, north and so on if it is on an axis, otherwise the numbers */
    public static String directionKey(Rule r) {
        float e = 0.001f;
        if (Math.abs(r.y - 1f) < e) return "U";
        if (Math.abs(r.y + 1f) < e) return "D";
        if (Math.abs(r.z + 1f) < e) return "N";
        if (Math.abs(r.z - 1f) < e) return "S";
        if (Math.abs(r.x - 1f) < e) return "E";
        if (Math.abs(r.x + 1f) < e) return "W";
        return null;
    }
}
