package net.kztmc.mc.cinema.entity.profile;

import java.util.List;
import java.util.Map;
import net.kztmc.mc.cinema.entity.EntityReflect;
import net.minecraft.world.entity.Entity;

public final class PufferfishProfile extends WaterProfile {
    public PufferfishProfile() {
        super(true, false, "minecraft:pufferfish");
        dropdownChoice("puff", "cinema.entity.pufferfish.puff.label", 2, "cinema.entity.pufferfish.puff.value_0", "cinema.entity.pufferfish.puff.value_1", "cinema.entity.pufferfish.puff.value_2");
    }

    @Override
    protected void applyExtra(Entity e, float time, Map<String, Integer> options) {
        EntityReflect.invokeFirst(e, List.of("setPuffState"), options.getOrDefault("puff", 2));
    }
}