package net.kztmc.mc.cinema.mixin.world;

import net.kztmc.mc.cinema.npc.ParticleNpc;
import net.kztmc.mc.cinema.ui.panel.world.TextureAnimations;
import net.minecraft.client.particle.Particle;
import net.minecraft.client.particle.ParticleEngine;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Stops particles while the textures are frozen */
@Mixin(ParticleEngine.class)
public abstract class ParticleEngineFreezeMixin {
    /** Whether to block new particles while frozen, keeping what was there at that moment */
    private static final boolean BLOCK_NEW = true;

    // tick itself keeps running, because it moves new particles into the render list. ParticleGroupFreezeMixin stops each
    // particle

    /** Keeps particles spawned while frozen from piling up */
    @Inject(method = "add(Lnet/minecraft/client/particle/Particle;)V", at = @At("HEAD"), cancellable = true, require = 0)
    private void cinema$blockNew(Particle particle, CallbackInfo ci) {
        if (BLOCK_NEW && TextureAnimations.isFixed() && !ParticleNpc.spawning()) ci.cancel();
    }

    /** Everything was cleared, for example by F3+T, so forget the particles of the NPCs too. They are spawned again on the next tick */
    @Inject(method = "clearParticles", at = @At("TAIL"), require = 0)
    private void cinema$forgetNpcParticles(CallbackInfo ci) {
        ParticleNpc.reset();
    }

    /** Without a fixed partial tick, particles would swing back and forth within one tick */
    @ModifyVariable(method = "extract", at = @At("HEAD"), argsOnly = true, require = 0)
    private float cinema$pinPartialTick(float partialTick) {
        return TextureAnimations.isFixed() ? 0.0F : partialTick;
    }
}