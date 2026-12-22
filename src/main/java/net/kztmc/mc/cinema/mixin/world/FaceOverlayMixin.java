package net.kztmc.mc.cinema.mixin.world;

import net.kztmc.mc.cinema.ui.panel.world.FaceOverlay;
import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** 世界を描き終わって(Iris のパックも通って、発光の輪郭も重ねて)から、GUI を描く前に、面ごとの黒を重ねる。 */
@Mixin(GameRenderer.class)
public abstract class FaceOverlayMixin {
    @Inject(method = "render", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/LevelRenderer;blitEntityOutline()V", shift = At.Shift.AFTER))
    private void cinema$faceOverlay(CallbackInfo ci) {
        FaceOverlay.apply(((GameRenderer) (Object) this).mainRenderTarget());
    }
}
