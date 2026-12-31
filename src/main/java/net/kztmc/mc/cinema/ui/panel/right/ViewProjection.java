package net.kztmc.mc.cinema.ui.panel.right;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import net.kztmc.mc.cinema.Cinema;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4fc;
import org.joml.Quaternionf;
import org.joml.Vector3f;

// Converts between world positions and GUI coordinates, for drawing and grabbing the axes
public final class ViewProjection {
    private ViewProjection() {}

    /** Only points beyond this z are shown */
    private static final float NEAR = -0.2f;

    // Taken from the actual projection matrix, 0 = not known yet
    private static float focalX, focalY;
    private static Field projectionField;
    private static boolean searched;

    /** Called every frame, so FOV changes in the game are included */
    public static void capture(Object cameraRenderState) {
        if (cameraRenderState == null) return;
        try {
            if (!searched) {
                searched = true;
                projectionField = findProjection(cameraRenderState.getClass());
            }
            if (projectionField == null) return;
            if (projectionField.get(cameraRenderState) instanceof Matrix4fc p && p.m00() != 0f && p.m11() != 0f) {
                focalX = Math.abs(p.m00());
                focalY = Math.abs(p.m11());
            }
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            // Fall back to the FOV setting
        }
    }

    private static Field findProjection(Class<?> type) {
        List<String> matrices = new ArrayList<>();
        for (Class<?> c = type; c != null && c != Object.class; c = c.getSuperclass()) {
            for (Field f : c.getDeclaredFields()) {
                if (!Matrix4fc.class.isAssignableFrom(f.getType())) continue;
                matrices.add(c.getSimpleName() + "." + f.getName());
                if (f.getName().toLowerCase(Locale.ROOT).contains("proj")) {
                    f.setAccessible(true);
                    return f;
                }
            }
        }
        Cinema.LOGGER.warn("[Cinema] no projection matrix field was found on {}. Matrix fields there: {}",
                type.getName(), matrices);
        return null;
    }

    // {x, y}, where NDC = camera position * factor / depth
    private static double[] focal() {
        if (focalX > 0f && focalY > 0f) return new double[] {focalX, focalY};
        Minecraft mc = Minecraft.getInstance();
        double tan = Math.tan(Math.toRadians(mc.options.fov().get()) / 2.0);   // Vertical FOV
        double aspect = (double) mc.getWindow().getWidth() / mc.getWindow().getHeight();
        return new double[] {1.0 / (tan * aspect), 1.0 / tan};
    }

    // Position relative to the camera: -Z is forward, +X right, +Y up
    private static Vector3f toCamera(Vec3 p) {
        Camera camera = Minecraft.getInstance().gameRenderer.mainCamera();
        Vec3 cam = camera.position();
        Vector3f v = new Vector3f((float) (p.x - cam.x), (float) (p.y - cam.y), (float) (p.z - cam.z));
        camera.rotation().conjugate(new Quaternionf()).transform(v);
        return v;
    }

    private static double[] project(Vector3f v) {
        Minecraft mc = Minecraft.getInstance();
        double[] f = focal();
        double ndcX = v.x * f[0] / (-v.z);
        double ndcY = v.y * f[1] / (-v.z);
        return new double[] {
                (ndcX * 0.5 + 0.5) * mc.getWindow().getGuiScaledWidth(),
                (0.5 - ndcY * 0.5) * mc.getWindow().getGuiScaledHeight()};
    }

    // {x, y}, or null behind the camera
    public static double[] toScreen(Vec3 p) {
        Vector3f v = toCamera(p);
        if (v.z >= NEAR) return null;
        return project(v);
    }

    /**
     * A line between two world points as {x0, y0, x1, y1}. Cut at the near plane, so the visible part shows even if one end is
     * behind the camera. Null if both are
     */
    public static double[] segment(Vec3 a, Vec3 b) {
        Vector3f pa = toCamera(a);
        Vector3f pb = toCamera(b);
        boolean aIn = pa.z < NEAR;
        boolean bIn = pb.z < NEAR;
        if (!aIn && !bIn) return null;
        if (!aIn) pa = clipToNear(pa, pb);
        else if (!bIn) pb = clipToNear(pb, pa);
        double[] s0 = project(pa);
        double[] s1 = project(pb);
        return new double[] {s0[0], s0[1], s1[0], s1[1]};
    }

    // The point where the line from out (behind the near plane) to in crosses it
    private static Vector3f clipToNear(Vector3f out, Vector3f in) {
        float t = (NEAR - out.z) / (in.z - out.z);
        return new Vector3f(out.x + (in.x - out.x) * t, out.y + (in.y - out.y) * t, NEAR);
    }

    // Direction into the world from a position on the screen, length 1
    public static Vec3 ray(double mx, double my) {
        Minecraft mc = Minecraft.getInstance();
        Camera camera = mc.gameRenderer.mainCamera();
        double[] f = focal();
        double ndcX = mx / mc.getWindow().getGuiScaledWidth() * 2.0 - 1.0;
        double ndcY = 1.0 - my / mc.getWindow().getGuiScaledHeight() * 2.0;
        Vector3f v = new Vector3f((float) (ndcX / f[0]), (float) (ndcY / f[1]), -1f);
        camera.rotation().transform(v);
        v.normalize();
        return new Vec3(v.x, v.y, v.z);
    }
}