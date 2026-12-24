package net.kztmc.mc.cinema.mixin.world;

import net.minecraft.client.particle.SingleQuadParticle;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** パーティクルの透明度(alpha)を書き換える(NPCの透明度) */
@Mixin(SingleQuadParticle.class)
public interface SingleQuadParticleAccessor {
    @Accessor("alpha")
    void cinema$setAlpha(float value);
}
