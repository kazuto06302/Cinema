package net.kztmc.mc.cinema.ui.panel.right;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import net.kztmc.mc.cinema.Cinema;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4fc;
import org.joml.Quaternionf;
import org.joml.Vector3f;

// 世界の点 → GUI の座標。軸の矢印を描く・マウスで掴むための計算
public final class ViewProjection {
    private ViewProjection() {}

    /** カメラの手前の面(この z より奥にあるものだけ、画面に出す) */
    private static final float NEAR = -0.2f;

    // 描画のたびに、実際の投影行列から取る焦点の係数(0 = まだ取れていない)
    private static float focalX, focalY;
    private static Field projectionField;
    private static boolean searched;

    /** 毎フレーム、レベルの描画から呼ぶ(CameraRenderState)。動的な FOV も、これで反映される */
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
            // 取れなければ、設定の FOV を使う
        }
    }

    private static Field findProjection(Class<?> type) {
        List<String> matrices = new ArrayList<>();
        for (Class<?> c = type; c != null && c != Object.class; c = c.getSuperclass()) {
            for (Field f : c.getDeclaredFields()) {
                if (!Matrix4fc.class.isAssignableFrom(f.getType())) continue;
                matrices.add(c.getSimpleName() + "." + f.getName());
                if (f.getName().toLowerCase(java.util.Locale.ROOT).contains("proj")) {
                    f.setAccessible(true);
                    return f;
                }
            }
        }
        Cinema.LOGGER.warn("[Cinema] no projection matrix field was found on {}. Matrix fields there: {}",
                type.getName(), matrices);
        return null;
    }

    // 焦点の係数 { x, y }(NDC = カメラ座標 × 係数 / 奥行き)
    private static double[] focal() {
        if (focalX > 0f && focalY > 0f) return new double[] {focalX, focalY};
        Minecraft mc = Minecraft.getInstance();
        double tan = Math.tan(Math.toRadians(mc.options.fov().get()) / 2.0);   // 縦の視野角
        double aspect = (double) mc.getWindow().getWidth() / mc.getWindow().getHeight();
        return new double[] {1.0 / (tan * aspect), 1.0 / tan};
    }

    // カメラから見た座標(前は -Z、右は +X、上は +Y)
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

    // 戻り値は { x, y }。カメラの後ろにあるときは null
    public static double[] toScreen(Vec3 p) {
        Vector3f v = toCamera(p);
        if (v.z >= NEAR) return null;
        return project(v);
    }

    /**
     * 世界の2点を結ぶ線分を、画面の { x0, y0, x1, y1 } にする。カメラの手前の面で切るので、
     * 一方が後ろにあっても、前にある部分は出る。両方が後ろなら null。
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

    // out(手前の面より後ろ側)から in(前側)へ向かう線分を、手前の面で切った点
    private static Vector3f clipToNear(Vector3f out, Vector3f in) {
        float t = (NEAR - out.z) / (in.z - out.z);
        return new Vector3f(out.x + (in.x - out.x) * t, out.y + (in.y - out.y) * t, NEAR);
    }

    // 画面(GUI座標)の位置から、世界へ向かう方向(単位ベクトル)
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