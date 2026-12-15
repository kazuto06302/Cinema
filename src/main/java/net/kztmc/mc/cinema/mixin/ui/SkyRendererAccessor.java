package net.kztmc.mc.cinema.mixin.ui;

import com.mojang.blaze3d.pipeline.RenderTarget;
import net.minecraft.client.renderer.SkyRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.gen.Accessor;

/** カメラのプレビューの撮影中だけ、空の描画先を差し替えるために使う。 */
@Mixin(SkyRenderer.class)
public interface SkyRendererAccessor {
    @Accessor("renderTarget")
    RenderTarget cinema$renderTarget();

    @Mutable
    @Accessor("renderTarget")
    void cinema$setRenderTarget(RenderTarget target);
}
