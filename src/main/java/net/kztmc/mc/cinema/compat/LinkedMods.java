package net.kztmc.mc.cinema.compat;

import java.util.ArrayList;
import java.util.List;
import net.fabricmc.loader.api.FabricLoader;

/**
 * Which of the optional mods are loaded.
 * Also used by LinkedMixins, so this class must not touch Minecraft classes.
 */
public final class LinkedMods {
    private LinkedMods() {}

    public static final boolean SODIUM = loaded("sodium");
    public static final boolean IRIS = loaded("iris");
    public static final boolean SODIUM_EXTRA = loaded("sodium-extra");

    /** The ids are also the Modrinth page names */
    public enum Recommended {
        SODIUM("sodium", "Sodium"), IRIS("iris", "Iris"), SODIUM_EXTRA("sodium-extra", "Sodium Extra");

        public final String id;
        public final String label;

        Recommended(String id, String label) {
            this.id = id;
            this.label = label;
        }
    }

    private static boolean loaded(String id) {
        return FabricLoader.getInstance().isModLoaded(id);
    }

    public static List<Recommended> missing() {
        List<Recommended> list = new ArrayList<>();
        for (Recommended r : Recommended.values()) if (!loaded(r.id)) list.add(r);
        return list;
    }
}
