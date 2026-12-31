package net.kztmc.mc.cinema.mixin.world;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.pipeline.CompiledRenderPipeline;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import net.kztmc.mc.cinema.entity.RimPass;
import net.kztmc.mc.cinema.ui.panel.world.GlassLayer;
import net.kztmc.mc.cinema.ui.panel.world.NormalBuffer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Swaps pipelines while drawing the extra passes. Both vanilla and Sodium get their pipelines here */
@Mixin(RenderSystem.class)
public abstract class NormalPipelineMixin {
    @Inject(method = "getCompiledPipeline", at = @At("HEAD"), cancellable = true)
    private static void cinema$swap(RenderPipeline pipeline, CallbackInfoReturnable<CompiledRenderPipeline> cir) {
        if (GlassLayer.drawing()) {
            RenderPipeline d = GlassLayer.variant(pipeline);
            if (d != pipeline) cir.setReturnValue(RenderSystem.getCompiledPipeline(d));
            return;
        }
        if (RimPass.paintingLayer) {
            RenderPipeline d = RimPass.layerVariant(pipeline);
            if (d != pipeline) cir.setReturnValue(RenderSystem.getCompiledPipeline(d));
            return;
        }
        if (RimPass.painting) {
            RenderPipeline d = RimPass.depthVariant(pipeline);
            if (d != pipeline) cir.setReturnValue(RenderSystem.getCompiledPipeline(d));
            return;
        }
        if (!NormalBuffer.drawing) return;
        RenderPipeline v = NormalBuffer.variant(pipeline);
        if (v != pipeline) cir.setReturnValue(RenderSystem.getCompiledPipeline(v));
    }

    @Inject(method = "getCompiledPipelineNullable", at = @At("HEAD"), cancellable = true)
    private static void cinema$swapNullable(RenderPipeline pipeline, CallbackInfoReturnable<CompiledRenderPipeline> cir) {
        if (GlassLayer.drawing()) {
            RenderPipeline d = GlassLayer.variant(pipeline);
            if (d != pipeline) cir.setReturnValue(RenderSystem.getCompiledPipelineNullable(d));
            return;
        }
        if (RimPass.paintingLayer) {
            RenderPipeline d = RimPass.layerVariant(pipeline);
            if (d != pipeline) cir.setReturnValue(RenderSystem.getCompiledPipelineNullable(d));
            return;
        }
        if (RimPass.painting) {
            RenderPipeline d = RimPass.depthVariant(pipeline);
            if (d != pipeline) cir.setReturnValue(RenderSystem.getCompiledPipelineNullable(d));
            return;
        }
        if (!NormalBuffer.drawing) return;
        RenderPipeline v = NormalBuffer.variant(pipeline);
        if (v != pipeline) cir.setReturnValue(RenderSystem.getCompiledPipelineNullable(v));
    }
}
