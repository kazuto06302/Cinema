package net.kztmc.mc.cinema.entity.profile;

import java.util.List;
import java.util.Map;
import net.kztmc.mc.cinema.entity.EntityProfile;
import net.kztmc.mc.cinema.entity.EntityReflect;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;

/** Blue is the invulnerable texture. It does not blink while more than 80 ticks remain */
public final class WitherProfile extends EntityProfile {
    private static final int INVULNERABLE_TICKS = 150;

    public WitherProfile() {
        super("minecraft:wither");
        toggle("blue", "cinema.entity.wither.blue.label", false);
        toggle("armor", "cinema.entity.wither.armor.label", false);
    }

    @Override
    public void applyAnim(Entity e, float time, Map<String, Integer> options) {
        boolean blue = options.getOrDefault("blue", 0) == 1;
        EntityReflect.invokeFirst(e, List.of("setInvulnerableTicks"), blue ? INVULNERABLE_TICKS : 0);

        if (e instanceof LivingEntity living) {
            boolean armor = options.getOrDefault("armor", 0) == 1;
            living.setHealth(armor ? living.getMaxHealth() / 2f - 1f : living.getMaxHealth());
        }
    }
}