package net.kztmc.mc.cinema.entity.profile;

import net.kztmc.mc.cinema.entity.EntityProfile;
import net.kztmc.mc.cinema.entity.EntityReflect;
import net.minecraft.world.entity.Entity;

import java.util.Map;

/**
 * Repeats the vanilla update for one jump, leaving the ground at tick 8 and landing at tick 22
 * squish > 0 stretches it, squish < 0 flattens it
 */
public final class SlimeProfile extends EntityProfile {
    /** The target becomes +1.0 here */
    private static final int LAUNCH_TICK = 8;

    /** The target becomes -0.5 here */
    private static final int LAND_TICK = 22;

    /** 1.0 = vanilla, which stays within about 0.3. Raise it for a stronger effect */
    private static final float AMPLITUDE = 1.0f;

    private static final class State {
        float squish;
        float target;

        /** Runs one tick, counted from 1, in the same order as vanilla */
        void step(int tick) {
            squish += (target - squish) * 0.5f;
            if (tick == LAUNCH_TICK) {
                target = 1.0f;
            } else if (tick == LAND_TICK) {
                target = -0.5f;
            }
            target *= 0.6f;             // Same as decreaseSquish
        }
    }

    public SlimeProfile() {
        super("minecraft:slime", "minecraft:magma_cube", "minecraft:sulfur_cube");
        defaultAnim(0);
        option("size", "cinema.entity.slime.size.label", 1, 8, 1);   // Vanilla uses 1, 2 and 4, but others work too
    }

    @Override
    public void applyAnim(Entity e, float time) {
        int n = (int) Math.floor(time);
        State s = new State();
        for (int i = 1; i <= Math.min(n, 400); i++) s.step(i);

        float oldSquish = s.squish;
        s.step(n + 1);

        EntityReflect.setFloat(e, "oSquish", oldSquish * AMPLITUDE);
        EntityReflect.setFloat(e, "squish", s.squish * AMPLITUDE);
        EntityReflect.setFloat(e, "targetSquish", s.target * AMPLITUDE);
    }

    @Override
    public void applyOptions(Entity e, Map<String, Integer> values) {
        Integer size = values.get("size");
        if (size != null) {
            // Slime#setSize(int, boolean) also changes the hitbox
            EntityReflect.invoke(e, "setSize", new Class<?>[] {int.class, boolean.class}, size, false);
        }
    }
}