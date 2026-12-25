package net.kztmc.mc.cinema.ui.panel.world;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import net.fabricmc.loader.api.FabricLoader;
import net.kztmc.mc.cinema.Cinema;

/**
 * 面の上に引いた線の一覧(ワールドごとに保存)。1本の線 = 面(向きと、面の上の1点)と、その面の上の始点・終点、太さ、ぼかし、明暗。
 * 線に沿って、面の上に、影(黒)か光(明るさ)を重ねる。重ねるのは FaceLineOverlay。
 * 面は向きと位置で決まるので、地形のブロックにも、NPC の面にも、同じように引ける。
 */
public final class FaceLines {
    private FaceLines() {}

    public static final int MAX = 16;

    public static final class Line {
        public float nx, ny, nz;          // 面の向き(ワールド、長さ1)
        public double ax, ay, az;         // 始点(ワールド)
        public double bx, by, bz;         // 終点(ワールド。面の上)
        public float width = 0.08f;       // 太さ(ブロック)
        public float blur = 0.5f;         // ぼかし(0..1)
        public float level = -0.5f;       // -1..1。マイナス = 影(黒)、プラス = 光(明るく)

        public float dark() {
            return Math.max(0f, -level);
        }

        public float gain() {
            return Math.max(0f, level);
        }
    }

    private static final List<Line> LINES = new ArrayList<>();
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static String world;
    private static boolean dirty;
    private static long lastWrite;

    /** 線を引くモード(右クリックで、始点・終点を指す)。面の選択も、一緒にオンになる */
    public static boolean drawMode;
    /** 始点を指した直後(終点を待っている)の、面の向きと始点。なければ null */
    static float[] pendingNormal;
    static double[] pendingStart;

    public static List<Line> all() {
        return LINES;
    }

    public static boolean isEmpty() {
        return LINES.isEmpty();
    }

    /**
     * クリックで読んだ、面の向きと位置({向き xyz, 位置 xyz})を受け取る。1回目は始点、2回目は終点(同じ面の上)で、線を加える。
     * 受け取れた(始点を覚えた・線を加えた)なら true。
     */
    static boolean onPicked(double[] r) {
        if (r == null) return false;
        float[] n = FaceRules.snap((float) r[0], (float) r[1], (float) r[2]);
        if (n == null) return false;
        double[] p = {r[3], r[4], r[5]};
        if (pendingStart == null) {
            // 面の向きが軸に揃っているなら、面の位置(軸の方向の座標)を、ブロックの境目に揃える(ブロックの面は、整数の座標)
            snapToGrid(n, p);
            pendingNormal = n;
            pendingStart = p;
            return true;
        }
        if (n[0] * pendingNormal[0] + n[1] * pendingNormal[1] + n[2] * pendingNormal[2] < 0.95f) return false;   // 違う面
        // 終点を、始点の面の上に落とす
        double off = (p[0] - pendingStart[0]) * pendingNormal[0] + (p[1] - pendingStart[1]) * pendingNormal[1]
                + (p[2] - pendingStart[2]) * pendingNormal[2];
        double bx = p[0] - pendingNormal[0] * off, by = p[1] - pendingNormal[1] * off, bz = p[2] - pendingNormal[2] * off;
        double dx = bx - pendingStart[0], dy = by - pendingStart[1], dz = bz - pendingStart[2];
        if (dx * dx + dy * dy + dz * dz < 0.03 * 0.03) return false;   // 始点とほぼ同じ
        Line line = new Line();
        line.nx = pendingNormal[0];
        line.ny = pendingNormal[1];
        line.nz = pendingNormal[2];
        line.ax = pendingStart[0];
        line.ay = pendingStart[1];
        line.az = pendingStart[2];
        line.bx = bx;
        line.by = by;
        line.bz = bz;
        boolean added = add(line);
        cancelPending();
        return added;
    }

    // 向きが軸に揃っているとき、その軸の座標が、整数に近ければ(0.04 以内)、整数にする
    private static void snapToGrid(float[] n, double[] p) {
        for (int i = 0; i < 3; i++) {
            if (Math.abs(n[i]) > 0.99f) {
                double r = Math.rint(p[i]);
                if (Math.abs(p[i] - r) < 0.04) p[i] = r;
            }
        }
    }

    public static boolean waitingForEnd() {
        return pendingStart != null;
    }

    public static void cancelPending() {
        pendingNormal = null;
        pendingStart = null;
    }

    public static void setDrawMode(boolean on) {
        drawMode = on;
        if (!on) cancelPending();
    }

    public static boolean add(Line line) {
        if (LINES.size() >= MAX) return false;
        LINES.add(line);
        markDirty();
        return true;
    }

    public static void remove(int index) {
        if (index >= 0 && index < LINES.size()) {
            LINES.remove(index);
            markDirty();
        }
    }

    public static void clear() {
        LINES.clear();
        markDirty();
    }

    public static void markDirty() {
        dirty = true;
    }

    /** 毎フレーム呼んでよい。変更があり、前回の書き込みから間があいていれば、書く */
    public static void flush() {
        if (dirty && System.currentTimeMillis() - lastWrite >= 500) saveWorld();
    }

    private static Path file(String worldKey) {
        return FabricLoader.getInstance().getConfigDir().resolve("cinema").resolve(worldKey + ".facelines.json");
    }

    /** ワールドに入ったとき */
    public static void loadWorld(String worldKey) {
        world = worldKey;
        LINES.clear();
        cancelPending();
        drawMode = false;
        dirty = false;
        Path path = file(worldKey);
        try {
            if (!Files.exists(path)) return;
            Line[] read = GSON.fromJson(Files.readString(path), Line[].class);
            if (read == null) return;
            for (Line l : read) {
                if (l == null || LINES.size() >= MAX) continue;
                float len = (float) Math.sqrt(l.nx * l.nx + l.ny * l.ny + l.nz * l.nz);
                if (!(len > 0.5f)) continue;
                l.nx /= len;
                l.ny /= len;
                l.nz /= len;
                l.width = Math.clamp(l.width, 0.005f, 4f);
                l.blur = Math.clamp(l.blur, 0f, 1f);
                l.level = Math.clamp(l.level, -1f, 1f);
                LINES.add(l);
            }
        } catch (IOException | RuntimeException e) {
            Cinema.LOGGER.warn("[Cinema] could not read {}", path, e);
        }
    }

    public static void saveWorld() {
        dirty = false;
        lastWrite = System.currentTimeMillis();
        if (world == null) return;
        try {
            Path path = file(world);
            Files.createDirectories(path.getParent());
            Files.writeString(path, GSON.toJson(LINES));
        } catch (IOException e) {
            Cinema.LOGGER.warn("[Cinema] could not write the face lines", e);
        }
    }

    /** ワールドを出たとき */
    public static void leaveWorld() {
        if (world != null && dirty) saveWorld();
        world = null;
        LINES.clear();
        cancelPending();
        drawMode = false;
    }
}
