package net.kztmc.mc.cinema.ui.panel.world;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import net.fabricmc.loader.api.FabricLoader;
import net.kztmc.mc.cinema.Cinema;
import net.kztmc.mc.cinema.Dev;
import net.kztmc.mc.cinema.npc.NpcManager;
import net.kztmc.mc.cinema.npc.NpcStorage;
import net.minecraft.client.CloudStatus;

/** Saves the settings of the render panel */
public final class WorldSettings {
    private WorldSettings() {}

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Path FILE = FabricLoader.getInstance().getConfigDir().resolve("cinema/world_panel.json");
    private static final long FLUSH_INTERVAL_MS = 500;

    private static class Data {
        boolean textureFixed;
        int textureTick;
        boolean timeOn;
        int timeTicks;
        boolean weatherOn;
        int weather;
        Map<String, Boolean> render = new HashMap<>();
        boolean moonOn;
        int moonPhase;
        boolean skyOn;
        boolean skySolid;
        int skyColor = 0x00FF00;
        String skyFile = "";
        float skyYaw;
        float skyPitch;
        int skySize = 100;
        boolean skyBright = true;
        boolean biomeOn;
        boolean biomeParticles = true;
        String biomeId = "minecraft:plains";
        boolean fogOn = true;   // Used without Sodium Extra
        Map<String, Integer> extraFog = new HashMap<>();   // Fog distance of Sodium Extra before it was turned off, by dimension
        List<FaceRules.Rule> faceRules = new ArrayList<>();   // Directions and levels
        float colorBrightness, colorSaturation, colorLuminance, colorHue;   // Saved per world now (WorldColors). These are the old shared values
        float[] curveRgb, curveR, curveG, curveB;   // Tone curves (x, y, x, y, ...). Missing = unchanged
    }

    public static boolean textureFixed;
    public static int textureTick;

    private static boolean dirty;
    private static long lastWrite;

    public static void load() {
        NpcStorage.unprotect(FILE);
        try {
            if (!Files.exists(FILE)) return;
            Data d = GSON.fromJson(Files.readString(FILE), Data.class);
            if (d == null) return;
            apply(d);
            WorldColors.setSeed(oldColors(d));
            RenderToggles.setSeed(d.render);   // Saved per world now. This is the start value for worlds without their own file
        } catch (IOException | RuntimeException e) {
            Cinema.LOGGER.warn("[Cinema] could not read world_panel.json", e);
            NpcStorage.keepBroken(FILE);   // Saving later must not lose the content
        }
    }

    private static WorldColors.Values oldColors(Data d) {
        WorldColors.Values v = new WorldColors.Values();
        v.brightness = d.colorBrightness;
        v.saturation = d.colorSaturation;
        v.luminance = d.colorLuminance;
        v.hue = d.colorHue;
        v.curveRgb = d.curveRgb;
        v.curveR = d.curveR;
        v.curveG = d.curveG;
        v.curveB = d.curveB;
        return v;
    }

    private static void apply(Data d) {
        textureFixed = d.textureFixed;
        textureTick = Math.max(0, Math.min(20, d.textureTick));
        ClientOverrides.timeOn = d.timeOn;
        ClientOverrides.timeTicks = Math.floorMod(d.timeTicks, 24000);
        ClientOverrides.weatherOn = d.weatherOn;
        ClientOverrides.weather = Math.max(0, Math.min(2, d.weather));
        ClientOverrides.moonOn = d.moonOn;
        ClientOverrides.moonPhase = Math.max(0, Math.min(7, d.moonPhase));
        ClientOverrides.skyOn = d.skyOn;
        ClientOverrides.skySolid = d.skySolid;
        ClientOverrides.skyColor = d.skyColor & 0xFFFFFF;
        ClientOverrides.skyBright = d.skyBright;
        ClientOverrides.biomeOn = d.biomeOn;
        ClientOverrides.biomeParticles = d.biomeParticles;
        ClientOverrides.biomeId = d.biomeId == null || d.biomeId.isBlank() ? "minecraft:plains" : d.biomeId;
        ClientOverrides.skyFile = d.skyFile == null ? "" : d.skyFile;
        ClientOverrides.skyYaw = Math.max(-100f, Math.min(100f, d.skyYaw));
        ClientOverrides.skyPitch = Math.max(-90f, Math.min(90f, d.skyPitch));
        ClientOverrides.skySize = Math.max(CustomSky.MIN_SIZE, Math.min(CustomSky.MAX_SIZE, d.skySize));
        FaceRules.setAll(d.faceRules);
        RenderSync.ownFogOn = d.fogOn;
        RenderSync.extraFog.clear();
        if (d.extraFog != null) RenderSync.extraFog.putAll(d.extraFog);
    }

    /** A copy of the current settings */
    private static Data current() {
        Data d = new Data();
        d.textureFixed = textureFixed;
        d.textureTick = textureTick;
        d.timeOn = ClientOverrides.timeOn;
        d.timeTicks = ClientOverrides.timeTicks;
        d.weatherOn = ClientOverrides.weatherOn;
        d.weather = ClientOverrides.weather;
        d.moonOn = ClientOverrides.moonOn;
        d.moonPhase = ClientOverrides.moonPhase;
        d.skyOn = ClientOverrides.skyOn;
        d.skySolid = ClientOverrides.skySolid;
        d.skyColor = ClientOverrides.skyColor;
        d.skyFile = ClientOverrides.skyFile;
        d.skyYaw = ClientOverrides.skyYaw;
        d.skyPitch = ClientOverrides.skyPitch;
        d.skySize = ClientOverrides.skySize;
        d.skyBright = ClientOverrides.skyBright;
        d.biomeOn = ClientOverrides.biomeOn;
        d.biomeParticles = ClientOverrides.biomeParticles;
        d.biomeId = ClientOverrides.biomeId;
        d.faceRules = new ArrayList<>(FaceRules.all());
        WorldColors.Values old = WorldColors.seed();   // Keep the shared values. The current ones go into the file of the world
        d.colorBrightness = old.brightness;
        d.colorSaturation = old.saturation;
        d.colorLuminance = old.luminance;
        d.colorHue = old.hue;
        d.curveRgb = old.curveRgb;
        d.curveR = old.curveR;
        d.curveG = old.curveG;
        d.curveB = old.curveB;
        d.fogOn = RenderSync.ownFogOn;
        d.extraFog.putAll(RenderSync.extraFog);
        d.render.putAll(RenderToggles.seed());   // Keep the shared values. The current ones go into the file of the world
        return d;
    }

    public static void save() {
        changed();
        try {
            RenderToggles.saveWorld();
            WorldColors.saveWorld();
            if (!NpcStorage.isProtected(FILE)) NpcStorage.write(FILE, GSON.toJson(current()));
            dirty = false;
            lastWrite = System.currentTimeMillis();
            Dev.log("Save", "world settings");
        } catch (IOException e) {
            Cinema.LOGGER.warn("[Cinema] could not write world_panel.json", e);
        }
    }

    /** For values that change often, such as sliders. flush saves them later */
    public static void markDirty() {
        changed();
        dirty = true;
    }

    // ---- Undo and redo, in the same history as the NPCs ----

    /** Settings shared with the game and Sodium Extra. fog is null if it is not linked */
    private record Shared(boolean shadows, CloudStatus clouds, Integer fog) {
        static Shared now() {
            return new Shared(RenderSync.shadows(), RenderSync.clouds(), RenderSync.linkedDistance());
        }
    }

    /** Everything in the render panel, including the toggles, the colors and the lines on faces */
    public record State(String settings, Map<String, Boolean> toggles, String colors, String lines, Shared shared) {}

    private static State known;   // The last known state, which goes into the history when something changes
    private static boolean restoring;

    private static State capture(Shared shared) {
        return new State(GSON.toJson(current()), RenderToggles.values(), WorldColors.toJson(), FaceLines.toJson(), shared);
    }

    public static State state() {
        if (known == null) resetHistory();
        return known;
    }

    /** Starts over after loading the settings of a world */
    public static void resetHistory() {
        known = capture(Shared.now());
    }

    /** Call it after a change. Puts the previous state into the history. One drag counts as one step */
    static void changed() {
        if (known == null || restoring) return;
        State now = capture(known.shared());
        if (now.equals(known)) return;
        NpcManager.recordOperation();   // The history gets known, the state before the change
        known = now;
    }

    /**
     * Shadows, clouds and fog can also be changed in the game settings. Only keep the values from right before and after a change
     * made here, so undo does not revert the others
     */
    static void beforeShared() {
        if (known == null || restoring) return;
        known = new State(known.settings(), known.toggles(), known.colors(), known.lines(), Shared.now());
    }

    static void afterShared() {
        if (known == null || restoring) return;
        Shared now = Shared.now();
        if (now.equals(known.shared())) return;
        NpcManager.recordOperation();
        known = new State(known.settings(), known.toggles(), known.colors(), known.lines(), now);
    }

    public static void restore(State s) {
        if (s == null || known == null || s.equals(known)) return;
        restoring = true;
        try {
            if (!s.settings().equals(known.settings())) {
                boolean biomeOn = ClientOverrides.biomeOn;
                String biomeId = ClientOverrides.biomeId;
                apply(GSON.fromJson(s.settings(), Data.class));
                if (biomeOn != ClientOverrides.biomeOn || !biomeId.equals(ClientOverrides.biomeId)) BiomeOverride.apply();
                if (textureFixed) TextureAnimations.fix(textureTick);
                else if (TextureAnimations.isFixed()) TextureAnimations.release();
            }
            RenderToggles.setValues(s.toggles());
            if (!s.colors().equals(known.colors())) WorldColors.fromJson(s.colors());
            if (!s.lines().equals(known.lines())) FaceLines.fromJson(s.lines());
            if (!s.shared().equals(known.shared())) {
                RenderSync.setShadows(s.shared().shadows());
                RenderSync.setClouds(s.shared().clouds());
                RenderSync.setLinkedDistance(s.shared().fog());
            }
            save();
            known = capture(s.shared());
        } finally {
            restoring = false;
        }
    }

    /** When the screen closes, the world is left or the game ends */
    public static void saveIfDirty() {
        FaceLines.saveIfDirty();
        if (dirty) save();
    }

    /** Can be called every frame. Saves if the last save was a while ago */
    public static void flush() {
        FaceLines.flush();
        if (dirty && System.currentTimeMillis() - lastWrite >= FLUSH_INTERVAL_MS) save();
    }

    /** Freezes the textures again after entering a world. Time and weather are read by the mixins every frame */
    public static void applyOnJoin() {
        if (textureFixed) TextureAnimations.fix(textureTick);
    }
}