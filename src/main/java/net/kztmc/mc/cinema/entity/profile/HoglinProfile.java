package net.kztmc.mc.cinema.entity.profile;

import java.util.Map;
import net.kztmc.mc.cinema.entity.EntityProfile;
import net.kztmc.mc.cinema.entity.EntityReflect;
import net.minecraft.world.entity.Entity;

/** The headbutt always follows the time and repeats every 10 ticks */
public final class HoglinProfile extends EntityProfile {
    private static final int ATTACK_TICKS = 10;

    public HoglinProfile() {
        super("minecraft:hoglin", "minecraft:zoglin");
    }

    @Override
    public void applyAnim(Entity e, float time, Map<String, Integer> options) {
        int n = (int) Math.floor(time);
        EntityReflect.setInt(e, "attackAnimationRemainingTicks", ATTACK_TICKS - (n % ATTACK_TICKS));
    }
}