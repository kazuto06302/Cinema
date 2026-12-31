package net.kztmc.mc.cinema.entity.profile;

import java.util.List;
import java.util.Map;
import net.kztmc.mc.cinema.entity.EntityMotion;
import net.kztmc.mc.cinema.entity.EntityProfile;
import net.kztmc.mc.cinema.entity.EntityReflect;
import net.minecraft.world.entity.Entity;

/** The tentacles follow ageInTicks, which is replaced with the walk slider */
public final class GhastProfile extends EntityProfile {
    /** The tentacles use sin(ageInTicks * 0.3), so one cycle is 2 * pi / 0.3 */
    private static final float CYCLE_TICKS = 21f;

    private final boolean hasAttack;

    public GhastProfile(String id, boolean hasAttack) {
        super(id);
        this.hasAttack = hasAttack;
        if (hasAttack) {
            toggle("attack", "cinema.entity.ghast.attack.label", false);
        }
    }

    @Override
    public void applyAnim(Entity e, float time, Map<String, Integer> options) {
        if (hasAttack) {
            EntityReflect.invokeFirst(e, List.of("setCharging"), options.getOrDefault("attack", 0) == 1);
        }
    }

    @Override
    public void adjustRenderState(Entity e, Object state, float time, Map<String, Integer> options) {
        float walk = options.getOrDefault(EntityMotion.WALK, 0) / 100f;
        EntityReflect.setFloat(state, "ageInTicks", walk * CYCLE_TICKS);
    }
}