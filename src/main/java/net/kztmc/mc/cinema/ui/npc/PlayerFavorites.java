package net.kztmc.mc.cinema.ui.npc;

import java.util.ArrayList;
import java.util.List;
import net.kztmc.mc.cinema.npc.PlayerHistory;
import net.kztmc.mc.cinema.ui.core.Favorites;

public final class PlayerFavorites {
    private PlayerFavorites() {}

    private static final Favorites STORE = new Favorites("player_favorites.json", true);

    public static boolean is(String name) {
        return STORE.is(name);
    }

    /** Adds or removes it, and saves */
    public static void toggle(String name) {
        STORE.toggle(name);
    }

    /** Favorites first, then the history. Favorites stay even if they are gone from the history */
    public static List<String> withHistory() {
        List<String> out = new ArrayList<>(STORE.all());
        for (String name : PlayerHistory.names()) {
            if (!STORE.is(name)) out.add(name);
        }
        return out;
    }
}
