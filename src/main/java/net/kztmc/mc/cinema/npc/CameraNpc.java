package net.kztmc.mc.cinema.npc;

import java.util.UUID;
import net.kztmc.mc.cinema.entity.EntityRotation;
import net.minecraft.client.Minecraft;
import net.minecraft.gizmos.Gizmos;
import net.minecraft.gizmos.TextGizmo;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * Placed cameras, a kind of NPC without an entity. The position is that of the lens, and rotz is the roll. Drawn as lines in the
 * world.
 */
public final class CameraNpc {
    private CameraNpc() {}

    public static final String TYPE = "cinema:camera";
    public static final String FOV = "fov";
    public static final int DEFAULT_FOV = 70;
    public static final String RATIO = "ratio";
    public static final String RES = "res";
    // Size in pixels when both the ratio and the resolution are custom
    public static final String CUSTOM_W = "cw";
    public static final String CUSTOM_H = "ch";
    public static final int MIN_PIXELS = 16;
    public static final int MAX_PIXELS = 7680;
    public static final String GRID = "grid";   // 1 = show the rule-of-thirds grid
    // Depth of field. The distances are in 0.1 blocks
    public static final String DOF = "dof";               // 1 = on
    public static final String DOF_FOCUS = "doffocus";    // Focus distance
    public static final String DOF_RANGE = "dofrange";    // Depth of the area that stays sharp
    public static final String DOF_BLUR = "dofblur";      // Blur strength in %
    public static final int DEFAULT_DOF_FOCUS = 50;
    public static final int DEFAULT_DOF_RANGE = 10;
    public static final int DEFAULT_DOF_BLUR = 50;
    // Choices for the ratio and the longer side in pixels, saved by index
    public static final String[] RATIO_NAMES = {"16:9", "16:10", "4:3", "3:2", "1:1", "9:16", "21:9"};
    private static final int[][] RATIOS = {{16, 9}, {16, 10}, {4, 3}, {3, 2}, {1, 1}, {9, 16}, {21, 9}};
    public static final int[] RES_LONG_SIDE = {640, 960, 1280, 1920, 2560, 3840};
    public static final int DEFAULT_RATIO = 0;
    public static final int DEFAULT_RES = 3;   // 1920 px

    private static final int COLOR = 0xFFE8EEF7;
    private static final int SELECTED_COLOR = 0xFFFFD83D;
    private static final double HALF_BOUNDS = 0.25;
    static final double HIDE_DISTANCE = 0.75;   // Hide cameras closer than this, since they would block the view
    private static final float VIEW_DEPTH = 0.8f;       // Length of the drawn view pyramid

    public static boolean isCamera(NpcData d) {
        return NpcData.CAMERA.equals(d.kind());
    }

    public static boolean isCamera(UUID id) {
        return NpcManager.get(id).map(CameraNpc::isCamera).orElse(false);
    }

    public static boolean grid(NpcData d) {
        return d.option(GRID, 0) == 1;
    }

    public static boolean dof(NpcData d) {
        return d.option(DOF, 0) == 1;
    }

    public static float dofFocus(NpcData d) {
        return Math.clamp(d.option(DOF_FOCUS, DEFAULT_DOF_FOCUS), 5, 640) / 10f;
    }

    public static float dofRange(NpcData d) {
        return Math.clamp(d.option(DOF_RANGE, DEFAULT_DOF_RANGE), 0, 100) / 10f;
    }

    public static int dofBlur(NpcData d) {
        return Math.clamp(d.option(DOF_BLUR, DEFAULT_DOF_BLUR), 0, 100);
    }

    public static int fov(NpcData d) {
        return Math.clamp(d.option(FOV, DEFAULT_FOV), 10, 110);
    }

    /** If either one is custom, both are */
    public static boolean custom(NpcData d) {
        return d.option(RATIO, DEFAULT_RATIO) >= RATIOS.length || d.option(RES, DEFAULT_RES) >= RES_LONG_SIDE.length;
    }

    /** RATIOS.length means custom */
    public static int ratio(NpcData d) {
        return custom(d) ? RATIOS.length : Math.clamp(d.option(RATIO, DEFAULT_RATIO), 0, RATIOS.length - 1);
    }

    /** RES_LONG_SIDE.length means custom */
    public static int resolution(NpcData d) {
        return custom(d) ? RES_LONG_SIDE.length : Math.clamp(d.option(RES, DEFAULT_RES), 0, RES_LONG_SIDE.length - 1);
    }

    /** Rounded to even numbers */
    public static int[] customSize(NpcData d) {
        return new int[] {Math.clamp(d.option(CUSTOM_W, 1920) & ~1, MIN_PIXELS, MAX_PIXELS),
                Math.clamp(d.option(CUSTOM_H, 1080) & ~1, MIN_PIXELS, MAX_PIXELS)};
    }

    /** Switches to custom and keeps the current size */
    public static NpcData toCustom(NpcData d) {
        int[] size = size(d);
        return d.withOption(CUSTOM_W, size[0]).withOption(CUSTOM_H, size[1])
                .withOption(RATIO, RATIOS.length).withOption(RES, RES_LONG_SIDE.length);
    }

    /** Goes back to a preset. The one that was not chosen gets its default */
    public static NpcData fromCustom(NpcData d, String key, int index) {
        return d.withOption(RATIO, DEFAULT_RATIO).withOption(RES, DEFAULT_RES).withOption(key, index);
    }

    /** Custom size, or the longer side from the resolution and the shorter one from the ratio */
    public static int[] size(NpcData d) {
        if (custom(d)) return customSize(d);
        int[] r = RATIOS[ratio(d)];
        int longSide = RES_LONG_SIDE[resolution(d)];
        int w = r[0] >= r[1] ? longSide : Math.round(longSide * (float) r[0] / r[1]);
        int h = r[0] >= r[1] ? Math.round(longSide * (float) r[1] / r[0]) : longSide;
        return new int[] {Math.max(2, w & ~1), Math.max(2, h & ~1)};
    }

    public static float roll(NpcData d) {
        return d.option(EntityRotation.Z, 0) / 100f;
    }

    static AABB bounds(NpcData d) {
        return new AABB(d.x() - HALF_BOUNDS, d.y() - HALF_BOUNDS, d.z() - HALF_BOUNDS,
                d.x() + HALF_BOUNDS, d.y() + HALF_BOUNDS, d.z() + HALF_BOUNDS);
    }

    /** Called every frame while gizmos are collected. Not shown while the HUD is hidden */
    public static void emitGizmos() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.gui.hud.isHidden()) return;
        String dimension = mc.level.dimension().identifier().toString();
        Vec3 eye = mc.gameRenderer.mainCamera().position();
        UUID selected = NpcManager.highlightedId();
        for (NpcData d : NpcManager.defs()) {
            if (!isCamera(d) || NpcManager.isHidden(d) || !d.dimension().equals(dimension)) continue;
            if (eye.distanceTo(new Vec3(d.x(), d.y(), d.z())) < HIDE_DISTANCE) continue;
            draw(d, d.id().equals(selected) ? SELECTED_COLOR : COLOR);
        }
    }

    // Local axes: -Z is forward, +X right, +Y up, with the origin at the lens
    private static void draw(NpcData d, int color) {
        Quaternionf q = new Quaternionf()
                .rotationYXZ((float) (Math.PI - Math.toRadians(d.yRot())), (float) -Math.toRadians(d.xRot()), 0f)
                .rotateZ((float) Math.toRadians(roll(d)));

        // Body, behind the lens
        Vec3[] front = rect(d, q, 0.14f, 0.11f, 0.08f);
        Vec3[] back = rect(d, q, 0.14f, 0.11f, 0.48f);
        Vec3[] lens = rect(d, q, 0.07f, 0.07f, 0f);
        loop(front, color);
        loop(back, color);
        loop(lens, color);
        for (int i = 0; i < 4; i++) {
            line(front[i], back[i], color);
            line(lens[i], front[i], color);
        }

        // View pyramid for the fov and ratio, with a triangle marking the top
        float hh = (float) Math.tan(Math.toRadians(fov(d)) / 2.0) * VIEW_DEPTH;
        int[] size = size(d);
        float hw = hh * size[0] / size[1];
        Vec3[] view = rect(d, q, hw, hh, -VIEW_DEPTH);
        loop(view, color);
        Vec3 origin = new Vec3(d.x(), d.y(), d.z());
        for (Vec3 corner : view) line(origin, corner, color);
        Vec3 left = point(d, q, -hw * 0.3f, hh * 1.1f, -VIEW_DEPTH);
        Vec3 right = point(d, q, hw * 0.3f, hh * 1.1f, -VIEW_DEPTH);
        Vec3 top = point(d, q, 0f, hh * 1.4f, -VIEW_DEPTH);
        line(left, right, color);
        line(right, top, color);
        line(top, left, color);

        // Name above the triangle, for named cameras only. It does not show in captures
        String name = NpcTexts.get(d.id(), NpcTexts.NAME);
        if (!name.isBlank()) {
            Vec3 above = point(d, q, 0f, hh * 1.4f + 0.25f, -VIEW_DEPTH);
            Gizmos.billboardText(name, above, TextGizmo.Style.forColorAndCentered(color));
        }
    }

    private static Vec3 point(NpcData d, Quaternionf q, float x, float y, float z) {
        Vector3f v = q.transform(new Vector3f(x, y, z));
        return new Vec3(d.x() + v.x, d.y() + v.y, d.z() + v.z);
    }

    private static Vec3[] rect(NpcData d, Quaternionf q, float hw, float hh, float z) {
        return new Vec3[] {point(d, q, -hw, -hh, z), point(d, q, hw, -hh, z), point(d, q, hw, hh, z), point(d, q, -hw, hh, z)};
    }

    private static void loop(Vec3[] p, int color) {
        for (int i = 0; i < p.length; i++) line(p[i], p[(i + 1) % p.length], color);
    }

    private static void line(Vec3 a, Vec3 b, int color) {
        Gizmos.line(a, b, color, 2f);
    }
}
