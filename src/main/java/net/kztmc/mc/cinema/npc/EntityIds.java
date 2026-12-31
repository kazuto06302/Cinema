package net.kztmc.mc.cinema.npc;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.boss.enderdragon.EnderDragon;

/** Hands out entity ids. Parts of an ender dragon get consecutive ones. */
public final class EntityIds {
    private EntityIds() {}

    public static Entity[] subEntities(Entity e) {
        if (e instanceof EnderDragon dragon) {
            Entity[] parts = dragon.getSubEntities();
            return parts != null ? parts : new Entity[0];
        }
        return new Entity[0];
    }

    /** Returns the next free id */
    public static int assign(Entity e, int firstId) {
        e.setId(firstId);
        int next = firstId + 1;
        for (Entity part : subEntities(e)) {
            part.setId(next++);
        }
        return next;
    }
}