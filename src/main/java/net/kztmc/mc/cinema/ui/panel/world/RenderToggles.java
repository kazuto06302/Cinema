package net.kztmc.mc.cinema.ui.panel.world;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;
import net.fabricmc.loader.api.FabricLoader;
import net.kztmc.mc.cinema.Cinema;
import net.kztmc.mc.cinema.npc.NpcStorage;
import net.kztmc.mc.cinema.ui.core.Tr;
import net.kztmc.mc.cinema.ui.panel.CameraPreview;

/** What the client draws. Everything is on by default */
public final class RenderToggles {
    private RenderToggles() {}

    public enum Item {
        SCOREBOARD("scoreboard"),
        ACTION_BAR("action_bar"),
        TITLE("title"),
        BOSS_BAR("boss_bar"),
        CHAT("chat"),
        BLOCKS("blocks"),
        ENTITIES("entities"),
        PARTICLES("particles"),
        NAME_TAGS("name_tags"),
        PLAYERS("players"),
        BEACON_BEAMS("beacon_beams");

        private final String key;
        private boolean on = true;

        Item(String key) {
            this.key = key;
        }

        public String label() {
            return Tr.get("cinema.ui.toggles.item." + key);
        }

        public String shortLabel() {
            return Tr.get("cinema.ui.toggles.short." + key);
        }

        public boolean on() {
            return on;
        }

        public void set(boolean value) {
            on = value;
        }
    }

    public static boolean isOn(Item item) {
        // cut limits what is drawn without changing the settings
        if (CameraPreview.cutting()) {
            return switch (item) {
                case BLOCKS -> CameraPreview.cuttingTerrain();
                case ENTITIES, PLAYERS, PARTICLES -> false;   // Particle NPCs are captured one by one (ParticleNpc#cutState)
                default -> item.on;
            };
        }
        return item.on;
    }

    // ---- Saved per world ----
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static String world;   // Null outside of a world
    /** The old settings shared by all worlds. Copied to worlds without their own file */
    private static Map<String, Boolean> seed = new HashMap<>();

    private static Path file(String worldKey) {
        return FabricLoader.getInstance().getConfigDir().resolve("cinema").resolve(worldKey + ".render.json");
    }

    /** From world_panel.json */
    public static void setSeed(Map<String, Boolean> values) {
        seed = values == null ? new HashMap<>() : new HashMap<>(values);
        // Everything is on outside of a world
    }

    public static Map<String, Boolean> seed() {
        return seed;
    }

    /** Worlds without a file start with the old shared settings */
    public static void loadWorld(String worldKey) {
        world = worldKey;
        resetAll();
        Path path = file(worldKey);
        Map<String, Boolean> values = null;
        NpcStorage.unprotect(path);
        try {
            if (Files.exists(path)) {
                values = GSON.fromJson(Files.readString(path),
                        new TypeToken<Map<String, Boolean>>() {}.getType());
            }
        } catch (IOException | RuntimeException e) {
            Cinema.LOGGER.warn("[Cinema] could not read {}", path, e);
            NpcStorage.keepBroken(path);
        }
        boolean copied = values == null;
        if (copied) values = seed;
        for (Item item : Item.values()) {
            Boolean v = values.get(item.name());
            if (v != null) item.on = v;
        }
        if (copied) saveWorld();
    }

    static Map<String, Boolean> values() {
        Map<String, Boolean> values = new LinkedHashMap<>();
        for (Item item : Item.values()) values.put(item.name(), item.on);
        return values;
    }

    static void setValues(Map<String, Boolean> values) {
        for (Item item : Item.values()) item.on = values.getOrDefault(item.name(), item.on);
    }

    public static void saveWorld() {
        if (world == null) return;
        try {
            Path path = file(world);
            if (!NpcStorage.isProtected(path)) NpcStorage.write(path, GSON.toJson(values()));
        } catch (IOException e) {
            Cinema.LOGGER.warn("[Cinema] could not write the render settings", e);
        }
    }

    /** Saves and turns everything on again, so nothing carries over to the next world */
    public static void leaveWorld() {
        if (world == null) return;
        saveWorld();
        world = null;
        resetAll();
    }

    public static void resetAll() {
        for (Item item : Item.values()) item.on = true;
    }
}