package net.kztmc.mc.cinema.mixin.ui;

import net.kztmc.mc.cinema.ui.panel.CameraPreview;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.gui.Gui;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** カメラのプレビューの撮影中は、GUI の情報を作らない(撮影には使わない。本来の画面のものを、そのまま残す)。 */
@Mixin(Gui.class)
public abstract class PreviewGuiMixin {
    @Inject(method = "extractRenderState", at = @At("HEAD"), cancellable = true)
    private void cinema$skipWhileCapturing(DeltaTracker delta, boolean shouldRenderLevel, boolean resourcesLoaded, CallbackInfo ci) {
        if (CameraPreview.capturing() != null) ci.cancel();
    }
}
