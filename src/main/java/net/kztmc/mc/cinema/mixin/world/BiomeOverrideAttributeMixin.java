package net.kztmc.mc.cinema.mixin.world;

import net.kztmc.mc.cinema.ui.panel.world.BiomeOverride;
import net.minecraft.world.attribute.EnvironmentAttribute;
import net.minecraft.world.attribute.EnvironmentAttributeSystem;
import net.minecraft.world.attribute.SpatialAttributeInterpolator;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * For End and Nether biomes, returns values that come from the dimension, such as the black End sky or the close Nether fog.
 * require = 0: the game must still start if another mod replaced these methods.
 */
@Mixin(EnvironmentAttributeSystem.class)
public abstract class BiomeOverrideAttributeMixin {
    @Inject(method = "getValue(Lnet/minecraft/world/attribute/EnvironmentAttribute;Lnet/minecraft/world/phys/Vec3;Lnet/minecraft/world/attribute/SpatialAttributeInterpolator;)Ljava/lang/Object;",
            at = @At("HEAD"), cancellable = true, require = 0)
    private void cinema$value(EnvironmentAttribute<?> attribute, Vec3 pos, SpatialAttributeInterpolator interpolator,
                              CallbackInfoReturnable<Object> cir) {
        if (!BiomeOverride.onClientThread()) return;   // Leave the server alone
        if (BiomeOverride.keepsOriginal(attribute)) {   // Sounds stay those of the real biome
            if (BiomeOverride.isSuspended() || BiomeOverride.current() == null) return;   // Not overridden, or already in the nested call
            BiomeOverride.setSuspended(true);
            try {
                cir.setReturnValue(((EnvironmentAttributeSystem) (Object) this).getValue(attribute, pos, interpolator));
            } finally {
                BiomeOverride.setSuspended(false);
            }
            return;
        }
        Object v = BiomeOverride.dimensionValue(attribute);
        if (v != null) cir.setReturnValue(v);
    }

    @Inject(method = "getDimensionValue(Lnet/minecraft/world/attribute/EnvironmentAttribute;)Ljava/lang/Object;",
            at = @At("HEAD"), cancellable = true, require = 0)
    private void cinema$dimensionValue(EnvironmentAttribute<?> attribute, CallbackInfoReturnable<Object> cir) {
        if (!BiomeOverride.onClientThread()) return;
        Object v = BiomeOverride.dimensionValue(attribute);
        if (v != null) cir.setReturnValue(v);
    }
}
