package net.kztmc.mc.cinema.mixin.world;

import net.kztmc.mc.cinema.ui.panel.world.BiomeOverride;
import net.minecraft.world.level.dimension.DimensionType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Switches the sky type for End and Nether biomes. The Nether has no sky.
 * require = 0: the game must still start if another mod replaced the method.
 */
@Mixin(DimensionType.class)
public abstract class BiomeOverrideDimensionMixin {
    @Inject(method = "skybox", at = @At("HEAD"), cancellable = true, require = 0)
    private void cinema$skybox(CallbackInfoReturnable<DimensionType.Skybox> cir) {
        DimensionType.Skybox s = BiomeOverride.skybox();
        if (s != null) cir.setReturnValue(s);
    }
}
