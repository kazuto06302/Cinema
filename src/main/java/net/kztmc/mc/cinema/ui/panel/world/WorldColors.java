package net.kztmc.mc.cinema.ui.panel.world;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import net.fabricmc.loader.api.FabricLoader;
import net.kztmc.mc.cinema.Cinema;
import net.kztmc.mc.cinema.npc.NpcStorage;

/** Saves the color grading and the tone curves per world */
public final class WorldColors {
    private WorldColors() {}

    static final class Values {
        float brightness, saturation, luminance, hue;
        float[] curveRgb, curveR, curveG, curveB;   // x, y, x, y, ... Missing = unchanged
    }

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static String world;   // Null outside of a world
    /** The old values shared by all worlds. Copied to worlds that were used before colors were saved per world */
    private static Values seed = new Values();

    private static Path file(String worldKey) {
        return FabricLoader.getInstance().getConfigDir().resolve("cinema").resolve(worldKey + ".color.json");
    }

    static void setSeed(Values values) {
        seed = values;
    }

    static Values seed() {
        return seed;
    }

    private static Values now() {
        Values v = new Values();
        v.brightness = ColorGrade.brightness;
        v.saturation = ColorGrade.saturation;
        v.luminance = ColorGrade.luminance;
        v.hue = ColorGrade.hue;
        if (!ToneCurve.isDefault(0)) v.curveRgb = ToneCurve.flat(0);
        if (!ToneCurve.isDefault(1)) v.curveR = ToneCurve.flat(1);
        if (!ToneCurve.isDefault(2)) v.curveG = ToneCurve.flat(2);
        if (!ToneCurve.isDefault(3)) v.curveB = ToneCurve.flat(3);
        return v;
    }

    private static void apply(Values v) {
        ColorGrade.brightness = Math.max(-1f, Math.min(1f, v.brightness));
        ColorGrade.saturation = Math.max(-1f, Math.min(1f, v.saturation));
        ColorGrade.luminance = Math.max(-1f, Math.min(1f, v.luminance));
        ColorGrade.hue = Math.max(-180f, Math.min(180f, v.hue));
        ToneCurve.setFlat(0, v.curveRgb);
        ToneCurve.setFlat(1, v.curveR);
        ToneCurve.setFlat(2, v.curveG);
        ToneCurve.setFlat(3, v.curveB);
    }

    static String toJson() {
        return GSON.toJson(now());
    }

    /** For undo */
    static void fromJson(String json) {
        apply(GSON.fromJson(json, Values.class));
    }

    /** known: whether Cinema was used in this world before. New worlds start without grading */
    public static void loadWorld(String worldKey, boolean known) {
        world = worldKey;
        Path path = file(worldKey);
        Values values = null;
        NpcStorage.unprotect(path);
        try {
            if (Files.exists(path)) {
                values = GSON.fromJson(Files.readString(path), Values.class);
                if (values == null) values = new Values();
            }
        } catch (IOException | RuntimeException e) {
            Cinema.LOGGER.warn("[Cinema] could not read {}", path, e);
            NpcStorage.keepBroken(path);
            values = new Values();
        }
        boolean first = values == null;
        if (first) values = known ? seed : new Values();
        apply(values);
        if (first) saveWorld();   // Decides only once whether the old values are copied
    }

    static void saveWorld() {
        if (world == null) return;
        try {
            Path path = file(world);
            if (!NpcStorage.isProtected(path)) NpcStorage.write(path, toJson());
        } catch (IOException e) {
            Cinema.LOGGER.warn("[Cinema] could not write the color settings", e);
        }
    }

    /** Saves and removes the grading, so nothing carries over to the next world */
    public static void leaveWorld() {
        if (world == null) return;
        saveWorld();
        world = null;
        apply(new Values());
    }
}
