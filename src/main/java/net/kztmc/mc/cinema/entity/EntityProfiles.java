package net.kztmc.mc.cinema.entity;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import net.kztmc.mc.cinema.entity.profile.BoatProfile;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.Entity;

/**
 * Looks up profiles by entity id.
 * Behavior comes from ProfileCatalog, and flags such as walking or the equipment slots from entities.csv (EntityTable).
 */
public final class EntityProfiles {
    private EntityProfiles() {}

    // Static initializers run in order, so whatever the static block below uses must be declared first
    private static final Map<String, EntityProfile> BY_ID = new ConcurrentHashMap<>();
    private static final EntityProfile DEFAULT = EntityProfile.of();
    private static final EntityProfile BOAT = new BoatProfile();

    static {
        ProfileCatalog.registerAll();
        EntityTable.applyAll();
    }

    public static void register(EntityProfile profile) {
        for (String id : profile.ids()) BY_ID.put(id, profile);
    }

    public static EntityProfile of(String id) {
        EntityProfile p = BY_ID.get(id);
        if (p != null) return p;
        if (id.endsWith("_boat") || id.endsWith("_raft")) {   // Also matches the ones with a chest
            BY_ID.put(id, BOAT);
            return BOAT;
        }
        return DEFAULT;
    }

    public static EntityProfile of(Entity e) {
        return of(BuiltInRegistries.ENTITY_TYPE.getKey(e.getType()).toString());
    }

    /** Creates and registers a profile if there is none, for settings added later */
    public static EntityProfile ensure(String id) {
        EntityProfile p = of(id);
        if (p == DEFAULT) {
            p = EntityProfile.of(id);
            register(p);
        }
        return p;
    }
}