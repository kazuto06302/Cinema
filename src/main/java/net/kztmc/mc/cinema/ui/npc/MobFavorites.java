package net.kztmc.mc.cinema.ui.npc;

import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashSet;
import java.util.Set;
import net.fabricmc.loader.api.FabricLoader;
import net.kztmc.mc.cinema.Cinema;

/** モブ一覧のお気に入り。config/cinema/mob_favorites.json に保存する */
public final class MobFavorites {
    private MobFavorites() {}

    private static final Gson GSON = new Gson();
    private static final Path FILE = FabricLoader.getInstance().getConfigDir().resolve("cinema/mob_favorites.json");
    private static Set<String> ids;

    private static Set<String> ids() {
        if (ids != null) return ids;
        ids = new LinkedHashSet<>();
        try {
            if (Files.exists(FILE)) {
                Set<String> read = GSON.fromJson(Files.readString(FILE), new TypeToken<LinkedHashSet<String>>() {}.getType());
                if (read != null) ids.addAll(read);
            }
        } catch (IOException | RuntimeException e) {
            Cinema.LOGGER.warn("[Cinema] could not read mob_favorites.json", e);
        }
        return ids;
    }

    public static boolean is(String id) {
        return ids().contains(id);
    }

    /** 登録済みなら解除、未登録なら登録する。保存も行う */
    public static void toggle(String id) {
        if (!ids().remove(id)) ids().add(id);
        try {
            Files.createDirectories(FILE.getParent());
            Files.writeString(FILE, GSON.toJson(ids()));
        } catch (IOException e) {
            Cinema.LOGGER.warn("[Cinema] could not write mob_favorites.json", e);
        }
    }
}
