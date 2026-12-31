package net.kztmc.mc.cinema.entity.profile;

import net.kztmc.mc.cinema.entity.EntityProfile;
import net.kztmc.mc.cinema.entity.EntityReflect;
import net.minecraft.world.entity.Entity;

/** The smaller lifeTicks is, the wider the jaws. They retract at tick 20 */
public final class EvokerFangsProfile extends EntityProfile {
    /** Initial lifeTicks in vanilla */
    private static final int LIFE_START = 22;

    public EvokerFangsProfile() {
        super("minecraft:evoker_fangs");
        defaultAnim(9);   // Looks open here
    }

    @Override
    public void prepare(Entity e) {
        e.setSilent(true);
        e.handleEntityEvent((byte) 4);
    }

    /** Rendering uses 1 - (lifeTicks - 2 - partialTick) / 20, so 22 - n gives a progress of time / 20 */
    @Override
    public void applyAnim(Entity e, float time) {
        int n = (int) Math.floor(time);
        EntityReflect.setInt(e, "lifeTicks", Math.max(1, LIFE_START - n));
    }
}