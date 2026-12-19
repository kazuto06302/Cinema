package net.kztmc.mc.cinema.mixin.world;

import net.minecraft.client.particle.Particle;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** パーティクルの「前回の位置」と「経過tick」を書き換える(置き直したとき、補間で滑らないように / 経過で大きさが決まる種類のため) */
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
