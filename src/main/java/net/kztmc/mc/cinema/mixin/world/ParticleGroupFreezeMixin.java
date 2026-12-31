package net.kztmc.mc.cinema.mixin.world;

import net.kztmc.mc.cinema.npc.ParticleNpc;
import net.kztmc.mc.cinema.ui.panel.world.TextureAnimations;
import net.minecraft.client.particle.Particle;
import net.minecraft.client.particle.ParticleGroup;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Particles of NPCs, and all particles while frozen, do not tick, so they neither move nor expire */
@Mixin(ParticleGroup.class)
public abstract class ParticleGroupFreezeMixin {
    @Inject(method = "tickParticle", at = @At("HEAD"), cancellable = true, require = 0)
    private void cinema$keepStill(Particle particle, CallbackInfo ci) {
        if (ParticleNpc.isFrozen(particle) || TextureAnimations.isFixed()) ci.cancel();
    }
}
