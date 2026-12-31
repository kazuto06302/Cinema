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
import net.kztmc.mc.cinema.npc.NpcStorage;

/** 星を付けたもの(お気に入り)の一覧。config/cinema/ のファイルに保存する。モブ・シェーダー・プレイヤーで使う */
public final class Favorites {
    private static final Gson GSON = new Gson();

    private final Path file;
    private final boolean ignoreCase;
    private Set<String> ids;

    public Favorites(String fileName) {
        this(fileName, false);
    }

    /** ignoreCase: 大文字と小文字を区別しない(プレイヤーの名前) */
    public Favorites(String fileName, boolean ignoreCase) {
        this.ignoreCase = ignoreCase;
        this.file = FabricLoader.getInstance().getConfigDir().resolve("cinema").resolve(fileName);
    }

    private Set<String> ids() {
        if (ids != null) return ids;
        ids = new LinkedHashSet<>();
        try {
            if (Files.exists(file)) {
                Set<String> read = GSON.fromJson(Files.readString(file), new TypeToken<LinkedHashSet<String>>() {}.getType());
                if (read != null) for (String id : read) if (id != null && find(id) == null) ids.add(id);
            }
        } catch (IOException | RuntimeException e) {
            Cinema.LOGGER.warn("[Cinema] could not read {}", file, e);
            NpcStorage.keepBroken(file);   // このあとの保存で、中身が失われないように
        }
        return ids;
    }

    /** 付けた順 */
    public List<String> all() {
        return List.copyOf(ids());
    }

    /** 登録してある書き方(大文字小文字)。なければ null */
    private String find(String id) {
        if (!ignoreCase) return ids().contains(id) ? id : null;
        for (String s : ids()) if (s.equalsIgnoreCase(id)) return s;
        return null;
    }

    public boolean is(String id) {
        return find(id) != null;
    }

    /** 登録済みなら解除、未登録なら登録する。保存も行う */
    public void toggle(String id) {
        String known = find(id);
        if (known != null) ids().remove(known);
        else ids().add(id);
        if (NpcStorage.isProtected(file)) return;
        try {
            NpcStorage.write(file, GSON.toJson(ids()));
        } catch (IOException e) {
            Cinema.LOGGER.warn("[Cinema] could not write {}", file, e);
        }
    }
}
