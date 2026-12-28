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
import java.nio.file.attribute.BasicFileAttributes;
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

/** config/cinema/<world-key>.json にNPC定義を保存/読込する。 */
public final class NpcStorage {
    private static final int SCHEMA_VERSION = 1;
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    private NpcStorage() {}

    /** 保存ファイルの名前に使う、ワールドの名前。使えない文字を置き換えたときは、別のワールドと重ならないように、元の名前のハッシュを付ける */
    public static String worldKey(Minecraft mc) {
        String raw = rawKey(mc);
        String safe = legacyKey(raw);
        if (safe.equals(raw)) return safe;
        String hash = UUID.nameUUIDFromBytes(raw.getBytes(StandardCharsets.UTF_8)).toString().substring(0, 8);
        return safe + "_" + hash;
    }

    /** 以前の名前(ハッシュなし)。「テスト」と「サムネ」が、同じ名前になっていた */
    private static String legacyKey(String raw) {
        return raw.replaceAll("[^A-Za-z0-9._-]", "_");
    }

    /** シングル: セーブフォルダ名 / マルチ: サーバーアドレス */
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

    private static Path file(String key) {
        return directory().resolve(key + ".json");
    }

    private static Path directory() {
        return FabricLoader.getInstance().getConfigDir().resolve("cinema");
    }

    /**
     * 以前の名前のファイルがあれば、新しい名前へコピーする(ワールドに入ったとき、読み込む前に呼ぶ)。
     * 以前のファイルは、複数のワールドで共有されていたかもしれないので、消さずに残す。
     */
    public static void migrate(Minecraft mc, String key) {
        String old = legacyKey(rawKey(mc));
        if (old.equals(key)) return;
        Path from = file(old);
        if (Files.exists(file(key)) || !Files.exists(from)) return;
        try {
            // 以前のファイルを最後に使ったあとで作られたワールドは、無関係なので、引き継がない
            if (mc.getSingleplayerServer() != null) {
                Path root = mc.getSingleplayerServer().getWorldPath(LevelResource.ROOT).normalize();
                var created = Files.readAttributes(root, BasicFileAttributes.class).creationTime();
                if (created.compareTo(Files.getLastModifiedTime(from)) > 0) return;
            }
            // 本体(.json)は最後。途中で失敗したら、次に入ったときに、やり直す
            for (String suffix : List.of(".groups.json", ".texts.json", ".json")) {
                Path source = directory().resolve(old + suffix);
                if (Files.exists(source)) {
                    Files.copy(source, directory().resolve(key + suffix), StandardCopyOption.REPLACE_EXISTING);
                }
            }
            Cinema.LOGGER.info("[Cinema] copied the NPC files of {} to {}", old, key);
        } catch (IOException ex) {
            Cinema.LOGGER.warn("[Cinema] could not copy the NPC files of {} to {}", old, key, ex);
        }
    }

    // ---- 読めなかったファイルの保護 ----

    private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss");
    /** 読めず、退避もできなかったファイル。上書きすると中身が失われるので、保存しない */
    private static final Set<Path> PROTECTED = new HashSet<>();

    /** 読めなかった(一部だけのときも)ファイルを、「元の名前.broken-日時」へコピーして残す。このあとの保存で、中身が失われないように */
    public static void keepBroken(Path path) {
        String prefix = path.getFileName() + ".broken-";
        try {
            try (Stream<Path> files = Files.list(path.getParent())) {
                for (Path p : files.filter(f -> f.getFileName().toString().startsWith(prefix)).toList()) {
                    if (Files.mismatch(p, path) == -1L) return;   // 同じ中身を、もう残してある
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

    /** 書き込みの途中で落ちても壊れないように、別の名前で書いてから、置き換える */
    public static void write(Path path, String text) throws IOException {
        Files.createDirectories(path.getParent());
        Path tmp = path.resolveSibling(path.getFileName() + ".tmp");
        Files.writeString(tmp, text, StandardCharsets.UTF_8);
        Files.move(tmp, path, StandardCopyOption.REPLACE_EXISTING);
    }

    /** 上書きしてはいけないファイルか */
    public static boolean isProtected(Path path) {
        return PROTECTED.contains(path);
    }

    /** 読み込みを始めるときに呼ぶ(前回の保護を解く) */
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
                // 1体壊れていても他は読み込む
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
