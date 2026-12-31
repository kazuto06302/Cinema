package net.kztmc.mc.cinema.entity.profile;

import java.util.Map;
import net.kztmc.mc.cinema.entity.EntityProfile;
import net.kztmc.mc.cinema.entity.EntityReflect;
import net.kztmc.mc.cinema.entity.profile.animation.AnimationStates;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;

/**
 * Rolling up is SCARED plus an animation. When unrolling, the body stays hidden for the first 5 ticks. Peeking is SCARED plus
 * another animation.
 */
public final class ArmadilloProfile extends EntityProfile {
    private static final String[] STATES = {"IDLE", "SCARED", "UNROLLING", "SCARED"};
    private static final String[] ANIMS = {null, "rollUpAnimationState", "rollOutAnimationState", "peekAnimationState"};

    public ArmadilloProfile() {
        super("minecraft:armadillo");
        choice("state", "cinema.entity.armadillo.state.label", 0, "cinema.entity.armadillo.state.value_0", "cinema.entity.armadillo.state.value_1", "cinema.entity.armadillo.state.value_2", "cinema.entity.armadillo.state.value_3");
    }

    @Override
    public void applyAnim(Entity e, float time, Map<String, Integer> options) {
        int mode = Mth.clamp(options.getOrDefault("state", 0), 0, STATES.length - 1);
        int n = (int) Math.floor(time);

        EntityReflect.invokeWithEnumArg(e, "switchToState", STATES[mode]);
        EntityReflect.setLongQuiet(e, "inStateTicks", mode == 2 ? n : 100);

        for (int i = 1; i < ANIMS.length; i++) {
            if (i == mode) {
                AnimationStates.play(e, ANIMS[i]);
            } else {
                AnimationStates.stop(e, ANIMS[i]);
            }
        }
    }
}