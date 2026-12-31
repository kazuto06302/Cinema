package net.kztmc.mc.cinema.mixin.world;

import net.kztmc.mc.cinema.ui.panel.world.BiomeOverride;
import net.minecraft.world.attribute.EnvironmentAttributeMap;
import net.minecraft.world.level.biome.Biome;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Borrows the colors, sky, fog and particles of the selected biome. Weather and terrain stay the same.
 * Does nothing for the selected biome itself, to avoid endless recursion.
 * require = 0: the game must still start if another mod replaced these methods.
 */
@Mixin(Biome.class)
public abstract class BiomeOverrideMixin {
    @Inject(method = "getGrassColor", at = @At("HEAD"), cancellable = true, require = 0)
    private void cinema$grass(double x, double z, CallbackInfoReturnable<Integer> cir) {
        Biome o = BiomeOverride.current();
        if (o != null && o != (Object) this) cir.setReturnValue(o.getGrassColor(x, z));
    }

    @Inject(method = "getFoliageColor", at = @At("HEAD"), cancellable = true, require = 0)
    private void cinema$foliage(CallbackInfoReturnable<Integer> cir) {
        Biome o = BiomeOverride.current();
        if (o != null && o != (Object) this) cir.setReturnValue(o.getFoliageColor());
    }

    @Inject(method = "getDryFoliageColor", at = @At("HEAD"), cancellable = true, require = 0)
    private void cinema$dryFoliage(CallbackInfoReturnable<Integer> cir) {
        Biome o = BiomeOverride.current();
        if (o != null && o != (Object) this) cir.setReturnValue(o.getDryFoliageColor());
    }

    @Inject(method = "getWaterColor", at = @At("HEAD"), cancellable = true, require = 0)
    private void cinema$water(CallbackInfoReturnable<Integer> cir) {
        Biome o = BiomeOverride.current();
        if (o != null && o != (Object) this) cir.setReturnValue(o.getWaterColor());
    }

    @Inject(method = "getAttributes", at = @At("HEAD"), cancellable = true, require = 0)
    private void cinema$attributes(CallbackInfoReturnable<EnvironmentAttributeMap> cir) {
        if (!BiomeOverride.onClientThread()) return;   // Leave the server alone, for example its mob spawning
        Biome o = BiomeOverride.current();
        if (o != null && o != (Object) this) cir.setReturnValue(o.getAttributes());
    }
}
