package net.kztmc.mc.cinema.mixin.world;

import net.kztmc.mc.cinema.ui.panel.CameraPreview;
import net.minecraft.client.Camera;
import net.minecraft.client.renderer.extract.LevelExtractor;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * カメラのプレビューと書き出しの撮影中も、発光(輪郭)を描く。
 * 撮影では、手に持った物などを出さないためにパノラマ撮影の状態にするが、バニラはその状態だと輪郭を描かないので、ここだけ外す。
 */
@Mixin(LevelExtractor.class)
public abstract class PreviewEntityOutlineMixin {
    @Redirect(method = "shouldShowEntityOutlines", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/Camera;isPanoramicMode()Z"))
    private static boolean cinema$outlinesWhileCapturing(Camera camera) {
        return CameraPreview.capturing() == null && camera.isPanoramicMode();
    }
}
