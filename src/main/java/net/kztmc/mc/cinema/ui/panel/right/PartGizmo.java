package net.kztmc.mc.cinema.ui.panel.right;

import java.util.Locale;
import net.kztmc.mc.cinema.entity.PartAxes;
import net.kztmc.mc.cinema.entity.PartEdits.Channel;
import net.kztmc.mc.cinema.entity.PartGlow;
import net.kztmc.mc.cinema.ui.core.Modifiers;
import net.kztmc.mc.cinema.ui.panel.Theme;
import net.kztmc.mc.cinema.ui.panel.UiSounds;
import net.kztmc.mc.cinema.ui.widget.AaLine;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

// Moves, rotates and scales parts of the NPC by dragging axis arrows
public final class PartGizmo {
    private PartGizmo() {}

    public enum Mode { MOVE, ROTATE, SCALE }

    // Reads and writes the values. Implemented for the right panel
    public interface Target {
        double get(Channel channel);
        void set(Channel channel, double value);

        /** Linked keeps the ratio of all three axes, as in the number fields */
        void setScale(int axis, double value, boolean linked);
    }

    public static Mode mode = Mode.MOVE;
    public static boolean scaleLinked = true;   // Shared with the link button in the right panel

    private static final String[] AXES = {"X", "Y", "Z"};
    private static final double ROTATE_PER_PIXEL = 0.6;   // Degrees per pixel
    private static final double SCALE_PER_PIXEL = 0.5;    // % per pixel
    // Direction of rotation for the whole body when dragging across the arrow. Use -1 for an axis that turns the wrong way
    private static final double[] BODY_ROTATE_SIGN = {1, 1, 1};

    // In rotate mode, each axis has a ring around it. Dragging along the ring rotates
    private static final int RING_SEGMENTS = 64;
    // Direction along the ring in which the value grows. Parts follow the right-handed model axes.
    // For the whole body only Y is reversed, because yaw in Minecraft is clockwise from above
    private static final double[] BODY_RING_SIGN = {1, -1, 1};
    private static double pickedAngle;     // Where the ring was grabbed

    private static int axis = -1;          // The dragged axis, -1 = none
    private static double dirX, dirY;      // Direction of the axis on the screen, length 1
    private static double pxPerUnit = 1;   // Screen pixels per model pixel
    private static String label = "";

    public interface BodyTarget {
        double position(int axis);                    // In blocks
        void setPosition(int axis, double blocks);
        double rotation(int axis);                    // In degrees. Y is the body yaw
        void setRotation(int axis, double degrees);
    }

    public static boolean dragging() {
        return axis >= 0;
    }

    /** Drawn as GUI lines, so shader packs do not affect the axes */
    public static void drawAxes(GuiGraphicsExtractor g, String path, int clipRight, int screenHeight) {
        if (!PartAxes.hasData(path)) return;

        g.enableScissor(0, 0, clipRight, screenHeight);
        for (int i = 0; i < 3; i++) {
            int color = PartAxes.hovered == i ? Theme.lerp(PartAxes.color(i), 0xFFFFFFFF, 0.6f) : PartAxes.color(i);
            int width = Math.max(1, Theme.u(PartAxes.hovered == i ? 2 : 1));
            if (mode == Mode.ROTATE) {
                Vec3 prev = ringPoint(i, 0);
                for (int k = 1; k <= RING_SEGMENTS; k++) {
                    Vec3 cur = ringPoint(i, Math.PI * 2 * k / RING_SEGMENTS);
                    double[] s = ViewProjection.segment(prev, cur);
                    if (s != null) drawLine(g, s[0], s[1], s[2], s[3], color, width);
                    prev = cur;
                }
                continue;
            }
            double[] s = ViewProjection.segment(PartAxes.origin(), PartAxes.tip(i));
            if (s == null) continue;
            drawLine(g, s[0], s[1], s[2], s[3], color, width);
        }
        drawCenterDot(g);   // Only for looks
        g.disableScissor();
    }

    /** A small orange square where the axes meet, as thick as the lines */
    private static void drawCenterDot(GuiGraphicsExtractor g) {
        double[] c = ViewProjection.toScreen(PartAxes.origin());
        if (c == null) return;
        int side = Math.max(2, Theme.u(1) * 2);
        int x = (int) Math.round(c[0]) - side / 2;
        int y = (int) Math.round(c[1]) - side / 2;
        Theme.fill(g, x, y, x + side, y + side, 0xFFFF9A1F);
    }

    // Point at angle t on the ring around an axis. Its radius is the length of the arrows
    private static Vec3 ringPoint(int a, double t) {
        Vec3 o = PartAxes.origin();
        Vec3 u = PartAxes.tip((a + 1) % 3).subtract(o);
        Vec3 v = PartAxes.tip((a + 2) % 3).subtract(o);
        return o.add(u.scale(Math.cos(t))).add(v.scale(Math.sin(t)));
    }

    /** Draws the 12 edges of a box as GUI lines, for the outline of selected blocks */
    public static void drawBox(GuiGraphicsExtractor g, AABB b, int color, int clipRight, int screenHeight) {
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
                        new Vec3(c[i][0], c[i][1], c[i][2]),
                        new Vec3(c[j][0], c[j][1], c[j][2]));
                if (s != null) drawLine(g, s[0], s[1], s[2], s[3], color, width);
            }
        }
        g.disableScissor();
    }

    private static void drawLine(GuiGraphicsExtractor g, double x0, double y0, double x1, double y1, int color, int width) {
        AaLine.draw(g, x0, y0, x1, y1, color, width);
    }

    // The closest axis within reach, or -1
    public static int pick(String path, double mx, double my) {
        if (!PartAxes.hasData(path)) return -1;
        double best = Theme.u(9);
        int found = -1;
        if (mode == Mode.ROTATE) {
            for (int i = 0; i < 3; i++) {
                Vec3 prev = ringPoint(i, 0);
                for (int k = 1; k <= RING_SEGMENTS; k++) {
                    Vec3 cur = ringPoint(i, Math.PI * 2 * k / RING_SEGMENTS);
                    double[] s = ViewProjection.segment(prev, cur);
                    prev = cur;
                    if (s == null || Math.hypot(s[2] - s[0], s[3] - s[1]) < 1e-3) continue;
                    double dist = segmentDistance(mx, my, s[0], s[1], s[2], s[3]);
                    if (dist < best) {
                        best = dist;
                        found = i;
                        pickedAngle = Math.PI * 2 * (k - 0.5) / RING_SEGMENTS;
                    }
                }
            }
            return found;
        }
        for (int i = 0; i < 3; i++) {
            double[] s = ViewProjection.segment(PartAxes.origin(), PartAxes.tip(i));
            if (s == null || Math.hypot(s[2] - s[0], s[3] - s[1]) < 6) continue;   // An axis pointing at the viewer is too short to grab
            double dist = segmentDistance(mx, my, s[0], s[1], s[2], s[3]);
            if (dist < best) {
                best = dist;
                found = i;
            }
        }
        return found;
    }

    // Highlights the axis below the cursor. Called every frame
    public static void hover(String path, double mx, double my, boolean overWorld) {
        if (dragging()) {
            PartAxes.hovered = axis;
        } else {
            PartAxes.hovered = overWorld ? pick(path, mx, my) : -1;
        }
    }

    // Returns true if an axis was grabbed
    public static boolean press(String path, double mx, double my) {
        int picked = pick(path, mx, my);
        if (picked < 0) return false;
        if (mode == Mode.ROTATE) {
            // Direction of the ring at that point on the screen. Set up so that "across the axis" in drag means "along the ring"
            double e = Math.PI / RING_SEGMENTS;
            double[] t = ViewProjection.segment(ringPoint(picked, pickedAngle - e), ringPoint(picked, pickedAngle + e));
            if (t == null) return false;
            double sign = PartGlow.BODY.equals(path) ? BODY_RING_SIGN[picked] : 1;
            double tx = (t[2] - t[0]) * sign;
            double ty = (t[3] - t[1]) * sign;
            double tl = Math.hypot(tx, ty);
            if (tl < 1e-6) return false;
            dirX = ty / tl;
            dirY = -tx / tl;
        } else {
            double[] s = ViewProjection.segment(PartAxes.origin(), PartAxes.tip(picked));
            if (s == null) return false;
            double len = Math.hypot(s[2] - s[0], s[3] - s[1]);
            dirX = (s[2] - s[0]) / len;
            dirY = (s[3] - s[1]) / len;
        }

        // Screen pixels for 8 model pixels, used to convert movement
        double[] o = ViewProjection.toScreen(PartAxes.origin());
        double[] e8 = ViewProjection.toScreen(PartAxes.origin().add(PartAxes.perPixel(picked).scale(8)));
        pxPerUnit = (o == null || e8 == null) ? 1 : Math.max(0.01, Math.hypot(e8[0] - o[0], e8[1] - o[1]) / 8.0);

        axis = picked;
        label = "";
        PartAxes.hovered = picked;
        UiSounds.click();   // Same sounds as a slider
        return true;
    }

    public static void drag(double dx, double dy, Target target) {
        if (axis < 0) return;
        UiSounds.drag();   // Limited in rate
        double along = dx * dirX + dy * dirY;       // Movement along the axis
        double across = -dx * dirY + dy * dirX;     // Movement across the axis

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
                target.setScale(axis, v, scaleLinked != Modifiers.shift());   // Shift inverts the link
                label = AXES[axis] + "  " + format(target.get(Channel.scale(axis))) + " %";
            }
        }
    }

    public static void release() {
        if (axis >= 0) UiSounds.click();
        axis = -1;
        PartAxes.hovered = -1;
    }

    // Shows the current value next to the cursor while dragging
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

    // Distance from the point to the segment
    private static double segmentDistance(double px, double py, double ax, double ay, double bx, double by) {
        double dx = bx - ax;
        double dy = by - ay;
        double t = Math.clamp(((px - ax) * dx + (py - ay) * dy) / (dx * dx + dy * dy), 0, 1);
        return Math.hypot(px - (ax + dx * t), py - (ay + dy * t));
    }

    public static void dragBody(double dx, double dy, BodyTarget target) {
        if (axis < 0) return;
        UiSounds.drag();
        double along = dx * dirX + dy * dirY;
        double across = -dx * dirY + dy * dirX;

        switch (mode) {
            case MOVE -> {
                // pxPerUnit is for one model pixel, which is 1/16 block
                double v = target.position(axis) + along / (pxPerUnit * 16.0);
                target.setPosition(axis, v);
                label = AXES[axis] + "  " + format(v) + " m";
            }
            case ROTATE -> {
                double v = target.rotation(axis) + across * ROTATE_PER_PIXEL * BODY_ROTATE_SIGN[axis];
                target.setRotation(axis, v);
                label = AXES[axis] + "  " + format(v) + " °";
            }
            default -> { }   // The whole body cannot be scaled per axis
        }
    }
}
