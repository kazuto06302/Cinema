package net.kztmc.mc.cinema.npc;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import java.io.IOException;
import java.io.InputStream;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import net.fabricmc.loader.api.FabricLoader;
import net.kztmc.mc.cinema.Cinema;
import net.kztmc.mc.cinema.entity.EntityFlags;
import net.kztmc.mc.cinema.entity.EntityRotation;
import net.kztmc.mc.cinema.ui.core.Tr;
import net.kztmc.mc.cinema.ui.panel.FileDialogs;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.state.level.LevelRenderState;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.gizmos.Gizmos;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * JSONモデルのNPC。ブロックモデル形式(elements / parent / textures)のJSONを、自前で読んで描く。
 *   entityType : モデルの参照。
 *                「minecraft:block/furnace」のようなIDなら、バニラ・リソースパックの models/ から読む。
 *                「file:名前.json」なら、config/cinema/models/ の中のファイル(Blockbenchの出力など)
 *   options    : SCALE(大きさ。%)、rotx / rotz(傾き)
 * 位置はモデルの下の中心(x・zはモデルの中央、yは底)。向きは体の向き(bodyYRot)。
 * 対応: elements(from/to・rotation・faces の uv・rotation・texture)、parent、textures の # 参照。
 * 非対応: display、ambient occlusion、tintindex(色は付かない)、アニメーションのテクスチャ(最初のコマが出る)。
 */
public final class ModelNpc {
    private ModelNpc() {}

    public static final String FILE_PREFIX = "file:";
    public static final String DEFAULT_REF = "minecraft:block/furnace";

    private static final int FULL_BRIGHT = 0xF000F0;
    private static final long RECHECK_MS = 2000;
    private static final int MAX_DEPTH = 16;
    private static final int COLOR = 0xAAE8EEF7;
    private static final int SELECTED_COLOR = 0xFFFFD83D;

    private record Quad(float[] pos, float[] uv, float nx, float ny, float nz) {}

    private static final class Model {
        final Map<Identifier, List<Quad>> byTexture = new LinkedHashMap<>();
        final float[] min = {Float.MAX_VALUE, Float.MAX_VALUE, Float.MAX_VALUE};
        final float[] max = {-Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE};
        long modified;
        boolean empty() { return byTexture.isEmpty(); }
    }

    private static final Map<String, Model> CACHE = new HashMap<>();
    private static final Map<String, Long> CHECKED = new HashMap<>();
    private static final Map<Path, Identifier> FILE_TEXTURES = new HashMap<>();
    private static final Map<Path, Long> FILE_TEXTURE_TIME = new HashMap<>();
    private static int counter;
    private static boolean warnedRender;

    public static boolean is(NpcData d) {
        return NpcData.MODEL.equals(d.kind());
    }

    public static Path directory() {
        return FabricLoader.getInstance().getConfigDir().resolve("cinema/models");
    }

    public static String shortName(String ref) {
        String s = ref.startsWith(FILE_PREFIX) ? ref.substring(FILE_PREFIX.length()) : ref;
        int slash = s.lastIndexOf('/');
        if (slash >= 0 && ref.startsWith(FILE_PREFIX)) s = s.substring(slash + 1);
        if (s.endsWith(".json")) s = s.substring(0, s.length() - 5);
        return s;
    }

    public static double scale(NpcData d) {
        return Math.max(0.01, d.option(EntityFlags.SCALE, 100) / 100.0);
    }

    /** そのモデルが読めないか(まだなら、ここで読む) */
    public static boolean isFailed(String ref) {
        return model(ref) == null;
    }

    /** ワールドを出入りしたとき・リソースを読み直したとき(読み直す) */
    public static void reset() {
        CACHE.clear();
        CHECKED.clear();
        for (Identifier id : FILE_TEXTURES.values()) Minecraft.getInstance().getTextureManager().release(id);
        FILE_TEXTURES.clear();
        FILE_TEXTURE_TIME.clear();
    }

    // ---- ファイルを選ぶ ----

    /**
     * OSの画面でJSONを選び、config/cinema/models/ に入れて、モデルの参照(file:...)を返す。キャンセル・失敗なら null。
     * 外のファイルは、同じフォルダの png と一緒に、models/<名前>/ にコピーする。
     */
    public static String choose() {
        Path dir = directory();
        try {
            Files.createDirectories(dir);
        } catch (IOException ex) {
            Cinema.LOGGER.warn("[Cinema] could not create the models folder", ex);
            return null;
        }
        Path picked = FileDialogs.open(Tr.get("cinema.ui.model.dialog"), dir);
        if (picked == null || !Files.isRegularFile(picked)) return null;
        try {
            Path root = dir.toAbsolutePath().normalize();
            Path abs = picked.toAbsolutePath().normalize();
            if (abs.startsWith(root)) return FILE_PREFIX + root.relativize(abs).toString().replace('\\', '/');

            String name = abs.getFileName().toString();
            String stem = name.endsWith(".json") ? name.substring(0, name.length() - 5) : name;
            Path folder = root.resolve(stem);
            for (int i = 1; Files.exists(folder); i++) {
                Path same = folder.resolve(name);
                if (Files.isRegularFile(same) && Files.mismatch(abs, same) == -1L) break;   // 同じ中身が、すでにある
                folder = root.resolve(stem + "_" + i);
            }
            Files.createDirectories(folder);
            Files.copy(abs, folder.resolve(name), StandardCopyOption.REPLACE_EXISTING);
            try (DirectoryStream<Path> pngs = Files.newDirectoryStream(abs.getParent(), "*.png")) {
                for (Path png : pngs) Files.copy(png, folder.resolve(png.getFileName().toString()), StandardCopyOption.REPLACE_EXISTING);
            }
            return FILE_PREFIX + root.relativize(folder.resolve(name)).toString().replace('\\', '/');
        } catch (IOException ex) {
            Cinema.LOGGER.warn("[Cinema] could not copy the model", ex);
            return null;
        }
    }

    // ---- 読み込み ----

    private static Model model(String ref) {
        if (ref == null || ref.isBlank()) return null;
        long now = System.currentTimeMillis();
        Model cached = CACHE.get(ref);
        Long checked = CHECKED.get(ref);
        boolean file = ref.startsWith(FILE_PREFIX);
        if (checked != null && now - checked < RECHECK_MS) return cached;
        if (checked != null && !file) return cached;   // リソースのモデルは、読み直さない(reset まで)
        CHECKED.put(ref, now);

        long modified = 0;
        if (file) {
            Path path = filePath(ref.substring(FILE_PREFIX.length()));
            if (path == null || !Files.isRegularFile(path)) {
                CACHE.remove(ref);
                return null;
            }
            try {
                modified = Files.getLastModifiedTime(path).toMillis();
            } catch (IOException ex) {
                return null;
            }
            if (cached != null && cached.modified == modified) return cached;
        }
        try {
            Model m = build(ref);
            if (m == null || m.empty()) {
                CACHE.remove(ref);
                return null;
            }
            m.modified = modified;
            CACHE.put(ref, m);
            return m;
        } catch (RuntimeException ex) {
            Cinema.LOGGER.warn("[Cinema] could not read the model {}", ref, ex);
            CACHE.remove(ref);
            return null;
        }
    }

    /** models/ の中の、安全なパス(外に出る指定は null) */
    private static Path filePath(String rel) {
        if (rel.contains("..") || rel.contains(":")) return null;
        Path root = directory().toAbsolutePath().normalize();
        Path p = root.resolve(rel).normalize();
        return p.startsWith(root) ? p : null;
    }

    private record Src(JsonObject json, Path dir) {}

    private static Src open(String ref, Path context) {
        String withExt = ref.endsWith(".json") ? ref : ref + ".json";
        if (context != null && !ref.contains(":") && !ref.contains("..")) {
            Path root = directory().toAbsolutePath().normalize();
            for (Path base : new Path[] {context, root}) {
                Path p = base.resolve(withExt).normalize();
                if (p.startsWith(root) && Files.isRegularFile(p)) {
                    try (Reader r = Files.newBufferedReader(p, StandardCharsets.UTF_8)) {
                        return new Src(JsonParser.parseReader(r).getAsJsonObject(), p.getParent());
                    } catch (IOException | RuntimeException ex) {
                        Cinema.LOGGER.warn("[Cinema] could not read {}", p, ex);
                        return null;
                    }
                }
            }
        }
        Identifier id = Identifier.tryParse(ref.endsWith(".json") ? ref.substring(0, ref.length() - 5) : ref);
        if (id == null) return null;
        Identifier res = id.withPath("models/" + id.getPath() + ".json");
        Optional<Resource> r = Minecraft.getInstance().getResourceManager().getResource(res);
        if (r.isEmpty()) return null;
        try (Reader reader = r.get().openAsReader()) {
            return new Src(JsonParser.parseReader(reader).getAsJsonObject(), null);
        } catch (IOException | RuntimeException ex) {
            Cinema.LOGGER.warn("[Cinema] could not read {}", res, ex);
            return null;
        }
    }

    private static Model build(String ref) {
        Path dir = null;
        Src first;
        if (ref.startsWith(FILE_PREFIX)) {
            Path p = filePath(ref.substring(FILE_PREFIX.length()));
            if (p == null) return null;
            try (Reader r = Files.newBufferedReader(p, StandardCharsets.UTF_8)) {
                first = new Src(JsonParser.parseReader(r).getAsJsonObject(), p.getParent());
            } catch (IOException ex) {
                return null;
            }
            dir = p.getParent();
        } else {
            first = open(ref, null);
        }
        if (first == null) return null;

        Map<String, String> textures = new HashMap<>();
        JsonArray[] elements = {null};
        collect(first, dir, textures, elements, 0);
        if (elements[0] == null) return null;

        Model model = new Model();
        for (JsonElement e : elements[0]) {
            if (e.isJsonObject()) addElement(model, e.getAsJsonObject(), textures, dir);
        }
        return model;
    }

    /** 子 → 親の順にたどる。textures は子が優先、elements は最初に見つかったもの */
    private static void collect(Src s, Path ctx, Map<String, String> textures, JsonArray[] elements, int depth) {
        if (s.json().has("textures") && s.json().get("textures").isJsonObject()) {
            for (Map.Entry<String, JsonElement> en : s.json().getAsJsonObject("textures").entrySet()) {
                if (en.getValue().isJsonPrimitive()) textures.putIfAbsent(en.getKey(), en.getValue().getAsString());
            }
        }
        if (elements[0] == null && s.json().has("elements") && s.json().get("elements").isJsonArray()) {
            elements[0] = s.json().getAsJsonArray("elements");
        }
        if (depth >= MAX_DEPTH || !s.json().has("parent")) return;
        String parent = s.json().get("parent").getAsString();
        if (parent.startsWith("builtin/") || parent.startsWith("minecraft:builtin/")) return;
        Path next = s.dir() != null ? s.dir() : ctx;
        Src p = open(parent, next);
        if (p != null) collect(p, p.dir() != null ? p.dir() : ctx, textures, elements, depth + 1);
    }

    private static String resolveRef(String value, Map<String, String> textures) {
        for (int i = 0; i < MAX_DEPTH && value != null && value.startsWith("#"); i++) value = textures.get(value.substring(1));
        return value == null || value.startsWith("#") ? null : value;
    }

    private static Identifier textureId(String value, Path dir) {
        if (dir != null && !value.contains(":") && !value.contains("..")) {
            String name = value.endsWith(".png") ? value : value + ".png";
            String baseName = name.substring(name.lastIndexOf('/') + 1);
            Path root = directory().toAbsolutePath().normalize();
            for (Path base : new Path[] {dir, root}) {
                for (String n : new String[] {name, baseName}) {
                    Path p = base.resolve(n).normalize();
                    if (p.startsWith(root) && Files.isRegularFile(p)) {
                        Identifier id = fileTexture(p);
                        if (id != null) return id;
                    }
                }
            }
        }
        Identifier id = Identifier.tryParse(value);
        return id == null ? null : id.withPath("textures/" + id.getPath() + ".png");
    }

    private static Identifier fileTexture(Path p) {
        long modified;
        try {
            modified = Files.getLastModifiedTime(p).toMillis();
        } catch (IOException ex) {
            return null;
        }
        Identifier old = FILE_TEXTURES.get(p);
        if (old != null && FILE_TEXTURE_TIME.getOrDefault(p, -1L) == modified) return old;
        if (old != null) Minecraft.getInstance().getTextureManager().release(old);
        try (InputStream in = Files.newInputStream(p)) {
            NativeImage image = NativeImage.read(in);
            DynamicTexture texture = new DynamicTexture(() -> "cinema_model_" + p.getFileName(), image);
            Identifier id = Identifier.fromNamespaceAndPath(Cinema.MOD_ID, "dynamic/model_" + (counter++));
            Minecraft.getInstance().getTextureManager().register(id, texture);
            FILE_TEXTURES.put(p, id);
            FILE_TEXTURE_TIME.put(p, modified);
            return id;
        } catch (IOException | RuntimeException ex) {
            Cinema.LOGGER.warn("[Cinema] could not read the texture {}", p, ex);
            return null;
        }
    }

    // ---- 面の組み立て ----

    private static final String[] FACES = {"down", "up", "north", "south", "west", "east"};

    private static void addElement(Model model, JsonObject el, Map<String, String> textures, Path dir) {
        float[] from = floats(el.get("from"), 3);
        float[] to = floats(el.get("to"), 3);
        if (from == null || to == null || !el.has("faces") || !el.get("faces").isJsonObject()) return;
        float x1 = Math.min(from[0], to[0]), x2 = Math.max(from[0], to[0]);
        float y1 = Math.min(from[1], to[1]), y2 = Math.max(from[1], to[1]);
        float z1 = Math.min(from[2], to[2]), z2 = Math.max(from[2], to[2]);

        Quaternionf rot = null;
        Vector3f origin = new Vector3f(8, 8, 8);
        float rescale = 1f;
        String axis = "y";
        if (el.has("rotation") && el.get("rotation").isJsonObject()) {
            JsonObject r = el.getAsJsonObject("rotation");
            float[] o = floats(r.get("origin"), 3);
            if (o != null) origin.set(o[0], o[1], o[2]);
            axis = r.has("axis") ? r.get("axis").getAsString() : "y";
            float angle = r.has("angle") ? r.get("angle").getAsFloat() : 0f;
            if (angle != 0f) {
                float rad = (float) Math.toRadians(angle);
                rot = switch (axis) {
                    case "x" -> new Quaternionf().rotationX(rad);
                    case "z" -> new Quaternionf().rotationZ(rad);
                    default -> new Quaternionf().rotationY(rad);
                };
                if (r.has("rescale") && r.get("rescale").getAsBoolean()) rescale = 1f / (float) Math.cos(rad);
            }
        }

        JsonObject faces = el.getAsJsonObject("faces");
        for (String dirName : FACES) {
            if (!faces.has(dirName) || !faces.get(dirName).isJsonObject()) continue;
            JsonObject f = faces.getAsJsonObject(dirName);
            if (!f.has("texture")) continue;
            String tex = resolveRef(f.get("texture").getAsString(), textures);
            if (tex == null) continue;
            Identifier id = textureId(tex, dir);
            if (id == null) continue;

            float[] uv = floats(f.get("uv"), 4);
            if (uv == null) uv = defaultUv(dirName, x1, y1, z1, x2, y2, z2);
            int turn = f.has("rotation") ? Math.floorMod(f.get("rotation").getAsInt() / 90, 4) : 0;

            float[][] corners = corners(dirName, x1, y1, z1, x2, y2, z2);   // 左上・左下・右下・右上
            float[][] uvs = {{uv[0], uv[1]}, {uv[0], uv[3]}, {uv[2], uv[3]}, {uv[2], uv[1]}};
            float[] pos = new float[12];
            float[] puv = new float[8];
            Vector3f normal = normalOf(dirName);
            for (int i = 0; i < 4; i++) {
                Vector3f v = new Vector3f(corners[i][0], corners[i][1], corners[i][2]);
                if (rot != null) {
                    v.sub(origin);
                    if (rescale != 1f) {
                        if (axis.equals("x")) v.mul(1f, rescale, rescale);
                        else if (axis.equals("z")) v.mul(rescale, rescale, 1f);
                        else v.mul(rescale, 1f, rescale);
                    }
                    rot.transform(v);
                    v.add(origin);
                }
                pos[i * 3] = v.x / 16f - 0.5f;
                pos[i * 3 + 1] = v.y / 16f;
                pos[i * 3 + 2] = v.z / 16f - 0.5f;
                for (int k = 0; k < 3; k++) {
                    model.min[k] = Math.min(model.min[k], pos[i * 3 + k]);
                    model.max[k] = Math.max(model.max[k], pos[i * 3 + k]);
                }
                float[] t = uvs[(i + turn) % 4];
                puv[i * 2] = t[0] / 16f;
                puv[i * 2 + 1] = t[1] / 16f;
            }
            if (rot != null) rot.transform(normal);
            model.byTexture.computeIfAbsent(id, k -> new ArrayList<>()).add(new Quad(pos, puv, normal.x, normal.y, normal.z));
        }
    }

    private static float[] floats(JsonElement e, int n) {
        if (e == null || !e.isJsonArray() || e.getAsJsonArray().size() < n) return null;
        float[] out = new float[n];
        for (int i = 0; i < n; i++) out[i] = e.getAsJsonArray().get(i).getAsFloat();
        return out;
    }

    private static float[] defaultUv(String face, float x1, float y1, float z1, float x2, float y2, float z2) {
        return switch (face) {
            case "down" -> new float[] {x1, 16 - z2, x2, 16 - z1};
            case "up" -> new float[] {x1, z1, x2, z2};
            case "north" -> new float[] {16 - x2, 16 - y2, 16 - x1, 16 - y1};
            case "south" -> new float[] {x1, 16 - y2, x2, 16 - y1};
            case "west" -> new float[] {z1, 16 - y2, z2, 16 - y1};
            default -> new float[] {16 - z2, 16 - y2, 16 - z1, 16 - y1};   // east
        };
    }

    /** 外から見て、左上・左下・右下・右上 */
    private static float[][] corners(String face, float x1, float y1, float z1, float x2, float y2, float z2) {
        return switch (face) {
            case "down" -> new float[][] {{x1, y1, z2}, {x1, y1, z1}, {x2, y1, z1}, {x2, y1, z2}};
            case "up" -> new float[][] {{x1, y2, z1}, {x1, y2, z2}, {x2, y2, z2}, {x2, y2, z1}};
            case "north" -> new float[][] {{x2, y2, z1}, {x2, y1, z1}, {x1, y1, z1}, {x1, y2, z1}};
            case "south" -> new float[][] {{x1, y2, z2}, {x1, y1, z2}, {x2, y1, z2}, {x2, y2, z2}};
            case "west" -> new float[][] {{x1, y2, z1}, {x1, y1, z1}, {x1, y1, z2}, {x1, y2, z2}};
            default -> new float[][] {{x2, y2, z2}, {x2, y1, z2}, {x2, y1, z1}, {x2, y2, z1}};   // east
        };
    }

    private static Vector3f normalOf(String face) {
        return switch (face) {
            case "down" -> new Vector3f(0, -1, 0);
            case "up" -> new Vector3f(0, 1, 0);
            case "north" -> new Vector3f(0, 0, -1);
            case "south" -> new Vector3f(0, 0, 1);
            case "west" -> new Vector3f(-1, 0, 0);
            default -> new Vector3f(1, 0, 0);
        };
    }

    // ---- 向き・範囲 ----

    private static Quaternionf rotationOf(NpcData d) {
        float rx = (float) Math.toRadians(d.option(EntityRotation.X, 0) / 100.0);
        float rz = (float) Math.toRadians(d.option(EntityRotation.Z, 0) / 100.0);
        return new Quaternionf().rotateY((float) Math.toRadians(180.0 - d.bodyYRot()))
                .mul(new Quaternionf().rotateX(rx).rotateZ(rz));
    }

    private static Vec3[] boxCorners(NpcData d) {
        Model m = model(d.entityType());
        float[] mn = m == null ? new float[] {-0.5f, 0f, -0.5f} : m.min;
        float[] mx = m == null ? new float[] {0.5f, 1f, 0.5f} : m.max;
        double s = scale(d);
        Quaternionf q = rotationOf(d);
        Vec3[] out = new Vec3[8];
        for (int i = 0; i < 8; i++) {
            Vector3f v = new Vector3f((i & 1) == 0 ? mn[0] : mx[0], (i & 2) == 0 ? mn[1] : mx[1], (i & 4) == 0 ? mn[2] : mx[2]);
            v.mul((float) s);
            q.transform(v);
            out[i] = new Vec3(d.x() + v.x, d.y() + v.y, d.z() + v.z);
        }
        return out;
    }

    /** ワンドの判定と、ギズモの位置に使う範囲 */
    static AABB bounds(NpcData d) {
        double minX = Double.MAX_VALUE, minY = Double.MAX_VALUE, minZ = Double.MAX_VALUE;
        double maxX = -Double.MAX_VALUE, maxY = -Double.MAX_VALUE, maxZ = -Double.MAX_VALUE;
        for (Vec3 v : boxCorners(d)) {
            minX = Math.min(minX, v.x);
            minY = Math.min(minY, v.y);
            minZ = Math.min(minZ, v.z);
            maxX = Math.max(maxX, v.x);
            maxY = Math.max(maxY, v.y);
            maxZ = Math.max(maxZ, v.z);
        }
        return new AABB(minX, minY, minZ, maxX, maxY, maxZ).inflate(0.02);
    }

    // ---- 描画 ----

    public static void submit(PoseStack ps, LevelRenderState levelState, SubmitNodeCollector out) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return;
        String dimension = mc.level.dimension().identifier().toString();
        Vec3 cam = levelState.cameraRenderState.pos;
        for (NpcData d : NpcManager.defs()) {
            if (!is(d) || NpcManager.isHidden(d) || !d.dimension().equals(dimension)) continue;
            Model m = model(d.entityType());
            if (m == null) continue;
            float s = (float) scale(d);
            int col = NpcManager.whiteAlpha(d);
            boolean fade = NpcManager.opacity(d) < 1f;
            ps.pushPose();
            try {
                ps.translate(d.x() - cam.x(), d.y() - cam.y(), d.z() - cam.z());
                ps.rotate(rotationOf(d));
                ps.scale(s, s, s);
                for (Map.Entry<Identifier, List<Quad>> en : m.byTexture.entrySet()) {
                    List<Quad> quads = en.getValue();
                    out.submitCustomGeometry(ps, fade ? RenderTypes.entityTranslucent(en.getKey()) : RenderTypes.entityCutout(en.getKey()), (pose, vc) -> {
                        for (Quad q : quads) emit(pose, vc, q, col);
                    });
                }
            } catch (RuntimeException ex) {
                if (!warnedRender) {
                    warnedRender = true;
                    Cinema.LOGGER.warn("[Cinema] could not render a model", ex);
                }
            } finally {
                ps.popPose();
            }
        }
    }

    /** リムライト用に、このモデルの形を、設定の色(tint)で塗る描画に出す(縁取りの描画の種類。光や色は付かない) */
    public static void submitRim(PoseStack ps, LevelRenderState levelState, SubmitNodeCollector out, NpcData d, int tint) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || !is(d) || !d.dimension().equals(mc.level.dimension().identifier().toString())) return;
        Model m = model(d.entityType());
        if (m == null) return;
        Vec3 cam = levelState.cameraRenderState.pos;
        float s = (float) scale(d);
        ps.pushPose();
        try {
            ps.translate(d.x() - cam.x(), d.y() - cam.y(), d.z() - cam.z());
            ps.rotate(rotationOf(d));
            ps.scale(s, s, s);
            for (Map.Entry<Identifier, List<Quad>> en : m.byTexture.entrySet()) {
                List<Quad> quads = en.getValue();
                out.submitCustomGeometry(ps, RenderTypes.outline(en.getKey()), (pose, vc) -> {
                    for (Quad q : quads) emit(pose, vc, q, tint);
                });
            }
        } catch (RuntimeException ex) {
            if (!warnedRender) {
                warnedRender = true;
                Cinema.LOGGER.warn("[Cinema] could not render a model's rim light", ex);
            }
        } finally {
            ps.popPose();
        }
    }

    private static void emit(PoseStack.Pose pose, VertexConsumer vc, Quad q, int col) {
        for (int i = 0; i < 4; i++) {
            vc.addVertex(pose, q.pos()[i * 3], q.pos()[i * 3 + 1], q.pos()[i * 3 + 2]).setColor(col)
                    .setUv(q.uv()[i * 2], q.uv()[i * 2 + 1]).setOverlay(OverlayTexture.NO_OVERLAY)
                    .setLight(FULL_BRIGHT).setNormal(pose, q.nx(), q.ny(), q.nz());
        }
    }

    private static final int[][] EDGES = {{0, 1}, {2, 3}, {4, 5}, {6, 7}, {0, 2}, {1, 3}, {4, 6}, {5, 7}, {0, 4}, {1, 5}, {2, 6}, {3, 7}};

    /** 毎フレーム、Gizmos の収集中に呼ぶ。範囲の箱を線で出す。HUDを隠している(F1)間は、出さない */
    public static void emitGizmos() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.gui.hud.isHidden()) return;
        String dimension = mc.level.dimension().identifier().toString();
        UUID selected = NpcManager.highlightedId();
        for (NpcData d : NpcManager.defs()) {
            if (!is(d) || NpcManager.isHidden(d) || !d.dimension().equals(dimension)) continue;
            int color = d.id().equals(selected) ? SELECTED_COLOR : COLOR;
            Vec3[] c = boxCorners(d);
            for (int[] e : EDGES) Gizmos.line(c[e[0]], c[e[1]], color, 2f);
        }
    }
}
