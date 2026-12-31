package net.kztmc.mc.cinema.npc;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.serialization.JsonOps;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;
import net.fabricmc.loader.api.FabricLoader;
import net.kztmc.mc.cinema.Cinema;
import net.minecraft.client.Minecraft;
import net.minecraft.core.HolderLookup;
import net.minecraft.resources.RegistryOps;
import net.minecraft.world.level.storage.LevelResource;

public final class NpcStorage {
    private static final int SCHEMA_VERSION = 1;
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    private NpcStorage() {}

    /** Part of the file name. If characters were replaced, a hash of the original is appended, so that worlds cannot clash */
    public static String worldKey(Minecraft mc) {
        return safeKey(rawKey(mc));
    }

    public static String worldKeyOf(String levelId) {
        return safeKey("sp_" + levelId);
    }

    public static String serverKeyOf(String address) {
        return safeKey("mp_" + address);
    }

    private static String safeKey(String raw) {
        String safe = raw.replaceAll("[^A-Za-z0-9._-]", "_");
        if (safe.equals(raw)) return safe;
        String hash = UUID.nameUUIDFromBytes(raw.getBytes(StandardCharsets.UTF_8)).toString().substring(0, 8);
        return safe + "_" + hash;
    }

    /** The save folder in singleplayer, the address in multiplayer */
    private static String rawKey(Minecraft mc) {
        String raw;
        if (mc.getSingleplayerServer() != null) {
            Path root = mc.getSingleplayerServer().getWorldPath(LevelResource.ROOT).normalize();
            raw = "sp_" + root.getFileName();
        } else if (mc.getCurrentServer() != null) {
            raw = "mp_" + mc.getCurrentServer().ip;
        } else {
            raw = "unknown";
        }
        return raw;
    }

    public static Path fileOf(String key) {
        return file(key);
    }

    private static Path file(String key) {
        return directory().resolve(key + ".json");
    }

    /** Whether this world was entered with Cinema before. The render file is written on the first visit, even without NPCs */
    static boolean visited(String key) {
        return Files.exists(file(key)) || Files.exists(directory().resolve(key + ".render.json"));
    }

    private static Path directory() {
        return FabricLoader.getInstance().getConfigDir().resolve("cinema");
    }

    private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss");
    /** Files that could be neither read nor backed up. They are never overwritten */
    private static final Set<Path> PROTECTED = new HashSet<>();

    /** Copies a file that could not be read completely to "<name>.broken-<time>", so that saving later loses nothing */
    public static void keepBroken(Path path) {
        String prefix = path.getFileName() + ".broken-";
        try {
            try (Stream<Path> files = Files.list(path.getParent())) {
                for (Path p : files.filter(f -> f.getFileName().toString().startsWith(prefix)).toList()) {
                    if (Files.mismatch(p, path) == -1L) return;   // The same content was already kept
                }
            }
            Path copy = path.resolveSibling(prefix + LocalDateTime.now().format(STAMP));
            Files.copy(path, copy, StandardCopyOption.REPLACE_EXISTING);
            Cinema.LOGGER.warn("[Cinema] {} could not be read completely. The original was kept as {}", path, copy.getFileName());
        } catch (IOException ex) {
            PROTECTED.add(path);
            Cinema.LOGGER.error("[Cinema] could not back up {}. It will not be overwritten", path, ex);
        }
    }

    /** Writes to another file first, so a crash cannot leave half a file */
    public static void write(Path path, String text) throws IOException {
        Files.createDirectories(path.getParent());
        Path tmp = path.resolveSibling(path.getFileName() + ".tmp");
        Files.writeString(tmp, text, StandardCharsets.UTF_8);
        Files.move(tmp, path, StandardCopyOption.REPLACE_EXISTING);
    }

    public static boolean isProtected(Path path) {
        return PROTECTED.contains(path);
    }

    /** Call it when loading starts */
    public static void unprotect(Path path) {
        PROTECTED.remove(path);
    }

    public static List<NpcData> load(String key, HolderLookup.Provider registries) {
        List<NpcData> out = new ArrayList<>();
        Path path = file(key);
        unprotect(path);
        if (!Files.exists(path)) return out;
        boolean[] broken = {false};
        try {
            JsonObject root = GSON.fromJson(Files.readString(path, StandardCharsets.UTF_8), JsonObject.class);
            RegistryOps<JsonElement> ops = RegistryOps.create(JsonOps.INSTANCE, registries);
            for (JsonElement e : root.getAsJsonArray("npcs")) {
                // One broken NPC does not stop the others
                NpcData.CODEC.parse(ops, e)
                        .resultOrPartial(err -> {
                            broken[0] = true;
                            Cinema.LOGGER.warn("NPC load error: {}", err);
                        })
                        .ifPresent(out::add);
            }
        } catch (Exception ex) {
            broken[0] = true;
            Cinema.LOGGER.error("Failed to load {}", path, ex);
        }
        if (broken[0]) keepBroken(path);
        return out;
    }

    public static void save(String key, HolderLookup.Provider registries, List<NpcData> defs) {
        Path path = file(key);
        if (isProtected(path)) return;
        try {
            RegistryOps<JsonElement> ops = RegistryOps.create(JsonOps.INSTANCE, registries);
            JsonArray arr = new JsonArray();
            for (NpcData d : defs) {
                NpcData.CODEC.encodeStart(ops, d)
                        .resultOrPartial(err -> Cinema.LOGGER.warn("NPC save error: {}", err))
                        .ifPresent(arr::add);
            }
            JsonObject root = new JsonObject();
            root.addProperty("version", SCHEMA_VERSION);
            root.add("npcs", arr);
            write(path, GSON.toJson(root));
        } catch (IOException ex) {
            Cinema.LOGGER.error("Failed to save {}", path, ex);
        }
    }
}
