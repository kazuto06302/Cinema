package net.kztmc.mc.cinema.mixin.ui;

import com.mojang.renderpearl.api.textures.GpuTextureView;
import net.kztmc.mc.cinema.ui.panel.CameraPreview;
import net.minecraft.client.renderer.DebugCrosshairRenderer;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** Hides the F3 axis crosshair in camera captures */
@Mixin(GameRenderer.class)
public abstract class PreviewCrosshairMixin {
    @Redirect(method = "render3dHud", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/DebugCrosshairRenderer;render(Lnet/minecraft/client/renderer/state/level/CameraRenderState;ILcom/mojang/renderpearl/api/textures/GpuTextureView;Lcom/mojang/renderpearl/api/textures/GpuTextureView;)V"))
    private void cinema$skipWhileCapturing(DebugCrosshairRenderer crosshair, CameraRenderState camera, int scale,
                                           GpuTextureView color, GpuTextureView depth) {
        if (CameraPreview.capturing() == null) crosshair.render(camera, scale, color, depth);
    }
}
