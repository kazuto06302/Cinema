package net.kztmc.mc.cinema.mixin.ui;

import com.mojang.blaze3d.pipeline.RenderTarget;
import net.minecraft.client.renderer.SkyRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Swaps the sky target during a camera capture */
@Mixin(SkyRenderer.class)
public interface SkyRendererAccessor {
    @Accessor("renderTarget")
    RenderTarget cinema$renderTarget();

    @Mutable
    @Accessor("renderTarget")
    void cinema$setRenderTarget(RenderTarget target);
}
