package net.kztmc.mc.cinema.mixin.world;

import net.minecraft.client.particle.Particle;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** パーティクルの「前回の位置」を書き換える(置き直したとき、補間で滑らないように) */
@Mixin(Particle.class)
public interface ParticleAccessor {
    @Accessor("xo")
    void cinema$setXo(double value);

    @Accessor("yo")
    void cinema$setYo(double value);

    @Accessor("zo")
    void cinema$setZo(double value);
}
