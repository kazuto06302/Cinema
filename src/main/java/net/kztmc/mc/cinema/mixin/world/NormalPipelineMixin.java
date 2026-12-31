package net.kztmc.mc.cinema.mixin.world;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.pipeline.CompiledRenderPipeline;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import net.kztmc.mc.cinema.ui.panel.world.GlassLayer;
import net.kztmc.mc.cinema.ui.panel.world.NormalBuffer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 面の選択のために法線を描いているあいだだけ、パイプラインを、法線を出す版に差し替える。
 * (Sodium も、バニラの描画も、パイプラインを使うときは、ここを通る)
 */
@Mixin(RenderSystem.class)
public abstract class NormalPipelineMixin {
    @Inject(method = "getCompiledPipeline", at = @At("HEAD"), cancellable = true)
    private static void cinema$swap(RenderPipeline pipeline, CallbackInfoReturnable<CompiledRenderPipeline> cir) {
        if (GlassLayer.drawing()) {   // 半透明のブロックだけの描画
            RenderPipeline d = GlassLayer.variant(pipeline);
            if (d != pipeline) cir.setReturnValue(RenderSystem.getCompiledPipeline(d));
            return;
        }
        if (net.kztmc.mc.cinema.entity.RimPass.paintingLayer) {   // cut の型: 色と透け具合を出す版にする
            RenderPipeline d = net.kztmc.mc.cinema.entity.RimPass.layerVariant(pipeline);
            if (d != pipeline) cir.setReturnValue(RenderSystem.getCompiledPipeline(d));
            return;
        }
        if (net.kztmc.mc.cinema.entity.RimPass.painting) {   // リムライトの塗り: 深度を書く版にする
            RenderPipeline d = net.kztmc.mc.cinema.entity.RimPass.depthVariant(pipeline);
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
        if (net.kztmc.mc.cinema.entity.RimPass.paintingLayer) {
            RenderPipeline d = net.kztmc.mc.cinema.entity.RimPass.layerVariant(pipeline);
            if (d != pipeline) cir.setReturnValue(RenderSystem.getCompiledPipelineNullable(d));
            return;
        }
        if (net.kztmc.mc.cinema.entity.RimPass.painting) {
            RenderPipeline d = net.kztmc.mc.cinema.entity.RimPass.depthVariant(pipeline);
            if (d != pipeline) cir.setReturnValue(RenderSystem.getCompiledPipelineNullable(d));
            return;
        }
        if (!NormalBuffer.drawing) return;
        RenderPipeline v = NormalBuffer.variant(pipeline);
        if (v != pipeline) cir.setReturnValue(RenderSystem.getCompiledPipelineNullable(v));
    }
}
