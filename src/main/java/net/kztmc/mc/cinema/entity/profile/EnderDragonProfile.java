package net.kztmc.mc.cinema.entity.profile;

import net.kztmc.mc.cinema.entity.EntityProfile;
import net.kztmc.mc.cinema.entity.EntityReflect;
import net.kztmc.mc.cinema.npc.EntityIds;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;

import java.util.List;

/**
 * Vanilla repositions the hitbox parts on every tick, which NPCs do not get, so place them here
 * The wings follow flapTime
 */
public final class EnderDragonProfile extends EntityProfile {
    /** Per tick while hovering in vanilla */
    private static final float FLAP_PER_TICK = 0.2f;

    public EnderDragonProfile() {
        super("minecraft:ender_dragon");
        defaultAnim(0);
        noHitbox();
        noScale();
    }

    @Override
    public void applyAnim(Entity e, float time) {
        int n = (int) Math.floor(time);
        EntityReflect.setFloat(e, "oFlapTime", FLAP_PER_TICK * n);
        EntityReflect.setFloat(e, "flapTime", FLAP_PER_TICK * (n + 1));
    }

    /** Same layout as aiStep in vanilla while hovering level */
    @Override
    public void applyTransform(Entity e) {
        fillFlightHistory(e);
        Entity[] parts = EntityIds.subEntities(e);
        if (parts.length < 8) return;

        float yaw = e.getYRot() * ((float) Math.PI / 180f);
        float s = Mth.sin(yaw);
        float c = Mth.cos(yaw);

        place(e, parts[0], s * 6.5f, 0.0, -c * 6.5f);   // head
        place(e, parts[1], s * 5.5f, 0.0, -c * 5.5f);   // neck
        place(e, parts[2], s * 0.5f, 0.0, -c * 0.5f);   // body
        for (int k = 0; k < 3; k++) {                   // tail
            float d = 1.5f + (k + 1) * 2.0f;
            place(e, parts[3 + k], -s * d, 1.5, c * d);
        }
        place(e, parts[6], c * 4.5f, 2.0, s * 4.5f);    // wing 1
        place(e, parts[7], -c * 4.5f, 2.0, -s * 4.5f);  // wing 2
    }

    private static void place(Entity dragon, Entity part, double dx, double dy, double dz) {
        part.setPos(dragon.getX() + dx, dragon.getY() + dy, dragon.getZ() + dz);
        part.setOldPosAndRot();   // Hitboxes are drawn interpolated from the previous position
    }

    private static void fillFlightHistory(Entity e) {
        Object history = EntityReflect.getObject(e, "flightHistory");
        if (history == null) return;
        for (int i = 0; i < 64; i++) {   // Length of the history
            EntityReflect.invokeFirst(history, List.of("record"), e.getY(), e.getYRot());
        }
    }
}