package net.kztmc.mc.cinema.ui.core;

import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import net.fabricmc.loader.api.FabricLoader;
import net.kztmc.mc.cinema.Cinema;

/** 星を付けたもの(お気に入り)の一覧。config/cinema/ のファイルに保存する。モブ・シェーダー・プレイヤーで使う */
public final class Favorites {
    private static final Gson GSON = new Gson();

    private final Path file;
    private Set<String> ids;

    public Favorites(String fileName) {
        this.file = FabricLoader.getInstance().getConfigDir().resolve("cinema").resolve(fileName);
    }

    private Set<String> ids() {
        if (ids != null) return ids;
        ids = new LinkedHashSet<>();
        try {
            if (Files.exists(file)) {
                Set<String> read = GSON.fromJson(Files.readString(file), new TypeToken<LinkedHashSet<String>>() {}.getType());
                if (read != null) ids.addAll(read);
            }
        } catch (IOException | RuntimeException e) {
            Cinema.LOGGER.warn("[Cinema] could not read {}", file, e);
        }
        return ids;
    }

    /** 付けた順 */
    public List<String> all() {
        return List.copyOf(ids());
    }

    public boolean is(String id) {
        return ids().contains(id);
    }

    /** 登録済みなら解除、未登録なら登録する。保存も行う */
    public void toggle(String id) {
        if (!ids().remove(id)) ids().add(id);
        try {
            Files.createDirectories(file.getParent());
            Files.writeString(file, GSON.toJson(ids()));
        } catch (IOException e) {
            Cinema.LOGGER.warn("[Cinema] could not write {}", file, e);
        }
    }
}
