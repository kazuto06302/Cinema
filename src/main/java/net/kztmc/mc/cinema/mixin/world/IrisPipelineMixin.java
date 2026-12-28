package net.kztmc.mc.cinema.mixin.world;

import net.kztmc.mc.cinema.compat.IrisPreview;
import net.kztmc.mc.cinema.ui.panel.CameraPreview;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** カメラのプレビューの撮影中は、Iris に、プレビュー専用の処理一式を使わせる(IrisPreview)。Iris が無いときは、何もしない。 */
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
