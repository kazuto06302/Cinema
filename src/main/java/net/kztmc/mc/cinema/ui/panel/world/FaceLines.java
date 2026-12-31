package net.kztmc.mc.cinema.ui.panel.world;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import net.fabricmc.loader.api.FabricLoader;
import net.kztmc.mc.cinema.Cinema;
import net.kztmc.mc.cinema.npc.NpcStorage;

/**
 * Lines on faces, saved per world. A line has a face, a first point on its edge, a second point anywhere on it, a blur and a
 * level.
 * It covers a band between both points, reaching to the edges on both sides, and fades from the first point to the second.
 * Faces are only a direction and a position, so this works for terrain as well as NPCs. FaceLineOverlay draws them.
 */
public final class FaceLines {
    private FaceLines() {}

    public static final int MAX = 16;

    public static final class Line {
        public float nx, ny, nz;          // Direction of the face, length 1
        public float ux, uy, uz;          // Horizontal axis on the face, length 1. The vertical one is cross(n, u)
        public double ox, oy, oz;         // Origin of the face in the world
        public float e0, e1, f0, f1;      // Distance from the origin to the edges at -u, +u, -v and +v
        public double ax, ay, az;         // First point, on an edge
        public double bx, by, bz;         // Second point, on the face
        public float blur = 0.8f;         // 0 to 1. Higher values fade more gradually
        public float level = -0.5f;       // -1 to 1. Negative = shadow, positive = light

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

    /** Right-click sets the first and then the second point. Also turns on face selection */
    public static boolean drawMode;
    /** Waiting for its second point, or null */
    static Line pending;

    public static List<Line> all() {
        return LINES;
    }

    public static boolean isEmpty() {
        return LINES.isEmpty() && pending == null;
    }

    /**
     * r: direction xyz, position xyz, u axis xyz, distance to the edges at -u, +u, -v, +v (13 values, in the world).
     * The first call sets the first point, on the closest edge. The second call sets the second point and adds the line. Returns
     * true if the point was accepted.
     */
    static boolean onPicked(double[] r) {
        if (r == null || r.length < 13) return false;
        if (pending == null) return start(r);
        return finish(r[3], r[4], r[5]);
    }

    /** The line whose point is being dragged, or null, and which point (0 = first, 1 = second) */
    static Line dragLine;
    static int dragWhich;
    /** Candidate for the second point below the cursor, or null if it is not on the face */
    static double[] preview;

    public static boolean dragging() {
        return dragLine != null;
    }

    public static void endDrag() {
        if (dragLine != null && dragLine != pending) markDirty();
        dragLine = null;
    }

    /** Keeps a point within the face. edge also moves it to the closest edge */
    static double[] inFace(Line l, double[] p, boolean edge) {
        double[] n = {l.nx, l.ny, l.nz};
        double[] u = {l.ux, l.uy, l.uz};
        double[] v = cross(n, u);
        double[] r = {p[0] - l.ox, p[1] - l.oy, p[2] - l.oz};
        double s = Math.max(-l.e0, Math.min(l.e1, dot(r, u)));
        double t = Math.max(-l.f0, Math.min(l.f1, dot(r, v)));
        if (edge) {
            double d0 = s + l.e0, d1 = l.e1 - s, d2 = t + l.f0, d3 = l.f1 - t;
            double m = Math.min(Math.min(d0, d1), Math.min(d2, d3));
            if (m == d0) s = -l.e0;
            else if (m == d1) s = l.e1;
            else if (m == d2) t = -l.f0;
            else t = l.f1;
        }
        return new double[] {l.ox + u[0] * s + v[0] * t, l.oy + u[1] * s + v[1] * t, l.oz + u[2] * s + v[2] * t};
    }

    /** margin: how far outside still counts */
    static boolean inside(Line l, double[] p, double margin) {
        double[] u = {l.ux, l.uy, l.uz};
        double[] v = cross(new double[] {l.nx, l.ny, l.nz}, u);
        double[] r = {p[0] - l.ox, p[1] - l.oy, p[2] - l.oz};
        double s = dot(r, u), t = dot(r, v);
        return s >= -l.e0 - margin && s <= l.e1 + margin && t >= -l.f0 - margin && t <= l.f1 + margin;
    }

    /** The first point stays on an edge, the second one within the face */
    static void movePoint(Line l, int which, double[] hit) {
        double[] q = inFace(l, hit, which == 0);
        if (which == 0) {
            l.ax = q[0];
            l.ay = q[1];
            l.az = q[2];
        } else {
            l.bx = q[0];
            l.by = q[1];
            l.bz = q[2];
        }
    }

    /**
     * Sets the second point and adds the line. Returns false if it is off the face, too close to the first point, or there are
     * too many lines
     */
    static boolean finish(double px, double py, double pz) {
        Line l = pending;
        if (l == null) return false;
        if (!inside(l, new double[] {px, py, pz}, 0.02)) return false;   // It has to be on the same face as the first point
        // Project it onto the face to be exact
        double off = (px - l.ox) * l.nx + (py - l.oy) * l.ny + (pz - l.oz) * l.nz;
        double bx = px - l.nx * off, by = py - l.ny * off, bz = pz - l.nz * off;
        double dx = bx - l.ax, dy = by - l.ay, dz = bz - l.az;
        if (dx * dx + dy * dy + dz * dz < 0.03 * 0.03) return false;   // Almost the same as the first point
        l.bx = bx;
        l.by = by;
        l.bz = bz;
        pending = null;
        return add(l);
    }

    // Sets up the face and moves the first point to the closest edge
    private static boolean start(double[] r) {
        if (LINES.size() >= MAX) return false;   // The line could not be added anyway, so refuse the first point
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
            // Block faces are one block large and lie on whole coordinates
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
        if (l.e0 + l.e1 < 0.05f || l.f0 + l.f1 < 0.05f) return false;   // The face is too small or was not read correctly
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
        if (!on) {
            endDrag();   // The screen was closed while dragging a point
            cancelPending();
        }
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
        WorldSettings.changed();
        dirty = true;
    }

    /** Can be called every frame. Saves changes if the last save was a while ago */
    public static void flush() {
        if (dirty && System.currentTimeMillis() - lastWrite >= 500) saveWorld();
    }

    static void saveIfDirty() {
        if (dirty) saveWorld();
    }

    private static Path file(String worldKey) {
        return FabricLoader.getInstance().getConfigDir().resolve("cinema").resolve(worldKey + ".facelines.json");
    }

    static String toJson() {
        return GSON.toJson(LINES);
    }

    /** For undo */
    static void fromJson(String json) {
        dragLine = null;
        cancelPending();
        LINES.clear();
        Collections.addAll(LINES, GSON.fromJson(json, Line[].class));
        dirty = true;
    }

    public static void loadWorld(String worldKey) {
        world = worldKey;
        LINES.clear();
        dragLine = null;
        cancelPending();
        drawMode = false;
        dirty = false;
        Path path = file(worldKey);
        NpcStorage.unprotect(path);
        try {
            if (!Files.exists(path)) return;
            Line[] read = GSON.fromJson(Files.readString(path), Line[].class);
            if (read == null) return;
            for (Line l : read) {
                if (l == null || LINES.size() >= MAX) continue;
                float len = (float) Math.sqrt(l.nx * l.nx + l.ny * l.ny + l.nz * l.nz);
                float ulen = (float) Math.sqrt(l.ux * l.ux + l.uy * l.uy + l.uz * l.uz);
                if (!(len > 0.5f) || !(ulen > 0.5f)) continue;   // Skip old formats and broken lines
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
            NpcStorage.keepBroken(path);
        }
    }

    public static void saveWorld() {
        dirty = false;
        lastWrite = System.currentTimeMillis();
        if (world == null) return;
        try {
            Path path = file(world);
            if (!NpcStorage.isProtected(path)) NpcStorage.write(path, GSON.toJson(LINES));
        } catch (IOException e) {
            Cinema.LOGGER.warn("[Cinema] could not write the face lines", e);
        }
    }

    public static void leaveWorld() {
        endDrag();
        if (world != null && dirty) saveWorld();
        world = null;
        LINES.clear();
        cancelPending();
        drawMode = false;
    }
}
