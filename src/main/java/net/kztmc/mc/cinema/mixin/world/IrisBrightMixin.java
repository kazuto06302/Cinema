package net.kztmc.mc.cinema.mixin.world;

import net.kztmc.mc.cinema.ui.panel.world.ClientOverrides;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Most shader packs calculate the light themselves and ignore the lightmap (LightmapBrightMixin), but add light for the night
 * vision effect. So above 100% they are told that the effect is active, and up to 100% they get the brightness setting.
 */
@Pseudo
@Mixin(targets = "net.irisshaders.iris.uniforms.CommonUniforms", remap = false)
public abstract class IrisBrightMixin {
    /** Above the usual maximum of 1, because Complementary only reaches full light at 2 */
    @Unique private static final float cinema$FULL = 2f;

    @Inject(method = "getNightVision", at = @At("RETURN"), cancellable = true, require = 0, remap = false)
    private static void cinema$nightVision(CallbackInfoReturnable<Float> cir) {
        float light = ClientOverrides.brightLight() * cinema$FULL;
        if (light > cir.getReturnValue()) cir.setReturnValue(light);
    }

    /** screenBrightness. Does nothing if another version of Iris numbers its lambdas differently */
    @Inject(method = "lambda$generalCommonUniforms$1()D", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/Options;gamma()Lnet/minecraft/client/OptionInstance;"),
            cancellable = true, require = 0, remap = false)
    private static void cinema$screenBrightness(CallbackInfoReturnable<Double> cir) {
        // Not above 1, because some packs then switch to full night vision at once
        if (ClientOverrides.bright >= 0f) cir.setReturnValue((double) Math.min(1f, ClientOverrides.bright));
    }
}
