package net.kztmc.mc.cinema.ui.npc;

import net.kztmc.mc.cinema.ui.core.Favorites;

/** モブ一覧のお気に入り。config/cinema/mob_favorites.json に保存する */
public final class MobFavorites {
    private MobFavorites() {}

    private static final Favorites STORE = new Favorites("mob_favorites.json");

    public static boolean is(String id) {
        return STORE.is(id);
    }

    /** 登録済みなら解除、未登録なら登録する。保存も行う */
    public static void toggle(String id) {
        STORE.toggle(id);
    }
}
