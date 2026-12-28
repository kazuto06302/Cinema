package net.kztmc.mc.cinema.mixin.world;

import net.kztmc.mc.cinema.compat.IrisPreview;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** プレビューの影を間引く回は、Iris に影を描かせない(前に描いたものを使う。IrisPreview)。 */
@Pseudo
@Mixin(targets = "net.irisshaders.iris.shadows.ShadowRenderer", remap = false)
public abstract class IrisShadowDrawMixin {
    @Inject(method = "renderShadows", at = @At("HEAD"), cancellable = true, require = 0, remap = false)
    private void cinema$reuseShadows(CallbackInfo ci) {
        if (IrisPreview.skipShadows()) ci.cancel();
    }
}
