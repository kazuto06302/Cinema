package net.kztmc.mc.cinema.mixin.world;

import net.kztmc.mc.cinema.ui.panel.CameraPreview;
import net.minecraft.client.renderer.CloudRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** With cut, clouds are only in the sky image */
@Mixin(CloudRenderer.class)
public abstract class CutCloudMixin {
    @Inject(method = "render(Lnet/minecraft/client/CloudStatus;Lcom/mojang/renderpearl/api/commands/RenderPass;)V",
            at = @At("HEAD"), cancellable = true)
    private void cinema$noClouds(CallbackInfo ci) {
        if (CameraPreview.cuttingNoClouds()) ci.cancel();
    }

    @Inject(method = "renderOit(Lnet/minecraft/client/CloudStatus;Lnet/minecraft/client/renderer/oit/OitStage;Lcom/mojang/renderpearl/api/textures/GpuTextureView;Lnet/minecraft/client/renderer/oit/OitRenderPassProvider$Parameters;)V",
            at = @At("HEAD"), cancellable = true)
    private void cinema$noCloudsOit(CallbackInfo ci) {
        if (CameraPreview.cuttingNoClouds()) ci.cancel();
    }
}
