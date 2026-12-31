package net.kztmc.mc.cinema.entity.profile;

import java.util.Map;
import net.minecraft.world.entity.Entity;

/** Always swimming. Rendering checks for movement, so it gets a tiny velocity, which does nothing since NPCs are not ticked */
public final class DolphinProfile extends WaterProfile {
    public DolphinProfile() {
        super(true, false, "minecraft:dolphin");
    }

    @Override
    protected void applyExtra(Entity e, float time, Map<String, Integer> options) {
        e.setDeltaMovement(0.02, 0.0, 0.0);
    }
}