package net.kztmc.mc.cinema.entity.profile;

import net.kztmc.mc.cinema.entity.EntityProfile;
import net.kztmc.mc.cinema.entity.profile.animation.FlapAnimation;
import net.minecraft.world.entity.Entity;

public final class ParrotProfile extends EntityProfile {
    public ParrotProfile() {
        super("minecraft:parrot");
        defaultAnim(1);
    }

    @Override
    public void applyAnim(Entity e, float time) {
        FlapAnimation.apply(e, time);
    }
}