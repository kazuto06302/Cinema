package net.kztmc.mc.cinema.npc;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;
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
 * An image on a panel in the world, visible from both sides.
 * entityType: file name in config/cinema/images/
 * options: width in 0.1 blocks. The height follows the ratio of the image
 * The position is the center of the panel. A changed file is reloaded within a few seconds.
 */
public final class ImageNpc {
    private ImageNpc() {}

    public static final String WIDTH = "width";
    public static final int DEFAULT_WIDTH = 20;   // 2.0 blocks
    public static final int MIN_WIDTH = 1;
    public static final int MAX_WIDTH = 640;      // 64.0 blocks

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

    /** The images in the folder, as used in entityType */
    public static List<String> files() {
        Path dir = directory();
        if (!Files.isDirectory(dir)) return List.of();
        try (Stream<Path> found = Files.walk(dir, 4)) {
            return found.filter(Files::isRegularFile).map(p -> dir.relativize(p).toString().replace('\\', '/'))
                    .filter(f -> f.toLowerCase(Locale.ROOT).matches(".*\\.(png|jpe?g|gif|bmp)")).sorted().toList();
        } catch (IOException | UncheckedIOException e) {
            Cinema.LOGGER.warn("[Cinema] could not list the images", e);
            return List.of();
        }
    }

    public static String shortName(String file) {
        int dot = file.lastIndexOf('.');
        return dot > 0 ? file.substring(0, dot) : file;
    }

    public static double width(NpcData d) {
        return Math.clamp(d.option(WIDTH, DEFAULT_WIDTH), MIN_WIDTH, MAX_WIDTH) / 10.0;
    }

    /** Height / width, or 1 until the image is loaded */
    private static double aspect(NpcData d) {
        Tex t = texture(d.entityType());
        return t == null ? 1.0 : (double) t.height() / t.width();
    }

    /** Copies the chosen image to config/cinema/images/ and returns its file name. Null if it was canceled or failed */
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
                if (Files.mismatch(abs, target) == -1L) return target.getFileName().toString();   // The same image is already there
                target = dir.resolve(stem + "_" + i + ext);
            }
            Files.copy(abs, target);
            return target.getFileName().toString();
        } catch (IOException ex) {
            Cinema.LOGGER.warn("[Cinema] could not copy the image", ex);
            return null;
        }
    }

    private static final int PNG_SIGNATURE = 0x89504E47;

    /** NativeImage only reads PNG, so other formats go through ImageIO */
    public static NativeImage readImage(Path path) throws IOException {
        byte[] bytes = Files.readAllBytes(path);
        if (bytes.length >= 4 && ByteBuffer.wrap(bytes).getInt() == PNG_SIGNATURE) {
            return NativeImage.read(new ByteArrayInputStream(bytes));
        }
        BufferedImage source = ImageIO.read(new ByteArrayInputStream(bytes));
        if (source == null) throw new IOException("unsupported image format: " + path.getFileName());
        int w = source.getWidth();
        int h = source.getHeight();
        int[] row = new int[w];
        NativeImage image = new NativeImage(w, h, false);
        try {
            for (int y = 0; y < h; y++) {
                source.getRGB(0, y, w, 1, row, 0, w);
                for (int x = 0; x < w; x++) image.setPixel(x, y, row[x]);
            }
        } catch (RuntimeException ex) {
            image.close();
            throw ex;
        }
        return image;
    }

    /** Null if it cannot be read. Reloaded if the file changed */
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

    public static void reset() {
        for (String file : List.copyOf(CACHE.keySet())) release(file);
        CHECKED.clear();
        FAILED.clear();
    }

    /** Body yaw with rotx and rotz. Local axes: -Z is the front, +Y up */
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

    /** Top left, bottom left, bottom right, top right, seen from the front */
    private static Vec3[] corners(NpcData d) {
        double hw = width(d) / 2.0;
        double hh = hw * aspect(d);
        Quaternionf q = rotationOf(d);
        return new Vec3[] {corner(d, q, hw, hh), corner(d, q, hw, -hh), corner(d, q, -hw, -hh), corner(d, q, -hw, hh)};
    }

    /** Used for picking and for the axes. Slightly thickened, so thin panels can be hit */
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

    /** Called after entities are submitted, relative to the camera */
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

    /** Paints the opaque pixels for the cut mask */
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

    // Top left, bottom left, bottom right, top right, seen from the front (-Z). Left is +X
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

    /** Draws the frame. Not shown while the HUD is hidden */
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
            if (texture(d.entityType()) == null) {   // Add the diagonals if the image cannot be read
                Gizmos.line(c[0], c[2], color, 2f);
                Gizmos.line(c[1], c[3], color, 2f);
            }
        }
    }
}
