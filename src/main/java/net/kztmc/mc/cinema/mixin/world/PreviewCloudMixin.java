package net.kztmc.mc.cinema.mixin.world;

import net.kztmc.mc.cinema.ui.panel.CameraPreview;
import net.minecraft.client.renderer.CloudRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Clouds are drawn from a buffer shared within the frame. Writing to it for a capture would shift the clouds of the main screen,
 * which are not drawn yet.
 * Advance the buffer first, as at the end of a frame, so the capture gets its own.
 */
@Mixin(CloudRenderer.class)
public abstract class PreviewCloudMixin {
    @Inject(method = "prepare(ILnet/minecraft/client/CloudStatus;FILnet/minecraft/world/phys/Vec3;JF)V", at = @At("HEAD"))
    private void cinema$ownBuffer(CallbackInfo ci) {
        if (CameraPreview.capturing() != null) ((CloudRenderer) (Object) this).endFrame();
    }
}
