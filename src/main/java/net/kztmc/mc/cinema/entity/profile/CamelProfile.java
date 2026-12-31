package net.kztmc.mc.cinema.entity.profile;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Pose;

public final class CamelProfile extends AnimationModeProfile {
    public CamelProfile() {
        super("state", "cinema.entity.camel.state.label",
                new String[] {"cinema.entity.camel.state.value_0", "cinema.entity.camel.state.value_1", "cinema.entity.camel.state.value_2", "cinema.entity.camel.state.value_3", "cinema.entity.camel.state.value_4"},
                new String[] {"idleAnimationState", "sitAnimationState", "sitPoseAnimationState",
                        "sitUpAnimationState", "dashAnimationState"},
                // Lengths in seconds, estimated by eye. 0 = loop
                new float[] {0f, 2.0f, 0f, 2.6f, 0.625f},
                "minecraft:camel", "minecraft:camel_husk");
        walkKeyframe(1.5f, 2.0f);   // Estimated
    }

    @Override
    protected void onMode(Entity e, int mode, float time) {
        // Sitting also changes the body height
        e.setPose(mode == 1 || mode == 2 ? Pose.SITTING : Pose.STANDING);
    }
}