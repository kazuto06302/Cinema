package net.kztmc.mc.cinema.entity.profile;

import java.util.Map;
import net.kztmc.mc.cinema.entity.EntityReflect;
import net.minecraft.world.entity.Entity;

public final class WardenProfile extends AnimationModeProfile {
    public WardenProfile() {
        super("state", "cinema.entity.warden.state.label",
                new String[] {"cinema.entity.warden.state.value_0", "cinema.entity.warden.state.value_1", "cinema.entity.warden.state.value_2", "cinema.entity.warden.state.value_3", "cinema.entity.warden.state.value_4", "cinema.entity.warden.state.value_5", "cinema.entity.warden.state.value_6"},
                new String[] {null, "roarAnimationState", "sniffAnimationState", "emergeAnimationState",
                        "diggingAnimationState", "attackAnimationState", "sonicBoomAnimationState"},
                // Lengths in seconds, estimated by eye
                new float[] {0f, 4.2f, 4.16f, 6.68f, 5.0f, 0.33f, 3.0f},
                "minecraft:warden");
        option("tendril", "cinema.entity.warden.tendril.label", 0, 10, 0);
    }

    @Override
    public void applyAnim(Entity e, float time, Map<String, Integer> options) {
        super.applyAnim(e, time, options);
        int t = options.getOrDefault("tendril", 0);
        EntityReflect.setInt(e, "tendrilAnimationO", t);
        EntityReflect.setInt(e, "tendrilAnimation", t);
    }
}