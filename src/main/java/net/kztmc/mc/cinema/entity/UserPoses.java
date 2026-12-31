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
 * Poses saved by the player, one json per pose in config/cinema/poses/, so they can be shared.
 * Only the position and rotation of the head, body, arms and legs are stored.
 */
public final class UserPoses {
    private UserPoses() {}

    private static final String FORMAT = "cinema-pose";
    private static final int VERSION = 1;
    private static final long MAX_BYTES = 64 * 1024;
    private static final int MAX_NAME = 40;
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    public record Saved(Path file, PosePresets.Preset preset) {}

    private record Cached(long modified, PosePresets.Preset preset) {}

    private static final Map<Path, Cached> CACHE = new HashMap<>();   // Files that did not change are not read again

    public static Path dir() {
        return FabricLoader.getInstance().getConfigDir().resolve("cinema").resolve("poses");
    }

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

    /** Saves to a new file and returns it, or null on failure */
    public static Path save(PosePresets.Preset preset) {
        Path file = freeFile(preset.name());
        return write(preset, file) ? file : null;
    }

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

    /** Adds a pose file from elsewhere to the saved poses. Null if it cannot be read */
    public static PosePresets.Preset importFile(Path file) {
        PosePresets.Preset preset = read(file, true);
        return preset != null && save(preset) != null ? preset : null;
    }

    /** Tells a pose file from a group file */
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

    // Three numbers, 0 where missing, and limited to the range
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

    public static String fileName(String name) {
        String base = name.replaceAll("[\\\\/:*?\"<>|\\p{Cntrl}]", "_").strip().replaceAll("\\.+$", "");
        return base.isEmpty() ? "pose" : base;
    }

    // Appends _2, _3 and so on if the name is taken
    private static Path freeFile(String name) {
        String base = fileName(name);
        Path file = dir().resolve(base + ".json");
        for (int n = 2; Files.exists(file); n++) file = dir().resolve(base + "_" + n + ".json");
        return file;
    }
}
