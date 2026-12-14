package net.kztmc.mc.cinema.mixin.ui;

import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import com.mojang.renderpearl.api.textures.GpuSampler;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/** テクスチャを、描画の方式を指定して GUI に貼る(公開されている blit は、透明度ありに固定されている)。 */
@Mixin(GuiGraphicsExtractor.class)
public interface GuiBlitInvoker {
    @Invoker("innerBlit")
    void cinema$blit(RenderPipeline pipeline, GpuTextureView texture, GpuSampler sampler,
                     int x0, int y0, int x1, int y1, float u0, float u1, float v0, float v1, int color);
}
