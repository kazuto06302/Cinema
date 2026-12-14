package net.kztmc.mc.cinema.mixin.world;

import net.kztmc.mc.cinema.ui.panel.CameraPreview;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** カメラのプレビューの撮影中は、地形の読み込みの中心と、半透明の並び順を、自分の視点のままにする(動かすと、本来の画面がちらつく)。 */
@Mixin(LevelRenderer.class)
public abstract class PreviewLevelRendererMixin {
    @Inject(method = "repositionCamera", at = @At("HEAD"), cancellable = true)
    private void cinema$keepViewArea(CameraRenderState camera, CallbackInfo ci) {
        if (CameraPreview.capturing() != null) ci.cancel();
    }

    @Inject(method = "scheduleTranslucentSectionResort", at = @At("HEAD"), cancellable = true)
    private void cinema$keepSortOrder(Vec3 pos, CallbackInfo ci) {
        if (CameraPreview.capturing() != null) ci.cancel();
    }
}
