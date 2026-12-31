package net.kztmc.mc.cinema.ui.npc;

import java.util.ArrayList;
import java.util.List;
import net.kztmc.mc.cinema.npc.PlayerHistory;
import net.kztmc.mc.cinema.ui.core.Favorites;

/** プレイヤー(スキンのユーザー名)のお気に入り。config/cinema/player_favorites.json に保存する */
public final class PlayerFavorites {
    private PlayerFavorites() {}

    private static final Favorites STORE = new Favorites("player_favorites.json", true);

    public static boolean is(String name) {
        return STORE.is(name);
    }

    /** 登録済みなら解除、未登録なら登録する。保存も行う */
    public static void toggle(String name) {
        STORE.toggle(name);
    }

    /** 追加の画面に並べる名前: お気に入り → 履歴。お気に入りは、履歴から消えても残る */
    public static List<String> withHistory() {
        List<String> out = new ArrayList<>(STORE.all());
        for (String name : PlayerHistory.names()) {
            if (!STORE.is(name)) out.add(name);
        }
        return out;
    }
}
