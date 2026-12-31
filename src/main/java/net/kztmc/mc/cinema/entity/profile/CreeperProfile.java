package net.kztmc.mc.cinema.entity.profile;

import java.util.Map;
import net.kztmc.mc.cinema.entity.EntityProfile;
import net.kztmc.mc.cinema.entity.EntityReflect;
import net.minecraft.world.entity.Entity;

/** The swelling before an explosion is swell (0 to 30), up by 1 per tick once ignited. Rendering uses swell / (maxSwell - 2) */
public final class CreeperProfile extends EntityProfile {
    /** maxSwell in vanilla, where it explodes */
    private static final int MAX_SWELL = 30;

    public CreeperProfile() {
        super("minecraft:creeper");
        toggle("charged", "cinema.entity.creeper.charged.label", false);
    }

    @Override
    public void applyAnim(Entity e, float time, Map<String, Integer> options) {
        int n = (int) Math.floor(time);
        EntityReflect.setInt(e, "oldSwell", Math.min(n, MAX_SWELL));
        EntityReflect.setInt(e, "swell", Math.min(n + 1, MAX_SWELL));
        EntityReflect.setSyncedData(e, "DATA_IS_POWERED", options.getOrDefault("charged", 0) == 1);
    }
}