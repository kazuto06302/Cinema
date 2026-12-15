package net.kztmc.mc.cinema.mixin.ui;

import net.kztmc.mc.cinema.ui.panel.CameraPreview;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** 本来のレベルを描いたあと、GUI を描く前に、カメラのプレビューを撮る。 */
@Mixin(GameRenderer.class)
public abstract class PreviewFrameMixin {
    @Inject(method = "render", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/GameRenderer;tryTakeScreenshotIfNeeded()V"))
    private void cinema$capturePreview(CallbackInfo ci) {
        CameraPreview.captureInFrame(Minecraft.getInstance());
    }
}
