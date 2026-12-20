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
 * 空を画像に差し替えている間は、雲も描かない(シェーダー使用中も同じ)。
 * 雲の準備(prepare)は止めない。差し替えをやめたとき、すぐ元に戻るように。
 * 描画のメソッドが、ほかのMod(シェーダーなど)に差し替えられていても、起動できなくならないよう、require = 0 にしている。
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
