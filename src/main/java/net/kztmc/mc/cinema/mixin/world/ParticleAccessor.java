package net.kztmc.mc.cinema.mixin.world;

import net.minecraft.client.particle.Particle;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** The previous position is changed to avoid a slide after moving, and the age for particles whose size depends on it */
@Mixin(Particle.class)
public interface ParticleAccessor {
    @Accessor("xo")
    void cinema$setXo(double value);

    @Accessor("yo")
    void cinema$setYo(double value);

    @Accessor("zo")
    void cinema$setZo(double value);

    @Accessor("age")
    void cinema$setAge(int value);
}
