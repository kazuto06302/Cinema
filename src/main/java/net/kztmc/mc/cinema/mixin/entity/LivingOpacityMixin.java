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

/** For faded NPCs, use a translucent type without back faces. FadedCollector lowers the alpha */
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
}
