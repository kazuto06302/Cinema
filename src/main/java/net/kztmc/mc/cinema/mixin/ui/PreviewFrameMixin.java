package net.kztmc.mc.cinema.mixin.ui;

import net.kztmc.mc.cinema.ui.panel.CameraPreview;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** 本来のレベルを描いて仕上げたあと、GUI を描く前に、カメラのプレビューを撮る。 */
@Mixin(GameRenderer.class)
public abstract class PreviewFrameMixin {
    // 発光の輪郭・ポストエフェクトまで、本来の画面を仕上げてから撮る(その前に撮ると、プレビューの発光が本来の画面に出る)
    @Inject(method = "render", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/GameRenderer;applyPostEffects()V", shift = At.Shift.AFTER))
    private void cinema$capturePreview(CallbackInfo ci) {
        CameraPreview.captureInFrame(Minecraft.getInstance());
    }
}
