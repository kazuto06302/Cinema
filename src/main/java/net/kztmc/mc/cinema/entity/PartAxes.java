package net.kztmc.mc.cinema.entity;

import net.kztmc.mc.cinema.npc.NpcManager;
import net.kztmc.mc.cinema.ui.CinemaScreen;
import net.kztmc.mc.cinema.ui.panel.CameraPreview;
import net.minecraft.client.Minecraft;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.UUID;

// World-space axes of the selected part. Updated on every draw, and used to draw the arrows and to handle dragging
public final class PartAxes {
    private PartAxes() {}

    private static final int[] COLORS = {0xFFE5534B, 0xFF57AB5A, 0xFF539BF5};
    public static final double LENGTH = 0.35;   // In blocks
    private static double length = LENGTH;

    private static String path;
    private static Vec3 origin;
    private static final Vec3[] perBlock = new Vec3[3];   // World-space direction and length of one model block along each axis
    private static long stamp;

    // Highlighted axis, being dragged or near the cursor, -1 = none
    public static volatile int hovered = -1;

    // Called on the render thread once the pose of the part is known
    public static void store(String p, Vec3 o, Vec3 x, Vec3 y, Vec3 z) {
        store(p, o, x, y, z, LENGTH);
    }

    public static void store(String p, Vec3 o, Vec3 x, Vec3 y, Vec3 z, double len) {
        if (CameraPreview.capturing() != null) return;   // A camera capture must not overwrite the axes of the main screen, or they flicker
        path = p;
        origin = o;
        perBlock[0] = x;
        perBlock[1] = y;
        perBlock[2] = z;
        length = len;
        stamp = System.currentTimeMillis();
    }

    // Whether there is recent data for this part
    public static boolean hasData(String p) {
        return origin != null && p != null && p.equals(path) && System.currentTimeMillis() - stamp < 250;
    }

    public static Vec3 origin() {
        return origin;
    }
    public static Vec3 tip(int axis) {return origin.add(perBlock[axis].normalize().scale(length));}
    // World-space direction and length of one model pixel (1/16 block)
    public static Vec3 perPixel(int axis) {
        return perBlock[axis].scale(1.0 / 16.0);
    }

    public static void emit() {
        String selected = PartGlow.axisTarget();
        if (selected == null) return;
        if (PartGlow.BODY.equals(selected)) storeBody();   // The whole body does not depend on drawing, so set it here every frame
    }

    public static int color(int axis) {
        return COLORS[axis];
    }

    // At the center of the hitbox, along the world axes
    private static void storeBody() {
        if (!(Minecraft.getInstance().gui.screen() instanceof CinemaScreen)) return;
        UUID id = NpcManager.selectedId();
        AABB box = id == null ? null : NpcManager.boundsOf(id);
        if (box == null) return;

        double distance = Minecraft.getInstance().gameRenderer.mainCamera().position().distanceTo(box.getCenter());
        double size = Math.clamp(0.2 * distance, 0.4, 1);

        store(PartGlow.BODY, box.getCenter(),
                new Vec3(1, 0, 0), new Vec3(0, 1, 0), new Vec3(0, 0, 1), size);
    }
}