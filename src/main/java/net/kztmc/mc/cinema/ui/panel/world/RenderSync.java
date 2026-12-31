package net.kztmc.mc.cinema.ui.panel.world;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.Map;
import net.kztmc.mc.cinema.Cinema;
import net.kztmc.mc.cinema.compat.LinkedMods;
import net.minecraft.client.CloudStatus;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Options;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;

/**
 * Reads and writes entity shadows, clouds and fog as the same settings that Sodium and Sodium Extra use.
 * Shadows and clouds: Sodium also uses the vanilla options, so changing those is enough.
 * Fog: uses the fog distance of Sodium Extra (atmospheric.distanceChunks: -1 = off, 0 = vanilla, 1 and up = chunks). Without it,
 * FogOverrideMixin does the same.
 * Sodium Extra is accessed by reflection, so a change in it cannot crash the game.
 */
public final class RenderSync {
    private RenderSync() {}

    public static final float FOG_MIN = 0.1f;
    public static final float FOG_MAX = 4f;
    private static final long FLUSH_INTERVAL_MS = 500;

    public static boolean shadows() {
        return Minecraft.getInstance().options.entityShadows().get();
    }

    public static void setShadows(boolean on) {
        WorldSettings.beforeShared();
        Options options = Minecraft.getInstance().options;
        options.entityShadows().set(on);
        options.save();
        WorldSettings.afterShared();
    }

    private static CloudStatus lastCloud = CloudStatus.FANCY;   // The type to return to when clouds are turned on again

    public static CloudStatus clouds() {
        return Minecraft.getInstance().options.cloudStatus().get();
    }

    public static boolean cloudsOn() {
        return clouds() != CloudStatus.OFF;
    }

    /** The current type, or the last one while clouds are off */
    public static CloudStatus cloudQuality() {
        CloudStatus now = clouds();
        return now != CloudStatus.OFF ? now : lastCloud;
    }

    public static void setClouds(CloudStatus status) {
        WorldSettings.beforeShared();
        if (status != CloudStatus.OFF) lastCloud = status;
        Options options = Minecraft.getInstance().options;
        options.cloudStatus().set(status);
        options.save();
        WorldSettings.afterShared();
    }

    // Used without Sodium Extra. Saved by WorldSettings
    public static boolean ownFogOn = true;
    public static float ownFogScale = 1f;

    private static float lastScale = 1f;   // Remembered while the fog is off
    private static boolean linkedDirty;
    private static long linkedWrite;

    /**
     * Whether to use the fog distance of Sodium Extra. Only in the overworld.
     * The Nether, the End and their biomes mostly have environmental fog, which the setting of Sodium Extra would replace. There,
     * all fog is changed here instead.
     */
    private static boolean linkActive() {
        if (!ExtraLink.available()) return false;
        var level = Minecraft.getInstance().level;
        if (level == null || level.dimension() != Level.OVERWORLD) return false;
        var kind = BiomeOverride.activeKind();
        return kind != BiomeOverride.Kind.NETHER && kind != BiomeOverride.Kind.END;
    }

    /** The settings of Sodium Extra can be read and written */
    public static boolean fogLinked() {
        return linkActive();
    }

    /** For the mixin: whether to change the fog here. Not needed when Sodium Extra does it */
    public static boolean ownFogActive() {
        return !linkActive() && (!ownFogOn || ownFogScale != 1f);
    }

    public static boolean fogOn() {
        if (linkActive()) {
            Integer d = ExtraLink.distance();
            if (d != null) return d != ExtraLink.OFF;
        }
        return ownFogOn;
    }

    public static float fogScale() {
        if (linkActive()) {
            Integer d = ExtraLink.distance();
            if (d != null) {
                if (d == ExtraLink.OFF) return lastScale;
                float scale = d == ExtraLink.VANILLA ? 1f : Mth.clamp(d / (float) renderDistance(), FOG_MIN, FOG_MAX);
                lastScale = scale;
                return scale;
            }
        }
        return ownFogScale;
    }

    /** Fog distance of Sodium Extra before it was turned off, by dimension. Saved by WorldSettings */
    public static final Map<String, Integer> extraFog = new HashMap<>();

    /** Null if it is not linked */
    static Integer linkedDistance() {
        return linkActive() ? ExtraLink.distance() : null;
    }

    /** For undo */
    static void setLinkedDistance(Integer distance) {
        if (distance == null || !linkActive() || !ExtraLink.setDistance(distance)) return;
        linkedDirty = true;
        flush(true);
    }

    /** Turning it on restores the distance that was set in Sodium Extra */
    public static void setFogOn(boolean on) {
        ClientLevel level = Minecraft.getInstance().level;
        Integer now = linkActive() ? ExtraLink.distance() : null;
        if (level == null || now == null) {
            setFog(on, ownFogScale, true);
            return;
        }
        if (on == (now != ExtraLink.OFF)) return;
        WorldSettings.beforeShared();
        String key = level.dimension().identifier().toString();
        if (!on) extraFog.put(key, now);
        Integer kept = on ? extraFog.remove(key) : null;
        int next = !on ? ExtraLink.OFF
                : kept == null || kept < 0 ? ExtraLink.VANILLA : Math.min(kept, ExtraLink.maxDistance());
        if (!ExtraLink.setDistance(next)) {
            setFog(on, ownFogScale, true);
            return;
        }
        linkedDirty = true;
        flush(true);
        WorldSettings.save();   // Remember the original distance even if the game closes while the fog is off
        WorldSettings.afterShared();
    }

    /** immediate = false delays saving, for example while a slider moves */
    public static void setFog(boolean on, float scale, boolean immediate) {
        scale = Mth.clamp(scale, FOG_MIN, FOG_MAX);
        lastScale = scale;
        if (linkActive()) {
            int distance;
            if (!on) {
                distance = ExtraLink.OFF;
            } else if (Math.abs(scale - 1f) < 0.001f) {
                distance = ExtraLink.VANILLA;
            } else {
                distance = Mth.clamp(Math.round(renderDistance() * scale), 1, ExtraLink.maxDistance());
            }
            WorldSettings.beforeShared();
            if (ExtraLink.setDistance(distance)) {
                linkedDirty = true;
                if (immediate) flush(true);
                WorldSettings.afterShared();
                return;
            }
        }
        ownFogOn = on;
        ownFogScale = scale;
        if (immediate) WorldSettings.save();
        else WorldSettings.markDirty();
    }

    /** Can be called every frame. Saves the settings of Sodium Extra if the last save was a while ago */
    public static void flush(boolean force) {
        if (!linkedDirty) return;
        long now = System.currentTimeMillis();
        if (!force && now - linkedWrite < FLUSH_INTERVAL_MS) return;
        linkedDirty = false;
        linkedWrite = now;
        ExtraLink.write();
    }

    private static int renderDistance() {
        return Math.max(2, Minecraft.getInstance().options.getEffectiveRenderDistance());
    }

    // ================= Linked mods =================

    /** The fog distance of Sodium Extra (atmospheric.distanceChunks), by reflection */
    private static final class ExtraLink {
        static final int OFF = -1;
        static final int VANILLA = 0;

        private static boolean tried;
        private static boolean ok;
        private static Method atmospheric;    // FogDistanceHelper.getAtmosphericSettings(ClientLevel)
        private static Method maxDistance;    // FogDistanceHelper.getMaxFogDistance()
        private static Method options;        // SodiumExtraClientMod.options()
        private static Method writeChanges;   // SodiumExtraGameOptions.writeChanges()
        private static Field distanceChunks;  // AtmosphericFogSettings.distanceChunks

        static boolean available() {
            if (!tried) {
                tried = true;
                if (LinkedMods.SODIUM_EXTRA) init();
            }
            return ok;
        }

        private static void init() {
            try {
                Class<?> helper = Class.forName("me.flashyreese.mods.sodiumextra.client.fog.FogDistanceHelper");
                Class<?> mod = Class.forName("me.flashyreese.mods.sodiumextra.client.SodiumExtraClientMod");
                Class<?> gameOptions = Class.forName("me.flashyreese.mods.sodiumextra.client.config.SodiumExtraGameOptions");
                Class<?> fogSettings = Class.forName("me.flashyreese.mods.sodiumextra.client.config.SodiumExtraGameOptions$AtmosphericFogSettings");
                atmospheric = helper.getMethod("getAtmosphericSettings", ClientLevel.class);
                maxDistance = helper.getMethod("getMaxFogDistance");
                options = mod.getMethod("options");
                writeChanges = gameOptions.getMethod("writeChanges");
                distanceChunks = fogSettings.getField("distanceChunks");
                ok = true;
            } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
                ok = false;
                Cinema.LOGGER.warn("[Cinema] could not link with Sodium Extra (fog falls back to Cinema's own setting)", e);
            }
        }

        private static void fail(Throwable e) {
            ok = false;
            Cinema.LOGGER.warn("[Cinema] lost the link with Sodium Extra (fog falls back to Cinema's own setting)", e);
        }

        /** For the current dimension. Null if it cannot be read */
        static Integer distance() {
            ClientLevel level = Minecraft.getInstance().level;
            if (level == null) return null;
            try {
                return distanceChunks.getInt(atmospheric.invoke(null, level));
            } catch (ReflectiveOperationException | RuntimeException e) {
                fail(e);
                return null;
            }
        }

        static boolean setDistance(int value) {
            ClientLevel level = Minecraft.getInstance().level;
            if (level == null) return false;
            try {
                distanceChunks.setInt(atmospheric.invoke(null, level), value);
                return true;
            } catch (ReflectiveOperationException | RuntimeException e) {
                fail(e);
                return false;
            }
        }

        static int maxDistance() {
            try {
                return Math.max(1, (Integer) maxDistance.invoke(null));
            } catch (ReflectiveOperationException | RuntimeException e) {
                return 32;
            }
        }

        static void write() {
            try {
                writeChanges.invoke(options.invoke(null));
            } catch (ReflectiveOperationException | RuntimeException e) {
                fail(e);
            }
        }
    }
}
