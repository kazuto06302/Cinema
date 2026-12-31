package net.kztmc.mc.cinema.npc;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.world.entity.Entity;

/**
 * NPCs that are frozen for ticking and drawn with a fixed partial tick, which the mixins look up.
 * NPCs are always frozen, and their time comes from NpcStyle.animTick. The partial tick is its fractional part.
 * Hitbox parts, such as those of the ender dragon, are registered along with them.
 */
public final class SceneFreeze {
    private SceneFreeze() {}

    // isEntityFrozen can be called on the thread of the integrated server
    private static final Map<Entity, Float> NPC_ENTITIES = new ConcurrentHashMap<>();
    private static final Map<Entity, Map<String, Integer>> OPTIONS = new ConcurrentHashMap<>();

    /** Call it after the id was assigned */
    public static void register(Entity e) {
        NPC_ENTITIES.putIfAbsent(e, 0.0f);
        for (Entity part : EntityIds.subEntities(e)) NPC_ENTITIES.putIfAbsent(part, 0.0f);
    }

    public static void unregister(Entity e) {
        NPC_ENTITIES.remove(e);
        OPTIONS.remove(e);
        for (Entity part : EntityIds.subEntities(e)) NPC_ENTITIES.remove(part);
    }

    public static void clearRegistry() {
        NPC_ENTITIES.clear();
        OPTIONS.clear();
    }

    public static void reset() {
        clearRegistry();
    }

    /** Ignores entities that are not registered, such as those for icons */
    public static void setPartialTick(Entity e, float partialTick) {
        NPC_ENTITIES.computeIfPresent(e, (k, v) -> partialTick);
    }

    /** Ignores entities that are not registered */
    public static void setOptions(Entity e, Map<String, Integer> options) {
        if (NPC_ENTITIES.containsKey(e)) {
            OPTIONS.put(e, options == null ? Map.of() : options);
        }
    }

    public static float partialTickOf(Entity e) {
        Float p = NPC_ENTITIES.get(e);
        return p == null ? 0.0f : p;
    }

    public static Map<String, Integer> optionsOf(Entity e) {
        return OPTIONS.getOrDefault(e, Map.of());
    }

    public static boolean isFrozenNpc(Entity e) {
        return NPC_ENTITIES.containsKey(e);
    }
}