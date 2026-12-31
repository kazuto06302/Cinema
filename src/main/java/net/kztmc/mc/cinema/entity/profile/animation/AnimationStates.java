package net.kztmc.mc.cinema.entity.profile.animation;

import net.kztmc.mc.cinema.entity.EntityReflect;
import net.minecraft.world.entity.AnimationState;

/**
 * Controls AnimationState. Rendering uses (ageInTicks - startTick) * 50 ms.
 * The start tick is an integer, so it stays at 0 and ageInTicks is changed instead (AnimationModeProfile#adjustRenderState).
 */
public final class AnimationStates {
    private AnimationStates() {}

    /** Plays the AnimationState in this field from start tick 0 */
    public static void play(Object owner, String field) {
        if (EntityReflect.getObject(owner, field) instanceof AnimationState state) {
            state.start(0);
        }
    }

    public static void stop(Object owner, String field) {
        if (EntityReflect.getObject(owner, field) instanceof AnimationState state) {
            state.stop();
        }
    }
}