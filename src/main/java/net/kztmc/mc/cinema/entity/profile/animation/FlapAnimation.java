package net.kztmc.mc.cinema.entity.profile.animation;

import net.kztmc.mc.cinema.entity.EntityReflect;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;

/**
 * Wings of chickens and parrots. Repeats the airborne part of aiStep, with step n as "old" and the next one as "current".
 * Rendering uses (sin(flap) + 1) * flapSpeed as the angle.
 */
public final class FlapAnimation {
    private FlapAnimation() {}

    private static final class State {
        float flap;
        float flapSpeed;
        float flapping = 1.0f;

        void step() {
            flapSpeed = Mth.clamp(flapSpeed + 4.0f * 0.3f, 0.0f, 1.0f);
            if (flapping < 1.0f) flapping = 1.0f;                        // Reset to 1.0 on every tick in the air
            flapping *= 0.9f;
            flap += flapping * 2.0f;                                     // About 1.8 rad per tick
        }
    }

    public static void apply(Entity e, float time) {
        int n = (int) Math.floor(time);
        State s = new State();
        for (int i = 0; i < Math.min(n, 400); i++) s.step();

        float oFlap = s.flap;
        float oFlapSpeed = s.flapSpeed;
        s.step();

        EntityReflect.setFloat(e, "oFlap", oFlap);
        EntityReflect.setFloat(e, "oFlapSpeed", oFlapSpeed);
        EntityReflect.setFloat(e, "flap", s.flap);
        EntityReflect.setFloat(e, "flapSpeed", s.flapSpeed);
    }
}