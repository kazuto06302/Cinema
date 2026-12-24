package net.kztmc.mc.cinema.mixin.entity;

import net.kztmc.mc.cinema.npc.NpcFill;
import net.minecraft.client.model.EntityModel;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.client.renderer.entity.state.LivingEntityRenderState;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** NPCの透明度: 半透明の描画の種類にして、色のアルファに不透明度を掛ける(防具・持ち物は、そのまま) */
@Mixin(LivingEntityRenderer.class)
public abstract class LivingOpacityMixin<T extends LivingEntity, S extends LivingEntityRenderState, M extends EntityModel<? super S>> {
    @Shadow
    public abstract Identifier getTextureLocation(S state);

    @Inject(method = "getRenderType", at = @At("HEAD"), cancellable = true)
    private void cinema$translucent(S state, boolean bodyVisible, boolean translucent, boolean glowing,
                                    CallbackInfoReturnable<RenderType> cir) {
        if (state.getData(NpcFill.OPACITY_KEY) == null || !bodyVisible || translucent) return;
        cir.setReturnValue(RenderTypes.entityTranslucentCull(getTextureLocation(state)));
    }

    @Inject(method = "getModelTint", at = @At("RETURN"), cancellable = true)
    private void cinema$tint(S state, CallbackInfoReturnable<Integer> cir) {
        Float opacity = state.getData(NpcFill.OPACITY_KEY);
        if (opacity == null) return;
        int c = cir.getReturnValueI();
        int a = Math.round((c >>> 24) * opacity);
        cir.setReturnValue((a << 24) | (c & 0xFFFFFF));
    }
}
