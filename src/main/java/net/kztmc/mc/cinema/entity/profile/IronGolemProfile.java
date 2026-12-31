package net.kztmc.mc.cinema.entity.profile;

import java.util.Map;
import net.kztmc.mc.cinema.entity.EntityProfile;
import net.kztmc.mc.cinema.entity.EntityReflect;
import net.minecraft.world.entity.Entity;

/** The attack counts down from 10 to 0 */
public final class IronGolemProfile extends EntityProfile {
    private static final int ATTACK_TICKS = 10;
    private static final int OFFER_FLOWER_TICKS = 400;

    public IronGolemProfile() {
        super("minecraft:iron_golem");
        toggle("attack", "cinema.entity.iron_golem.attack.label", false);
        toggle("flower", "cinema.entity.iron_golem.flower.label",false);
    }

    @Override
    public void applyAnim(Entity e, float time, Map<String, Integer> options) {
        int n = (int) Math.floor(time);
        boolean attack = options.getOrDefault("attack", 0) == 1;
        boolean flower = options.getOrDefault("flower", 0) == 1;
        // Rendering uses "remaining - partialTick", so 10 - n gives 10 - time
        EntityReflect.setInt(e, "attackAnimationTick", attack ? Math.max(0, ATTACK_TICKS - n) : 0);
        EntityReflect.setInt(e, "offerFlowerTick", flower ? OFFER_FLOWER_TICKS : 0);
    }
}