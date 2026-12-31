package net.kztmc.mc.cinema.entity.profile;

import java.util.List;
import java.util.Map;
import net.kztmc.mc.cinema.entity.EntityProfile;
import net.kztmc.mc.cinema.entity.EntityReflect;
import net.minecraft.world.entity.Entity;

/**
 * The motion follows its own time field, which vanilla starts at random and NPCs never tick.
 * Set it to the animation time, otherwise it would jump back on every tick.
 */
public final class EndCrystalProfile extends EntityProfile {
    public EndCrystalProfile() {
        super("minecraft:end_crystal");
        toggle("bottom", "cinema.entity.end_crystal.bottom.label", true);
    }

    @Override
    public void applyAnim(Entity e, float time, Map<String, Integer> options) {
        EntityReflect.setInt(e, "time", (int) Math.floor(time));
        EntityReflect.invokeFirst(e, List.of("setShowBottom"), options.getOrDefault("bottom", 1) == 1);
    }
}