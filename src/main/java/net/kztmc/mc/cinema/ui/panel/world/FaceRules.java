package net.kztmc.mc.cinema.ui.panel.world;

import java.util.ArrayList;
import java.util.List;

/**
 * 面の黒のルールの一覧。1つのルール = 面の向き(ワールドの向き、長さ1)と、その向きに重ねる黒の濃さ(0..1)と、明るさの上げ幅(0..1)。
 * 面の選択でクリックした面の向きが、ルールになる。同じ向き(許容角度 FaceSelect.tolerance の内側)の画素に、黒を重ねる。
 * 実際に重ねるのは FaceOverlay。一覧は WorldSettings が保存する。
 */
public final class FaceRules {
    private FaceRules() {}

    /** ルールの上限(シェーダーの配列の大きさと同じ) */
    public static final int MAX = 32;

    public static final class Rule {
        public float x, y, z;
        public float level = -0.5f;        // -1..1。マイナス = 黒(-1 で真っ黒)、プラス = 明るく(1 で、色を2倍にする)、0 = そのまま
        public float strength;             // 古い保存(黒の濃さ)の読み込み用。いまは使わない
        public float brightness;           // 古い保存(明るさ)の読み込み用。いまは使わない

        /** 黒の濃さ(0..1) */
        public float dark() {
            return Math.max(0f, -level);
        }

        /** 明るさの上げ幅(0..1) */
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

        /** 向きの色(ARGB)。NMS と同じ色分け(向きの x・y・z を赤・緑・青にする) */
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

    /** 保存した一覧を読み込む(長さ・濃さを整える) */
    public static void setAll(List<Rule> list) {
        RULES.clear();
        if (list == null) return;
        for (Rule r : list) {
            if (r == null || RULES.size() >= MAX) continue;
            float len = (float) Math.sqrt(r.x * r.x + r.y * r.y + r.z * r.z);
            if (!(len > 0.5f) || Float.isInfinite(len)) continue;
            float level = r.level;
            if (r.strength > 0f || r.brightness > 0f) {   // 古い保存(黒と明るさが別々だった): 明るさがあれば明るさ、なければ黒
                level = r.brightness > 0f ? Math.clamp(r.brightness, 0f, 1f) : -Math.clamp(r.strength, 0f, 1f);
            }
            RULES.add(new Rule(r.x / len, r.y / len, r.z / len, Math.clamp(level, -1f, 1f)));
        }
    }

    /**
     * クリックした面の向きを、ルールに加える。向きは、軸に近ければ軸にぴったり揃える。
     * 同じ向きのルールがすでにあるなら加えず、そのルールの番号を返す。上限なら -1。加えたなら、新しい番号。
     */
    /** 向きを、長さ1にして、軸(東西・南北・上下)に近ければ(SNAP 度の内)、軸にぴったり揃える。使えない向きは null */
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

    /** 向きの名前(一覧に出す)。軸に揃っていれば、上・下・北・南・東・西、そうでなければ、向きの数値 */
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
