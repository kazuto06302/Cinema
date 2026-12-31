package net.kztmc.mc.cinema.entity.profile;

import java.util.List;
import net.kztmc.mc.cinema.entity.EntityReflect;
import net.minecraft.world.entity.Entity;

public final class BatProfile extends AnimationModeProfile {
    public BatProfile() {
        super("state", "cinema.entity.bat.state.label", new String[] {"cinema.entity.bat.state.value_0", "cinema.entity.bat.state.value_1"},
                new String[] {"flyAnimationState", "restAnimationState"}, "minecraft:bat");
    }

    @Override
    protected void onMode(Entity e, int mode, float time) {
        // Hanging upside down also needs the flag
        EntityReflect.invokeFirst(e, List.of("setResting"), mode == 1);
    }
}