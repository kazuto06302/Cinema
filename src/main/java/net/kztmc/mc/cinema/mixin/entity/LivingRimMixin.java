package net.kztmc.mc.cinema.mixin.entity;

import net.kztmc.mc.cinema.entity.RimLayer;
import net.minecraft.client.model.EntityModel;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.client.renderer.entity.state.LivingEntityRenderState;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** NPCのリムライト: 生き物の描画に、リムライトの層を足す */
@Mixin(LivingEntityRenderer.class)
public abstract class LivingRimMixin<T extends LivingEntity, S extends LivingEntityRenderState, M extends EntityModel<? super S>> {
    @Shadow
    public abstract Identifier getTextureLocation(S state);

    @Shadow
    protected abstract boolean addLayer(net.minecraft.client.renderer.entity.layers.RenderLayer<S, M> layer);

    @Inject(method = "<init>", at = @At("RETURN"))
    private void cinema$addRim(EntityRendererProvider.Context context, M model, float shadowRadius, CallbackInfo ci) {
        addLayer(new RimLayer<>((LivingEntityRenderer<T, S, M>) (Object) this, this::getTextureLocation));
    }
}
