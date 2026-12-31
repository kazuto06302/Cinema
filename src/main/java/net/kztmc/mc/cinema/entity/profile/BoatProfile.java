package net.kztmc.mc.cinema.entity.profile;

import java.util.Map;
import net.kztmc.mc.cinema.entity.EntityProfile;
import net.kztmc.mc.cinema.entity.EntityReflect;
import net.minecraft.world.entity.Entity;

/** Used for every id ending in _boat or _raft (EntityProfiles.of). The paddles always row, by pi/8 per tick, and there is no hitbox */
public final class BoatProfile extends EntityProfile {
    public BoatProfile() {
        super();
        noHitbox();
        noWalk();
    }

    @Override
    public void adjustRenderState(Entity e, Object state, float time, Map<String, Integer> options) {
        float phase = time * (float) Math.PI / 8f;
        EntityReflect.setFloat(state, "rowingTimeLeft", phase);
        EntityReflect.setFloat(state, "rowingTimeRight", phase);
    }
}