package net.kztmc.mc.cinema.entity.profile;

import net.kztmc.mc.cinema.entity.EntityProfile;
import net.kztmc.mc.cinema.entity.profile.animation.FlapAnimation;
import net.minecraft.world.entity.Entity;

/** The wings use flap and flapSpeed, not tickCount */
public final class ChickenProfile extends EntityProfile {
    public ChickenProfile() {
        super("minecraft:chicken");
        defaultAnim(1);   // Wings fully open
    }

    @Override
    public void applyAnim(Entity e, float time) {
        FlapAnimation.apply(e, time);
    }
}