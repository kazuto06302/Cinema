package net.kztmc.mc.cinema.mixin.world;

import com.mojang.renderpearl.api.commands.CommandEncoder;
import com.mojang.renderpearl.api.textures.GpuTexture;
import net.kztmc.mc.cinema.compat.IrisPreview;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** Iris clears the shadow map before drawing the world. Keep it when the preview reuses its shadows (IrisPreview) */
@Pseudo
@Mixin(targets = "net.irisshaders.iris.pipeline.IrisRenderingPipeline", remap = false)
public abstract class IrisShadowClearMixin {
    @Redirect(method = "beginLevelRendering", at = @At(value = "INVOKE",
            target = "Lcom/mojang/renderpearl/api/commands/CommandEncoder;clearDepthTexture(Lcom/mojang/renderpearl/api/textures/GpuTexture;D)V"),
            require = 0, remap = false)
    private void cinema$keepShadowDepth(CommandEncoder encoder, GpuTexture depth, double value) {
        if (!IrisPreview.keepShadowDepth()) encoder.clearDepthTexture(depth, value);
    }
}
