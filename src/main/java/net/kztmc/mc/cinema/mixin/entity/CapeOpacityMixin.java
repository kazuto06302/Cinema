package net.kztmc.mc.cinema.mixin.entity;

import com.mojang.blaze3d.vertex.PoseStack;
import net.kztmc.mc.cinema.npc.NpcFill;
import net.minecraft.client.model.Model;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.layers.CapeLayer;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.resources.Identifier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** NPCの透明度: ケープも、半透明にする */
@Mixin(CapeLayer.class)
public abstract class CapeOpacityMixin {
    private static final String SUBMIT = "submit(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;ILnet/minecraft/client/renderer/entity/state/AvatarRenderState;FF)V";

    /** 描画中のケープの不透明度(なければ null)。描画スレッドだけで使う */
    @Unique
    private static Float cinema$opacity;

    @Inject(method = SUBMIT, at = @At("HEAD"))
    private void cinema$begin(PoseStack ps, SubmitNodeCollector out, int light, AvatarRenderState state, float a, float b, CallbackInfo ci) {
        cinema$opacity = state.getData(NpcFill.OPACITY_KEY);
    }

    @Inject(method = SUBMIT, at = @At("RETURN"))
    private void cinema$end(PoseStack ps, SubmitNodeCollector out, int light, AvatarRenderState state, float a, float b, CallbackInfo ci) {
        cinema$opacity = null;
    }

    @Redirect(method = SUBMIT, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/rendertype/RenderTypes;entitySolid(Lnet/minecraft/resources/Identifier;)Lnet/minecraft/client/renderer/rendertype/RenderType;"))
    private RenderType cinema$type(Identifier texture) {
        return cinema$opacity == null ? RenderTypes.entitySolid(texture) : RenderTypes.entityTranslucent(texture);
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    @Redirect(method = SUBMIT, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/SubmitNodeCollector;submitModel(Lnet/minecraft/client/model/Model;Ljava/lang/Object;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/rendertype/RenderType;III)V"))
    private void cinema$model(SubmitNodeCollector out, Model model, Object state, PoseStack ps, RenderType type,
                              int light, int overlay, int outline) {
        Float opacity = cinema$opacity;
        if (opacity == null) {
            out.submitModel(model, state, ps, type, light, overlay, outline);
            return;
        }
        int tint = (Math.round(255f * opacity) << 24) | 0xFFFFFF;
        out.submitModel(model, state, ps, type, light, overlay, tint, null, outline);
    }
}
