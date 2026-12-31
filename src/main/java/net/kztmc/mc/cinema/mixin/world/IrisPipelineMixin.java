package net.kztmc.mc.cinema.mixin.world;

import net.kztmc.mc.cinema.compat.IrisPreview;
import net.kztmc.mc.cinema.ui.panel.CameraPreview;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Uses the preview's own Iris pipeline during a camera capture (IrisPreview) */
@Pseudo
@Mixin(targets = "net.irisshaders.iris.pipeline.PipelineManager", remap = false)
public abstract class IrisPipelineMixin {
    @Inject(method = "preparePipeline", at = @At("HEAD"), cancellable = true, require = 0, remap = false)
    private void cinema$ownPipeline(@Coerce Object dimension, CallbackInfoReturnable<Object> cir) {
        if (CameraPreview.capturing() == null) return;
        Object own = IrisPreview.pipelineFor(this, dimension);
        if (own != null) cir.setReturnValue(own);
    }
}
