package net.kztmc.mc.cinema.entity.profile;

import java.util.List;
import java.util.Map;
import net.kztmc.mc.cinema.entity.EntityProfile;
import net.kztmc.mc.cinema.entity.EntityReflect;
import net.minecraft.world.entity.Entity;

/** Blue is the dangerous skull */
public final class WitherSkullProfile extends EntityProfile {
    public WitherSkullProfile() {
        super("minecraft:wither_skull");
        toggle("blue", "cinema.entity.wither_skull.blue.label", false);
    }

    @Override
    public void applyAnim(Entity e, float time, Map<String, Integer> options) {
        EntityReflect.invokeFirst(e, List.of("setDangerous"), options.getOrDefault("blue", 0) == 1);
    }
}