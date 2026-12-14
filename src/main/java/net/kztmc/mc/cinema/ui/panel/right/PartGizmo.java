package net.kztmc.mc.cinema.ui.panel.right;

import java.util.Locale;
import net.kztmc.mc.cinema.entity.PartAxes;
import net.kztmc.mc.cinema.entity.PartEdits.Channel;
import net.kztmc.mc.cinema.ui.core.Modifiers;
import net.kztmc.mc.cinema.ui.panel.Theme;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;

// 本体のパーツを、軸の矢印のドラッグで動かす(移動・回転・拡大)
public final class PartGizmo {
    private PartGizmo() {}

    public enum Mode { MOVE, ROTATE, SCALE }

    // 値を読み書きする相手(右パネルが実装する)
    public interface Target {
        double get(Channel channel);
        void set(Channel channel, double value);

        /** 大きさの変更。リンクなら、3軸の割合を保つ(数値入力と同じ計算) */
        void setScale(int axis, double value, boolean linked);
    }

    public static Mode mode = Mode.MOVE;
    public static boolean scaleLinked = true;   // 大きさのリンク(右パネルのボタンと共有)

    private static final String[] AXES = {"X", "Y", "Z"};
    private static final double ROTATE_PER_PIXEL = 0.6;   // 回転: 1ドットあたりの度
    private static final double SCALE_PER_PIXEL = 0.5;    // 拡大: 1ドットあたりの%
    // 全体の回転の向き(矢印と直角にドラッグしたときの、回る向き)。逆に回るときは、その軸を -1 にする
    private static final double[] BODY_ROTATE_SIGN = {1, 1, 1};

    private static int axis = -1;          // ドラッグ中の軸
    private static double dirX, dirY;      // その軸の、画面上の向き(単位ベクトル)
    private static double pxPerUnit = 1;   // モデルの1ピクセルあたり、画面の何ドットか
    private static String label = "";

    public interface BodyTarget {
        double position(int axis);                    // ブロック
        void setPosition(int axis, double blocks);
        double rotation(int axis);                    // 度(X・Zは全体の回転、Yは体の向き)
        void setRotation(int axis, double degrees);
    }

    public static boolean dragging() {
        return axis >= 0;
    }

    /** Draw the editor axes as stable GUI lines, outside the shader pack's world composite. */
    public static void drawAxes(GuiGraphicsExtractor g, String path, int clipRight, int screenHeight) {
        if (!PartAxes.hasData(path)) return;

        g.enableScissor(0, 0, clipRight, screenHeight);
        for (int i = 0; i < 3; i++) {
            double[] s = ViewProjection.segment(PartAxes.origin(), PartAxes.tip(i));
            if (s == null) continue;
            int color = PartAxes.hovered == i ? Theme.lerp(PartAxes.color(i), 0xFFFFFFFF, 0.6f) : PartAxes.color(i);
            int width = Theme.u(PartAxes.hovered == i ? 2 : 1);
            drawLine(g, s[0], s[1], s[2], s[3], color, Math.max(1, width));
        }
        g.disableScissor();
    }

    /** AABB の12本の辺を、GUI の線で描く(ブロックの選択の輪郭) */
    public static void drawBox(GuiGraphicsExtractor g, net.minecraft.world.phys.AABB b, int color, int clipRight, int screenHeight) {
        double[][] c = new double[8][];
        for (int i = 0; i < 8; i++) {
            c[i] = new double[] {(i & 1) == 0 ? b.minX : b.maxX, (i & 2) == 0 ? b.minY : b.maxY, (i & 4) == 0 ? b.minZ : b.maxZ};
        }
        g.enableScissor(0, 0, clipRight, screenHeight);
        int width = Math.max(1, Theme.u(1));
        for (int i = 0; i < 8; i++) {
            for (int bit = 1; bit <= 4; bit <<= 1) {
                if ((i & bit) != 0) continue;
                int j = i | bit;
                double[] s = ViewProjection.segment(
                        new net.minecraft.world.phys.Vec3(c[i][0], c[i][1], c[i][2]),
                        new net.minecraft.world.phys.Vec3(c[j][0], c[j][1], c[j][2]));
                if (s != null) drawLine(g, s[0], s[1], s[2], s[3], color, width);
            }
        }
        g.disableScissor();
    }

    private static void drawLine(GuiGraphicsExtractor g, double x0, double y0, double x1, double y1, int color, int width) {
        double dx = x1 - x0;
        double dy = y1 - y0;
        double length = Math.hypot(dx, dy);
        if (length < 1) return;
        g.pose().pushMatrix();
        g.pose().translate((float) x0, (float) y0);
        g.pose().rotate((float) Math.atan2(dy, dx));
        Theme.fill(g, 0, -width / 2, (int) Math.ceil(length), Math.max(1, width - width / 2), color);
        g.pose().popMatrix();
    }

    // マウスの位置に、いちばん近い軸(掴める距離にあるもの)。なければ -1
    public static int pick(String path, double mx, double my) {
        if (!PartAxes.hasData(path)) return -1;
        double best = Theme.u(9);
        int found = -1;
        for (int i = 0; i < 3; i++) {
            double[] s = ViewProjection.segment(PartAxes.origin(), PartAxes.tip(i));
            if (s == null || Math.hypot(s[2] - s[0], s[3] - s[1]) < 6) continue;   // 手前を向いて、短すぎる軸は、掴めない
            double dist = segmentDistance(mx, my, s[0], s[1], s[2], s[3]);
            if (dist < best) {
                best = dist;
                found = i;
            }
        }
        return found;
    }

    // カーソルが世界の上にあるとき、毎フレーム呼ぶ(矢印を光らせる)
    public static void hover(String path, double mx, double my, boolean overWorld) {
        if (dragging()) {
            PartAxes.hovered = axis;
        } else {
            PartAxes.hovered = overWorld ? pick(path, mx, my) : -1;
        }
    }

    // 押した: 軸を掴めたら true
    public static boolean press(String path, double mx, double my) {
        int picked = pick(path, mx, my);
        if (picked < 0) return false;
        double[] s = ViewProjection.segment(PartAxes.origin(), PartAxes.tip(picked));
        if (s == null) return false;
        double len = Math.hypot(s[2] - s[0], s[3] - s[1]);
        dirX = (s[2] - s[0]) / len;
        dirY = (s[3] - s[1]) / len;

        // モデルの8ピクセルぶん動くと、画面で何ドット動くか(移動の換算に使う)
        double[] o = ViewProjection.toScreen(PartAxes.origin());
        double[] e8 = ViewProjection.toScreen(PartAxes.origin().add(PartAxes.perPixel(picked).scale(8)));
        pxPerUnit = (o == null || e8 == null) ? 1 : Math.max(0.01, Math.hypot(e8[0] - o[0], e8[1] - o[1]) / 8.0);

        axis = picked;
        label = "";
        PartAxes.hovered = picked;
        return true;
    }

    public static void drag(double dx, double dy, Target target) {
        if (axis < 0) return;
        double along = dx * dirX + dy * dirY;       // 軸の向きに動いたぶん
        double across = -dx * dirY + dy * dirX;     // 軸に垂直に動いたぶん

        switch (mode) {
            case MOVE -> {
                Channel c = Channel.position(axis);
                double v = target.get(c) + along / pxPerUnit;
                target.set(c, v);
                label = AXES[axis] + "  " + format(v) + " px";
            }
            case ROTATE -> {
                Channel c = Channel.rotation(axis);
                double v = target.get(c) + across * ROTATE_PER_PIXEL;
                target.set(c, v);
                label = AXES[axis] + "  " + format(v) + " °";
            }
            case SCALE -> {
                double v = target.get(Channel.scale(axis)) + along * SCALE_PER_PIXEL;
                target.setScale(axis, v, scaleLinked != Modifiers.shift());   // Shift で、リンクを逆にする
                label = AXES[axis] + "  " + format(target.get(Channel.scale(axis))) + " %";
            }
        }
    }

    public static void release() {
        axis = -1;
        PartAxes.hovered = -1;
    }

    // ドラッグ中、カーソルの近くに、いまの値を出す
    public static void drawOverlay(GuiGraphicsExtractor g, Font font, int mx, int my) {
        if (axis < 0 || label.isEmpty()) return;
        int pad = Theme.u(4);
        int w = Theme.textWidth(font, label) + pad * 2;
        int h = Theme.textH() + pad * 2;
        int x = mx + Theme.u(12);
        int y = my - h - Theme.u(6);
        g.nextStratum();
        Theme.fill(g, x, y, x + w, y + h, 0xF2101319);
        Theme.outline(g, x, y, w, h, 0xFF4B5568);
        Theme.text(g, font, label, x + pad, y + pad, Theme.CHANGED);
    }

    private static String format(double v) {
        return String.format(Locale.ROOT, "%.2f", v);
    }

    // 点 (px, py) と、線分 (ax, ay)-(bx, by) の距離
    private static double segmentDistance(double px, double py, double ax, double ay, double bx, double by) {
        double dx = bx - ax;
        double dy = by - ay;
        double t = Math.clamp(((px - ax) * dx + (py - ay) * dy) / (dx * dx + dy * dy), 0, 1);
        return Math.hypot(px - (ax + dx * t), py - (ay + dy * t));
    }

    public static void dragBody(double dx, double dy, BodyTarget target) {
        if (axis < 0) return;
        double along = dx * dirX + dy * dirY;       // 軸の向きに動いたぶん
        double across = -dx * dirY + dy * dirX;     // 軸に垂直に動いたぶん

        switch (mode) {
            case MOVE -> {
                // pxPerUnit は、モデルの1ピクセル(1/16ブロック)あたりのドット数
                double v = target.position(axis) + along / (pxPerUnit * 16.0);
                target.setPosition(axis, v);
                label = AXES[axis] + "  " + format(v) + " m";
            }
            case ROTATE -> {
                double v = target.rotation(axis) + across * ROTATE_PER_PIXEL * BODY_ROTATE_SIGN[axis];
                target.setRotation(axis, v);
                label = AXES[axis] + "  " + format(v) + " °";
            }
            default -> { }   // 全体には、軸ごとの拡大がない
        }
    }
}
