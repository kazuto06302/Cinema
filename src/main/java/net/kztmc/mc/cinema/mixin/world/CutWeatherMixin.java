package net.kztmc.mc.cinema.mixin.world;

import net.kztmc.mc.cinema.ui.panel.CameraPreview;
import net.minecraft.client.renderer.WeatherEffectRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** No rain or snow in the NPC images of cut */
@Mixin(WeatherEffectRenderer.class)
public abstract class CutWeatherMixin {
    @Inject(method = "render(Lnet/minecraft/client/renderer/state/level/WeatherRenderState;Lcom/mojang/renderpearl/api/commands/RenderPass;)V",
            at = @At("HEAD"), cancellable = true)
    private void cinema$noWeather(CallbackInfo ci) {
        if (CameraPreview.cuttingNoTerrain()) ci.cancel();
    }

    @Inject(method = "renderOit(Lnet/minecraft/client/renderer/oit/OitStage;Lnet/minecraft/client/renderer/state/level/WeatherRenderState;Lcom/mojang/renderpearl/api/commands/RenderPass;)V",
            at = @At("HEAD"), cancellable = true)
    private void cinema$noWeatherOit(CallbackInfo ci) {
        if (CameraPreview.cuttingNoTerrain()) ci.cancel();
    }
}
