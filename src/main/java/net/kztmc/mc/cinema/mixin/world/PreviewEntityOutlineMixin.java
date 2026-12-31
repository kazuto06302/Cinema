package net.kztmc.mc.cinema.mixin.world;

import net.kztmc.mc.cinema.ui.panel.CameraPreview;
import net.minecraft.client.Camera;
import net.minecraft.client.renderer.extract.LevelExtractor;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** Draws glow outlines in camera captures. They use panoramic mode to hide the hand, and vanilla draws no outlines in that mode */
@Mixin(LevelExtractor.class)
public abstract class PreviewEntityOutlineMixin {
    @Redirect(method = "shouldShowEntityOutlines", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/Camera;isPanoramicMode()Z"))
    private static boolean cinema$outlinesWhileCapturing(Camera camera) {
        return CameraPreview.capturing() == null && camera.isPanoramicMode();
    }
}
