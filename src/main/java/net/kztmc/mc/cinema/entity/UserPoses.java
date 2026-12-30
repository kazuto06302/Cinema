package net.kztmc.mc.cinema.entity;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Stream;
import net.fabricmc.loader.api.FabricLoader;
import net.kztmc.mc.cinema.Cinema;
import net.kztmc.mc.cinema.npc.NpcStorage;

/**
 * 自分で保存したポーズ。config/cinema/poses/ に、1つずつ json で置く(そのまま、ほかの人に渡せる)。
 * 入るのは、頭・胴・腕・脚の位置と回転だけ。
 */
public final class UserPoses {
    private UserPoses() {}

    private static final String FORMAT = "cinema-pose";
    private static final int VERSION = 1;
    private static final long MAX_BYTES = 64 * 1024;
    private static final int MAX_NAME = 40;
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    /** 保存してあるポーズと、そのファイル */
    public record Saved(Path file, PosePresets.Preset preset) {}

    private record Cached(long modified, PosePresets.Preset preset) {}

    private static final Map<Path, Cached> CACHE = new HashMap<>();   // 変わっていないファイルは、読み直さない

    public static Path dir() {
        return FabricLoader.getInstance().getConfigDir().resolve("cinema").resolve("poses");
    }

    /** 保存してあるポーズ(名前の順)。読めないファイルは、飛ばす */
    public static List<Saved> all() {
        Path dir = dir();
        List<Saved> out = new ArrayList<>();
        if (!Files.isDirectory(dir)) return out;
        List<Path> files;
        try (Stream<Path> s = Files.list(dir)) {
            files = s.filter(p -> p.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".json")).sorted().toList();
        } catch (IOException ex) {
            Cinema.LOGGER.warn("[Cinema] could not list {}", dir, ex);
            return out;
        }
        CACHE.keySet().retainAll(files);
        for (Path file : files) {
            long modified;
            try {
                modified = Files.getLastModifiedTime(file).toMillis();
            } catch (IOException ex) {
                continue;
            }
            Cached c = CACHE.get(file);
            if (c == null || c.modified() != modified) {
                c = new Cached(modified, read(file, true));
                CACHE.put(file, c);
            }
            if (c.preset() != null) out.add(new Saved(file, c.preset()));
        }
        return out;
    }

    /** 新しいファイルとして保存する。保存したファイルを返す。失敗したら null */
    public static Path save(PosePresets.Preset preset) {
        Path file = freeFile(preset.name());
        return write(preset, file) ? file : null;
    }

    /** 選んだ場所へ書き出す。書けたら true */
    public static boolean write(PosePresets.Preset preset, Path file) {
        JsonObject root = new JsonObject();
        root.addProperty("format", FORMAT);
        root.addProperty("version", VERSION);
        root.addProperty("name", preset.name());
        JsonObject parts = new JsonObject();
        for (int i = 0; i < PosePresets.PARTS.length; i++) {
            JsonObject part = new JsonObject();
            part.add("position", array(preset.offsets()[i]));
            part.add("rotation", array(preset.angles()[i]));
            parts.add(PosePresets.PARTS[i], part);
        }
        root.add("parts", parts);
        try {
            if (file.toAbsolutePath().getParent() != null) Files.createDirectories(file.toAbsolutePath().getParent());
            NpcStorage.write(file, GSON.toJson(root));
            return true;
        } catch (IOException | RuntimeException ex) {
            Cinema.LOGGER.warn("[Cinema] could not write the pose {}", file, ex);
            return false;
        }
    }

    /** ほかの場所のファイルを読んで、保存してあるポーズに加える。読めなければ null */
    public static PosePresets.Preset importFile(Path file) {
        PosePresets.Preset preset = read(file, true);
        return preset != null && save(preset) != null ? preset : null;
    }

    /** ポーズのファイルか(グループのファイルと見分ける) */
    public static boolean isPose(Path file) {
        return read(file, false) != null;
    }

    private static PosePresets.Preset read(Path file, boolean warn) {
        try {
            if (Files.size(file) > MAX_BYTES) return null;
            JsonObject root = GSON.fromJson(Files.readString(file, StandardCharsets.UTF_8), JsonObject.class);
            if (root == null || !root.has("format") || !FORMAT.equals(root.get("format").getAsString())) return null;
            JsonObject parts = root.getAsJsonObject("parts");
            if (parts == null) return null;
            int count = PosePresets.PARTS.length;
            float[][] offsets = new float[count][];
            float[][] angles = new float[count][];
            for (int i = 0; i < count; i++) {
                JsonObject part = parts.getAsJsonObject(PosePresets.PARTS[i]);
                offsets[i] = values(part, "position", 320f);
                angles[i] = values(part, "rotation", 3600f);
            }
            String name = root.has("name") ? root.get("name").getAsString().replaceAll("[\\p{Cntrl}\u00a7]", "").strip() : "";
            if (name.isEmpty()) name = file.getFileName().toString().replaceFirst("(?i)\\.json$", "");
            if (name.length() > MAX_NAME) name = name.substring(0, MAX_NAME);
            return PosePresets.custom(name, offsets, angles);
        } catch (IOException | RuntimeException ex) {
            if (warn) Cinema.LOGGER.warn("[Cinema] could not read the pose {}", file, ex);
            return null;
        }
    }

    // 3つの数。なければ 0。変な値(数でない・大きすぎる)は、範囲に収める
    private static float[] values(JsonObject part, String key, float limit) {
        float[] out = new float[3];
        JsonElement e = part == null ? null : part.get(key);
        if (e == null || !e.isJsonArray()) return out;
        JsonArray a = e.getAsJsonArray();
        for (int i = 0; i < 3 && i < a.size(); i++) {
            float v = a.get(i).getAsFloat();
            out[i] = Float.isFinite(v) ? Math.clamp(v, -limit, limit) : 0f;
        }
        return out;
    }

    private static JsonArray array(float[] v) {
        JsonArray a = new JsonArray();
        for (int i = 0; i < 3; i++) a.add(v == null ? 0f : v[i]);
        return a;
    }

    /** ファイル名に使えない文字を除いた名前 */
    public static String fileName(String name) {
        String base = name.replaceAll("[\\\\/:*?\"<>|\\p{Cntrl}]", "_").strip().replaceAll("\\.+$", "");
        return base.isEmpty() ? "pose" : base;
    }

    // まだ無い名前にする(同じ名前なら _2, _3 ...)
    private static Path freeFile(String name) {
        String base = fileName(name);
        Path file = dir().resolve(base + ".json");
        for (int n = 2; Files.exists(file); n++) file = dir().resolve(base + "_" + n + ".json");
        return file;
    }
}
