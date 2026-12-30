package net.kztmc.mc.cinema.npc;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import javax.imageio.ImageIO;
import net.fabricmc.loader.api.FabricLoader;
import net.kztmc.mc.cinema.Cinema;
import net.kztmc.mc.cinema.entity.EntityRotation;
import net.kztmc.mc.cinema.ui.core.Tr;
import net.kztmc.mc.cinema.ui.panel.FileDialogs;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.state.level.LevelRenderState;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.gizmos.Gizmos;
import net.minecraft.resources.Identifier;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * 画像のNPC。ワールドに置く、四角い板(PNGの透明は、そのまま抜ける)。
 *   entityType : 画像のファイル名(config/cinema/images/ の中)
 *   options    : width(板の幅。0.1ブロック単位)。高さは、画像の縦横の比で決まる
 * 位置は板の中心。向きは、体の向き(bodyYRot)と、全体の回転(rotx / rotz)。両面から見える。
 * 画像は、ファイルを書き換えると、数秒で読み直す。
 */
public final class ImageNpc {
    private ImageNpc() {}

    public static final String WIDTH = "width";
    public static final int DEFAULT_WIDTH = 20;   // 2.0 ブロック
    public static final int MIN_WIDTH = 1;
    public static final int MAX_WIDTH = 640;      // 64.0 ブロック

    private static final int COLOR = 0xAAE8EEF7;
    private static final int SELECTED_COLOR = 0xFFFFD83D;
    private static final int FULL_BRIGHT = 0xF000F0;
    private static final long RECHECK_MS = 2000;

    private record Tex(Identifier id, DynamicTexture texture, int width, int height, long modified) {}

    private static final Map<String, Tex> CACHE = new HashMap<>();
    private static final Map<String, Long> CHECKED = new HashMap<>();
    private static final Set<String> FAILED = new HashSet<>();
    private static int counter;
    private static boolean warnedRender;

    public static boolean is(NpcData d) {
        return NpcData.IMAGE.equals(d.kind());
    }

    public static Path directory() {
        return FabricLoader.getInstance().getConfigDir().resolve("cinema/images");
    }

    /** 表示用の名前(拡張子は省く) */
    public static String shortName(String file) {
        int dot = file.lastIndexOf('.');
        return dot > 0 ? file.substring(0, dot) : file;
    }

    /** 板の幅(ブロック) */
    public static double width(NpcData d) {
        return Math.clamp(d.option(WIDTH, DEFAULT_WIDTH), MIN_WIDTH, MAX_WIDTH) / 10.0;
    }

    /** 画像の縦横の比(縦÷横)。まだ読めていなければ 1 */
    private static double aspect(NpcData d) {
        Tex t = texture(d.entityType());
        return t == null ? 1.0 : (double) t.height() / t.width();
    }

    /** OSの画面で画像を選び、config/cinema/images/ に入れて、そのファイル名を返す。キャンセル・失敗なら null */
    public static String choose() {
        Path dir = directory();
        try {
            Files.createDirectories(dir);
        } catch (IOException ex) {
            Cinema.LOGGER.warn("[Cinema] could not create the images folder", ex);
            return null;
        }
        Path picked = FileDialogs.openImage(Tr.get("cinema.ui.image.dialog"), dir);
        if (picked == null || !Files.isRegularFile(picked)) return null;
        try {
            Path abs = picked.toAbsolutePath().normalize();
            if (abs.startsWith(dir.toAbsolutePath().normalize())) return dir.toAbsolutePath().normalize().relativize(abs).toString().replace('\\', '/');

            String name = abs.getFileName().toString();
            int dot = name.lastIndexOf('.');
            String stem = dot > 0 ? name.substring(0, dot) : name;
            String ext = dot > 0 ? name.substring(dot) : "";
            Path target = dir.resolve(name);
            for (int i = 1; Files.exists(target); i++) {
                if (Files.mismatch(abs, target) == -1L) return target.getFileName().toString();   // 同じ中身が、すでにある
                target = dir.resolve(stem + "_" + i + ext);
            }
            Files.copy(abs, target);
            return target.getFileName().toString();
        } catch (IOException ex) {
            Cinema.LOGGER.warn("[Cinema] could not copy the image", ex);
            return null;
        }
    }

    // ---- 画像の読み込み ----

    private static final int PNG_SIGNATURE = 0x89504E47;

    /** 画像ファイルを読む。NativeImage は PNG しか読めないので、それ以外(JPGなど)は、Java の機能で読んで、写す */
    public static NativeImage readImage(Path path) throws IOException {
        byte[] bytes = Files.readAllBytes(path);
        if (bytes.length >= 4 && java.nio.ByteBuffer.wrap(bytes).getInt() == PNG_SIGNATURE) {
            return NativeImage.read(new java.io.ByteArrayInputStream(bytes));
        }
        java.awt.image.BufferedImage source = ImageIO.read(new java.io.ByteArrayInputStream(bytes));
        if (source == null) throw new IOException("unsupported image format: " + path.getFileName());
        int w = source.getWidth();
        int h = source.getHeight();
        int[] row = new int[w];
        NativeImage image = new NativeImage(w, h, false);
        try {
            for (int y = 0; y < h; y++) {
                source.getRGB(0, y, w, 1, row, 0, w);
                for (int x = 0; x < w; x++) image.setPixel(x, y, row[x]);   // どちらも ARGB
            }
        } catch (RuntimeException ex) {
            image.close();
            throw ex;
        }
        return image;
    }

    /** ファイルから読んだ画像(読めなければ null)。ファイルが書き換わっていたら、読み直す */
    private static Tex texture(String file) {
        if (file == null || file.isBlank()) return null;
        long now = System.currentTimeMillis();
        Tex cached = CACHE.get(file);
        Long checked = CHECKED.get(file);
        if (cached != null && checked != null && now - checked < RECHECK_MS) return cached;
        if (cached == null && FAILED.contains(file) && checked != null && now - checked < RECHECK_MS) return null;
        CHECKED.put(file, now);

        Path path = directory().resolve(file);
        long modified;
        try {
            modified = Files.getLastModifiedTime(path).toMillis();
        } catch (IOException ex) {
            release(file);
            FAILED.add(file);
            return null;
        }
        if (cached != null && cached.modified() == modified) return cached;

        release(file);
        try {
            NativeImage image = readImage(path);
            int w = image.getWidth();
            int h = image.getHeight();
            DynamicTexture texture = new DynamicTexture(() -> "cinema_image_" + file, image);
            Identifier id = Identifier.fromNamespaceAndPath(Cinema.MOD_ID, "dynamic/image_" + (counter++));
            Minecraft.getInstance().getTextureManager().register(id, texture);
            Tex tex = new Tex(id, texture, w, h, modified);
            CACHE.put(file, tex);
            FAILED.remove(file);
            return tex;
        } catch (IOException | RuntimeException ex) {
            Cinema.LOGGER.warn("[Cinema] could not read the image {}", file, ex);
            FAILED.add(file);
            return null;
        }
    }

    private static void release(String file) {
        Tex old = CACHE.remove(file);
        if (old == null) return;
        Minecraft.getInstance().getTextureManager().release(old.id());
    }

    /** ワールドを出入りしたとき(テクスチャは、読み直す) */
    public static void reset() {
        for (String file : java.util.List.copyOf(CACHE.keySet())) release(file);
        CHECKED.clear();
        FAILED.clear();
    }

    // ---- 形(向き) ----

    /** 体の向きと、全体の傾き(rotx / rotz)をあわせた回転。ローカルは、前が -Z、右が +X(前から見て左が +X)、上が +Y */
    private static Quaternionf rotationOf(NpcData d) {
        float rx = (float) Math.toRadians(d.option(EntityRotation.X, 0) / 100.0);
        float rz = (float) Math.toRadians(d.option(EntityRotation.Z, 0) / 100.0);
        return new Quaternionf().rotateY((float) Math.toRadians(180.0 - d.bodyYRot()))
                .mul(new Quaternionf().rotateX(rx).rotateZ(rz));
    }

    private static Vec3 corner(NpcData d, Quaternionf q, double hw, double hh) {
        Vector3f v = q.transform(new Vector3f((float) hw, (float) hh, 0f));
        return new Vec3(d.x() + v.x, d.y() + v.y, d.z() + v.z);
    }

    /** 4つの角(左上・左下・右下・右上。前から見て) */
    private static Vec3[] corners(NpcData d) {
        double hw = width(d) / 2.0;
        double hh = hw * aspect(d);
        Quaternionf q = rotationOf(d);
        return new Vec3[] {corner(d, q, hw, hh), corner(d, q, hw, -hh), corner(d, q, -hw, -hh), corner(d, q, -hw, hh)};
    }

    /** ワンドの判定と、ギズモの位置に使う範囲(板の4つの角を囲む。薄い板でも当たるように、少し厚くする) */
    static AABB bounds(NpcData d) {
        Vec3[] c = corners(d);
        double minX = Double.MAX_VALUE, minY = Double.MAX_VALUE, minZ = Double.MAX_VALUE;
        double maxX = -Double.MAX_VALUE, maxY = -Double.MAX_VALUE, maxZ = -Double.MAX_VALUE;
        for (Vec3 v : c) {
            minX = Math.min(minX, v.x);
            minY = Math.min(minY, v.y);
            minZ = Math.min(minZ, v.z);
            maxX = Math.max(maxX, v.x);
            maxY = Math.max(maxY, v.y);
            maxZ = Math.max(maxZ, v.z);
        }
        return new AABB(minX, minY, minZ, maxX, maxY, maxZ).inflate(0.05);
    }

    // ---- 描画 ----

    /** レベルの描画の、エンティティを出し終えたあとに呼ぶ(カメラからの相対座標で出す) */
    public static void submit(PoseStack ps, LevelRenderState levelState, SubmitNodeCollector out) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return;
        String dimension = mc.level.dimension().identifier().toString();
        Vec3 cam = levelState.cameraRenderState.pos;
        for (NpcData d : NpcManager.defs()) {
            if (!is(d) || NpcManager.isHidden(d) || !d.dimension().equals(dimension)) continue;
            Tex t = texture(d.entityType());
            if (t == null) continue;
            float hw = (float) (width(d) / 2.0);
            float hh = hw * t.height() / t.width();
            int col = NpcManager.whiteAlpha(d);
            RenderType type = RenderTypes.entityTranslucent(t.id());
            ps.pushPose();
            try {
                ps.translate(d.x() - cam.x(), d.y() - cam.y(), d.z() - cam.z());
                ps.rotate(rotationOf(d));
                out.submitCustomGeometry(ps, type, (pose, vc) -> quad(pose, vc, hw, hh, col));
            } catch (RuntimeException ex) {
                if (!warnedRender) {
                    warnedRender = true;
                    Cinema.LOGGER.warn("[Cinema] could not render an image", ex);
                }
            } finally {
                ps.popPose();
            }
        }
    }

    /** cut の型用に、この画像の形(透明でない画素)を、color で塗る描画に出す */
    public static void submitMask(PoseStack ps, LevelRenderState levelState, SubmitNodeCollector out, NpcData d, int color) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || !is(d) || !d.dimension().equals(mc.level.dimension().identifier().toString())) return;
        Tex t = texture(d.entityType());
        if (t == null) return;
        Vec3 cam = levelState.cameraRenderState.pos;
        float hw = (float) (width(d) / 2.0);
        float hh = hw * t.height() / t.width();
        ps.pushPose();
        try {
            ps.translate(d.x() - cam.x(), d.y() - cam.y(), d.z() - cam.z());
            ps.rotate(rotationOf(d));
            out.submitCustomGeometry(ps, RenderTypes.outline(t.id()), (pose, vc) -> quad(pose, vc, hw, hh, color));
        } finally {
            ps.popPose();
        }
    }

    // 前(-Z)から見て、左上・左下・右下・右上の順。左が +X
    private static void quad(PoseStack.Pose pose, VertexConsumer vc, float hw, float hh, int col) {
        vertex(pose, vc, hw, hh, 0f, 0f, col);
        vertex(pose, vc, hw, -hh, 0f, 1f, col);
        vertex(pose, vc, -hw, -hh, 1f, 1f, col);
        vertex(pose, vc, -hw, hh, 1f, 0f, col);
    }

    private static void vertex(PoseStack.Pose pose, VertexConsumer vc, float x, float y, float u, float v, int col) {
        vc.addVertex(pose, x, y, 0f).setColor(col).setUv(u, v).setOverlay(OverlayTexture.NO_OVERLAY)
                .setLight(FULL_BRIGHT).setNormal(pose, 0f, 0f, -1f);
    }

    /** 毎フレーム、Gizmos の収集中に呼ぶ。板の枠を線で出す。HUDを隠している(F1)間は、出さない */
    public static void emitGizmos() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.gui.hud.isHidden()) return;
        String dimension = mc.level.dimension().identifier().toString();
        UUID selected = NpcManager.highlightedId();
        for (NpcData d : NpcManager.defs()) {
            if (!is(d) || NpcManager.isHidden(d) || !d.dimension().equals(dimension)) continue;
            int color = d.id().equals(selected) ? SELECTED_COLOR : COLOR;
            Vec3[] c = corners(d);
            for (int i = 0; i < 4; i++) Gizmos.line(c[i], c[(i + 1) % 4], color, 2f);
            if (texture(d.entityType()) == null) {   // 画像が読めないときは、対角線も引く
                Gizmos.line(c[0], c[2], color, 2f);
                Gizmos.line(c[1], c[3], color, 2f);
            }
        }
    }
}
