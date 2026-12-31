package net.kztmc.mc.cinema.mixin.world;

import net.kztmc.mc.cinema.ui.panel.CameraPreview;
import net.minecraft.client.SectionUpdateTracker;
import net.minecraft.core.SectionPos;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Keeps the section tracker centered on the main view during a camera capture */
@Mixin(SectionUpdateTracker.class)
public abstract class PreviewSectionTrackerMixin {
    @Inject(method = "repositionCamera", at = @At("HEAD"), cancellable = true)
    private void cinema$keepTracker(SectionPos pos, CallbackInfo ci) {
        if (CameraPreview.capturing() != null) ci.cancel();
    }
}
