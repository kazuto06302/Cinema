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
 * 面の上に引いた線の一覧(ワールドごとに保存)。1本の線 = 面(向き・面の上の座標系・面の縁までの広がり)と、1点目(面の縁の上)・2点目(面の上のどこでも)、ぼかし、明暗。
 * 1点目から2点目へ向かう線分と、その両側に直角に面の縁まで伸ばした線がつくる帯が範囲で、範囲の中で、1点目の明暗が、2点目に向かって薄れていく。
 * 重ねるのは FaceLineOverlay。面は向きと位置で決まるので、地形のブロックにも、NPC の面にも、同じように引ける。
 */
public final class FaceLines {
    private FaceLines() {}

    public static final int MAX = 16;

    public static final class Line {
        public float nx, ny, nz;          // 面の向き(ワールド、長さ1)
        public float ux, uy, uz;          // 面の上の横方向(長さ1)。縦方向は cross(n, u)
        public double ox, oy, oz;         // 面の基準点(ワールド)
        public float e0, e1, f0, f1;      // 基準点から、面の縁までの距離(-u, +u, -v, +v)
        public double ax, ay, az;         // 1点目(面の縁の上)
        public double bx, by, bz;         // 2点目(面の上)
        public float blur = 0.8f;         // ぼかし(0..1)。1 に近いほど、1点目から、ずっとなだらかに薄れる
        public float level = -0.5f;       // 1点目の明暗(-1..1)。マイナス = 影(黒)、プラス = 光(明るく)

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

    /** 線を引くモード(右クリックで、1点目・2点目を指す)。面の選択も、一緒にオンになる */
    public static boolean drawMode;
    /** 1点目を指した直後(2点目を待っている)の線。なければ null */
    static Line pending;

    public static List<Line> all() {
        return LINES;
    }

    public static boolean isEmpty() {
        return LINES.isEmpty() && pending == null;
    }

    /**
     * クリックで読んだ面の情報を受け取る。r = {向き xyz, 位置 xyz, 横方向 u xyz, 縁までの距離 -u, +u, -v, +v}(13個、ワールド)。
     * 1回目は1点目(その面の、いちばん近い縁に吸着)、2回目は2点目(どこでもよい。1点目の面の上に落とす)で、線を加える。
     * 受け取れた(1点目を覚えた・線を加えた)なら true。
     */
    static boolean onPicked(double[] r) {
        if (r == null || r.length < 13) return false;
        if (pending == null) return start(r);
        // 2点目を、1点目の面の上に落とす
        Line l = pending;
        double off = (r[3] - l.ox) * l.nx + (r[4] - l.oy) * l.ny + (r[5] - l.oz) * l.nz;
        double bx = r[3] - l.nx * off, by = r[4] - l.ny * off, bz = r[5] - l.nz * off;
        double dx = bx - l.ax, dy = by - l.ay, dz = bz - l.az;
        if (dx * dx + dy * dy + dz * dz < 0.03 * 0.03) return false;   // 1点目とほぼ同じ
        l.bx = bx;
        l.by = by;
        l.bz = bz;
        pending = null;
        return add(l);
    }

    // 1点目: 面の座標系と縁までの広がりを決め、いちばん近い縁に吸着する
    private static boolean start(double[] r) {
        double nx = r[0], ny = r[1], nz = r[2];
        double px = r[3], py = r[4], pz = r[5];
        double[] n = {nx, ny, nz};
        double[] p = {px, py, pz};
        Line l = new Line();
        int axis = -1;
        for (int i = 0; i < 3; i++) {
            if (Math.abs(n[i]) > 0.99 && Math.abs(p[i] - Math.rint(p[i])) < 0.04) axis = i;
        }
        if (axis >= 0) {
            // ブロックの面: 面は、1ブロック(整数の座標の升目)。面の位置も、整数に揃える
            int a = (axis + 1) % 3, b = (axis + 2) % 3;
            double[] nn = new double[3];
            nn[axis] = Math.signum(n[axis]);
            p[axis] = Math.rint(p[axis]);
            double[] u = new double[3];
            u[a] = 1.0;
            double[] v = cross(nn, u);
            double pu = dot(p, u), pv = dot(p, v);
            double fu = Math.floor(pu), fv = Math.floor(pv);
            l.e0 = (float) (pu - fu);
            l.e1 = (float) (fu + 1.0 - pu);
            l.f0 = (float) (pv - fv);
            l.f1 = (float) (fv + 1.0 - pv);
            set(l, nn, u);
        } else {
            double len = Math.sqrt(nx * nx + ny * ny + nz * nz);
            if (!(len > 0.5)) return false;
            double[] nn = {nx / len, ny / len, nz / len};
            double[] u = {r[6], r[7], r[8]};
            double d = dot(u, nn);
            u = new double[] {u[0] - nn[0] * d, u[1] - nn[1] * d, u[2] - nn[2] * d};
            double ul = Math.sqrt(dot(u, u));
            if (!(ul > 0.5)) return false;
            u = new double[] {u[0] / ul, u[1] / ul, u[2] / ul};
            l.e0 = (float) Math.max(0.0, r[9]);
            l.e1 = (float) Math.max(0.0, r[10]);
            l.f0 = (float) Math.max(0.0, r[11]);
            l.f1 = (float) Math.max(0.0, r[12]);
            set(l, nn, u);
        }
        l.ox = p[0];
        l.oy = p[1];
        l.oz = p[2];
        if (l.e0 + l.e1 < 0.05f || l.f0 + l.f1 < 0.05f) return false;   // 面が小さすぎる・読めていない
        // いちばん近い縁に吸着(基準点から、その縁まで動かす)
        double[] u = {l.ux, l.uy, l.uz};
        double[] v = cross(new double[] {l.nx, l.ny, l.nz}, u);
        float best = l.e0;
        double[] dir = {-u[0], -u[1], -u[2]};
        if (l.e1 < best) {
            best = l.e1;
            dir = u;
        }
        if (l.f0 < best) {
            best = l.f0;
            dir = new double[] {-v[0], -v[1], -v[2]};
        }
        if (l.f1 < best) {
            best = l.f1;
            dir = v;
        }
        l.ax = l.ox + dir[0] * best;
        l.ay = l.oy + dir[1] * best;
        l.az = l.oz + dir[2] * best;
        pending = l;
        return true;
    }

    private static void set(Line l, double[] n, double[] u) {
        l.nx = (float) n[0];
        l.ny = (float) n[1];
        l.nz = (float) n[2];
        l.ux = (float) u[0];
        l.uy = (float) u[1];
        l.uz = (float) u[2];
    }

    private static double dot(double[] a, double[] b) {
        return a[0] * b[0] + a[1] * b[1] + a[2] * b[2];
    }

    private static double[] cross(double[] a, double[] b) {
        return new double[] {a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0]};
    }

    public static boolean waitingForEnd() {
        return pending != null;
    }

    public static void cancelPending() {
        pending = null;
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
                float ulen = (float) Math.sqrt(l.ux * l.ux + l.uy * l.uy + l.uz * l.uz);
                if (!(len > 0.5f) || !(ulen > 0.5f)) continue;   // 古い形式・壊れた線は、読まない
                l.nx /= len;
                l.ny /= len;
                l.nz /= len;
                l.ux /= ulen;
                l.uy /= ulen;
                l.uz /= ulen;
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
