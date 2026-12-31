package net.kztmc.mc.cinema.ui.npc;

import net.kztmc.mc.cinema.ui.core.Favorites;

public final class MobFavorites {
    private MobFavorites() {}

    private static final Favorites STORE = new Favorites("mob_favorites.json");

    public static boolean is(String id) {
        return STORE.is(id);
    }

    /** Adds or removes it, and saves */
    public static void toggle(String id) {
        STORE.toggle(id);
    }
}
