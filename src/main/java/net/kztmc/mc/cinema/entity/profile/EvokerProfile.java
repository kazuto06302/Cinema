package net.kztmc.mc.cinema.entity.profile;

import java.util.Map;
import net.kztmc.mc.cinema.entity.EntityProfile;
import net.kztmc.mc.cinema.entity.EntityReflect;
import net.minecraft.world.entity.Entity;

public final class EvokerProfile extends EntityProfile {
    public EvokerProfile() {
        super("minecraft:evoker");
        toggle("cast", "cinema.entity.evoker.cast.label", false);
    }

    @Override
    public void applyAnim(Entity e, float time, Map<String, Integer> options) {
        boolean cast = options.getOrDefault("cast", 0) == 1;
        EntityReflect.invokeWithEnumArg(e, "setIsCastingSpell", cast ? "FANGS" : "NONE");
    }
}