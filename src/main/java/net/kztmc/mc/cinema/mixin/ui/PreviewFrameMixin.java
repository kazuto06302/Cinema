package net.kztmc.mc.cinema.mixin.ui;

import net.kztmc.mc.cinema.ui.panel.CameraPreview;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(GameRenderer.class)
public abstract class PreviewFrameMixin {
    // Captures after the glow outlines and post effects of the main screen. Any earlier, and the glow of the preview would show
    // up there
    @Inject(method = "render", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/GameRenderer;applyPostEffects()V", shift = At.Shift.AFTER))
    private void cinema$capturePreview(CallbackInfo ci) {
        CameraPreview.captureInFrame(Minecraft.getInstance());
    }
}
