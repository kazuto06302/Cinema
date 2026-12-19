package net.kztmc.mc.cinema.npc;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeSet;
import java.util.UUID;
import net.kztmc.mc.cinema.Cinema;
import net.kztmc.mc.cinema.entity.EntityRotation;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.state.level.LevelRenderState;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.gizmos.Gizmos;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * バニラのGUI画面(の背景画像)を、ワールドの板に貼るNPC。
 *   entityType : GUIの画像。「minecraft:gui/container/inventory」のように、textures/ と .png を除いた形
 *   options    : width(板の幅。0.1ブロック単位)、region_w / region_h(画像の左上から切り出す大きさ。px)
 * バニラのコンテナ画面は、256x256 の画像の左上 176x166 が背景なので、切り出しの初期値は 176x166。
 * スロットの中身や進行バーは出ない(背景だけ)。位置は板の中心、向きは体の向き(bodyYRot)と rotx / rotz。
 */
public final class GuiNpc {
    private GuiNpc() {}

    public static final String WIDTH = "width";
    public static final String REGION_W = "region_w";
    public static final String REGION_H = "region_h";
    public static final int DEFAULT_WIDTH = 30;   // 3.0 ブロック
    public static final int MIN_WIDTH = 1;
    public static final int MAX_WIDTH = 640;
    public static final int DEFAULT_REGION_W = 176;
    public static final int DEFAULT_REGION_H = 166;
    public static final String DEFAULT_TEXTURE = "minecraft:gui/container/inventory";

    private static final int FULL_BRIGHT = 0xF000F0;
    private static final int COLOR = 0xAAE8EEF7;
    private static final int SELECTED_COLOR = 0xFFFFD83D;

    private record Size(int width, int height) {}

    private static final Map<String, Size> SIZES = new HashMap<>();
    private static List<String> listed;
    private static boolean warnedRender;

    public static boolean is(NpcData d) {
        return NpcData.GUI.equals(d.kind());
    }

    /** ワールドを出入りしたとき・リソースを読み直したとき */
    public static void reset() {
        SIZES.clear();
        listed = null;
    }

    public static String shortName(String ref) {
        int slash = ref.lastIndexOf('/');
        return slash >= 0 ? ref.substring(slash + 1) : ref;
    }

    /** バニラ・リソースパックにある、コンテナのGUI画像の一覧(「名前空間:gui/container/…」) */
    public static synchronized List<String> textures() {
        if (listed != null) return listed;
        TreeSet<String> out = new TreeSet<>();
        out.add(DEFAULT_TEXTURE);
        try {
            Map<Identifier, Resource> found = Minecraft.getInstance().getResourceManager()
                    .listResources("textures/gui/container", id -> id.getPath().endsWith(".png"));
            for (Identifier id : found.keySet()) {
                String path = id.getPath();
                out.add(id.getNamespace() + ":" + path.substring("textures/".length(), path.length() - 4));
            }
        } catch (RuntimeException ex) {
            Cinema.LOGGER.warn("[Cinema] could not list the GUI textures", ex);
        }
        listed = List.copyOf(new ArrayList<>(out));
        return listed;
    }

    public static Identifier textureId(String ref) {
        Identifier id = Identifier.tryParse(ref);
        return id == null ? null : id.withPath("textures/" + id.getPath() + ".png");
    }

    public static double width(NpcData d) {
        return Math.clamp(d.option(WIDTH, DEFAULT_WIDTH), MIN_WIDTH, MAX_WIDTH) / 10.0;
    }

    public static int regionW(NpcData d) {
        return Math.clamp(d.option(REGION_W, DEFAULT_REGION_W), 1, 1024);
    }

    public static int regionH(NpcData d) {
        return Math.clamp(d.option(REGION_H, DEFAULT_REGION_H), 1, 1024);
    }

    /** 画像の大きさ。読めなければ null */
    private static Size sizeOf(String ref) {
        if (SIZES.containsKey(ref)) return SIZES.get(ref);
        Size size = null;
        Identifier id = textureId(ref);
        if (id != null) {
            Optional<Resource> r = Minecraft.getInstance().getResourceManager().getResource(id);
            if (r.isPresent()) {
                try (InputStream in = r.get().open(); NativeImage image = NativeImage.read(in)) {
                    size = new Size(image.getWidth(), image.getHeight());
                } catch (IOException | RuntimeException ex) {
                    Cinema.LOGGER.warn("[Cinema] could not read the GUI texture {}", id, ex);
                }
            }
        }
        if (SIZES.size() > 200) SIZES.clear();
        SIZES.put(ref, size);
        return size;
    }

    public static boolean isFailed(String ref) {
        return sizeOf(ref) == null;
    }

    private static Quaternionf rotationOf(NpcData d) {
        float rx = (float) Math.toRadians(d.option(EntityRotation.X, 0) / 100.0);
        float rz = (float) Math.toRadians(d.option(EntityRotation.Z, 0) / 100.0);
        return new Quaternionf().rotateY((float) Math.toRadians(180.0 - d.bodyYRot()))
                .mul(new Quaternionf().rotateX(rx).rotateZ(rz));
    }

    private static double halfHeight(NpcData d) {
        return width(d) / 2.0 * regionH(d) / regionW(d);
    }

    private static Vec3 corner(NpcData d, Quaternionf q, double hw, double hh) {
        Vector3f v = q.transform(new Vector3f((float) hw, (float) hh, 0f));
        return new Vec3(d.x() + v.x, d.y() + v.y, d.z() + v.z);
    }

    private static Vec3[] corners(NpcData d) {
        double hw = width(d) / 2.0;
        double hh = halfHeight(d);
        Quaternionf q = rotationOf(d);
        return new Vec3[] {corner(d, q, hw, hh), corner(d, q, hw, -hh), corner(d, q, -hw, -hh), corner(d, q, -hw, hh)};
    }

    static AABB bounds(NpcData d) {
        double minX = Double.MAX_VALUE, minY = Double.MAX_VALUE, minZ = Double.MAX_VALUE;
        double maxX = -Double.MAX_VALUE, maxY = -Double.MAX_VALUE, maxZ = -Double.MAX_VALUE;
        for (Vec3 v : corners(d)) {
            minX = Math.min(minX, v.x);
            minY = Math.min(minY, v.y);
            minZ = Math.min(minZ, v.z);
            maxX = Math.max(maxX, v.x);
            maxY = Math.max(maxY, v.y);
            maxZ = Math.max(maxZ, v.z);
        }
        return new AABB(minX, minY, minZ, maxX, maxY, maxZ).inflate(0.05);
    }

    public static void submit(PoseStack ps, LevelRenderState levelState, SubmitNodeCollector out) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return;
        String dimension = mc.level.dimension().identifier().toString();
        Vec3 cam = levelState.cameraRenderState.pos;
        for (NpcData d : NpcManager.defs()) {
            if (!is(d) || !d.dimension().equals(dimension)) continue;
            Size size = sizeOf(d.entityType());
            Identifier id = textureId(d.entityType());
            if (size == null || id == null) continue;
            float hw = (float) (width(d) / 2.0);
            float hh = (float) halfHeight(d);
            float u1 = Math.min(1f, (float) regionW(d) / size.width());
            float v1 = Math.min(1f, (float) regionH(d) / size.height());
            ps.pushPose();
            try {
                ps.translate(d.x() - cam.x(), d.y() - cam.y(), d.z() - cam.z());
                ps.rotate(rotationOf(d));
                out.submitCustomGeometry(ps, RenderTypes.entityTranslucent(id), (pose, vc) -> quad(pose, vc, hw, hh, u1, v1));
            } catch (RuntimeException ex) {
                if (!warnedRender) {
                    warnedRender = true;
                    Cinema.LOGGER.warn("[Cinema] could not render a GUI plane", ex);
                }
            } finally {
                ps.popPose();
            }
        }
    }

    // 前(-Z)から見て、左上・左下・右下・右上。左が +X
    private static void quad(PoseStack.Pose pose, VertexConsumer vc, float hw, float hh, float u1, float v1) {
        vertex(pose, vc, hw, hh, 0f, 0f);
        vertex(pose, vc, hw, -hh, 0f, v1);
        vertex(pose, vc, -hw, -hh, u1, v1);
        vertex(pose, vc, -hw, hh, u1, 0f);
    }

    private static void vertex(PoseStack.Pose pose, VertexConsumer vc, float x, float y, float u, float v) {
        vc.addVertex(pose, x, y, 0f).setColor(-1).setUv(u, v).setOverlay(OverlayTexture.NO_OVERLAY)
                .setLight(FULL_BRIGHT).setNormal(pose, 0f, 0f, -1f);
    }

    public static void emitGizmos() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.gui.hud.isHidden()) return;
        String dimension = mc.level.dimension().identifier().toString();
        UUID selected = NpcManager.selectedId();
        for (NpcData d : NpcManager.defs()) {
            if (!is(d) || !d.dimension().equals(dimension)) continue;
            int color = d.id().equals(selected) ? SELECTED_COLOR : COLOR;
            Vec3[] c = corners(d);
            for (int i = 0; i < 4; i++) Gizmos.line(c[i], c[(i + 1) % 4], color, 2f);
            if (sizeOf(d.entityType()) == null) {
                Gizmos.line(c[0], c[2], color, 2f);
                Gizmos.line(c[1], c[3], color, 2f);
            }
        }
    }
}
