package net.kztmc.mc.cinema.mixin.world;

import com.mojang.renderpearl.api.commands.RenderPass;
import net.kztmc.mc.cinema.ui.panel.world.CustomSky;
import net.minecraft.client.CloudStatus;
import net.minecraft.client.renderer.CloudRenderer;
import net.minecraft.client.renderer.oit.OitRenderPassProvider;
import net.minecraft.client.renderer.oit.OitStage;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import com.mojang.renderpearl.api.textures.GpuTextureView;

/**
 * Hides clouds behind a custom sky, with shader packs as well. prepare still runs, so they are back at once when it is turned
 * off.
 * require = 0: the game must still start if another mod replaced the method.
 */
@Mixin(CloudRenderer.class)
public abstract class CustomSkyCloudMixin {
    @Inject(method = "render(Lnet/minecraft/client/CloudStatus;Lcom/mojang/renderpearl/api/commands/RenderPass;)V",
            at = @At("HEAD"), cancellable = true, require = 0)
    private void cinema$noClouds(CloudStatus status, RenderPass pass, CallbackInfo ci) {
        if (CustomSky.active()) ci.cancel();
    }

    @Inject(method = "renderOit", at = @At("HEAD"), cancellable = true, require = 0)
    private void cinema$noCloudsOit(CloudStatus status, OitStage stage, GpuTextureView view,
                                    OitRenderPassProvider.Parameters parameters, CallbackInfo ci) {
        if (CustomSky.active()) ci.cancel();
    }
}
