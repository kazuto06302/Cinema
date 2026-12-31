package net.kztmc.mc.cinema.npc;

import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.lighting.LevelLightEngine;

/**
 * Light from glowing block NPCs. No block is placed. The client light engine is only told that the position emits light
 * (BlockLightEngineMixin).
 * Render thread only.
 */
public final class BlockLights {
    private BlockLights() {}

    private record Source(BlockPos pos, int level) {}

    private static final Map<UUID, Source> SOURCES = new HashMap<>();
    private static final Map<Long, Integer> EMISSIONS = new HashMap<>();   // Where several overlap, the brightest wins
    private static final int REFRESH_INTERVAL = 5;   // In ticks

    private static boolean stale;
    private static int cooldown;

    public static int emissionAt(long pos) {
        if (EMISSIONS.isEmpty()) return 0;
        Integer v = EMISSIONS.get(pos);
        return v == null ? 0 : v;
    }

    /** Emission 0 removes the light. Does nothing if nothing changed */
    static void set(UUID id, ClientLevel level, BlockPos pos, int emission) {
        Source next = emission > 0 ? new Source(pos.immutable(), emission) : null;
        Source old = next == null ? SOURCES.remove(id) : SOURCES.put(id, next);
        if (Objects.equals(old, next)) return;
        rebuild();
        LevelLightEngine engine = level.getLightEngine();
        if (old != null) engine.checkBlock(old.pos());
        if (next != null) engine.checkBlock(next.pos());
    }

    static void remove(UUID id) {
        ClientLevel level = Minecraft.getInstance().level;
        if (level != null) set(id, level, BlockPos.ZERO, 0);
        else if (SOURCES.remove(id) != null) rebuild();
    }

    /** Nothing to recompute, since the light of the old level is discarded */
    static void reset() {
        SOURCES.clear();
        EMISSIONS.clear();
        stale = false;
    }

    /** The server overwrote the light of a chunk */
    public static void onLightData(int chunkX, int chunkZ) {
        for (Source s : SOURCES.values()) {
            if (Math.abs((s.pos().getX() >> 4) - chunkX) <= 1 && Math.abs((s.pos().getZ() >> 4) - chunkZ) <= 1) {
                stale = true;
                return;
            }
        }
    }

    public static void tick(Minecraft mc) {
        if (cooldown > 0) cooldown--;
        if (!stale || cooldown > 0 || mc.level == null) return;
        stale = false;
        cooldown = REFRESH_INTERVAL;

        // Light would not spread into the overwritten area again, so settle it, remove the source and add it back
        LevelLightEngine engine = mc.level.getLightEngine();
        recheck(engine);
        EMISSIONS.clear();
        recheck(engine);
        rebuild();
        recheck(engine);
    }

    private static void recheck(LevelLightEngine engine) {
        for (Source s : SOURCES.values()) engine.checkBlock(s.pos());
        engine.runLightUpdates();
    }

    private static void rebuild() {
        EMISSIONS.clear();
        for (Source s : SOURCES.values()) EMISSIONS.merge(s.pos().asLong(), s.level(), Math::max);
    }
}
