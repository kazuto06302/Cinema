package net.kztmc.mc.cinema.mixin.entity;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.kztmc.mc.cinema.entity.PartEdits;
import net.minecraft.client.model.Model;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Model.class)
public abstract class ModelPartEditMixin {
    // Remember which NPC is being drawn
    @Inject(method = "setupAnim", at = @At("HEAD"))
    private void cinema$begin(Object state, CallbackInfo ci) {
        PartEdits.beginModel(state);
    }

    // Apply the remembered edits to the parts
    @Inject(method = "renderToBuffer", at = @At("HEAD"))
    private void cinema$apply(PoseStack pose, VertexConsumer buffer, int light, int overlay, int color, CallbackInfo ci) {
        PartEdits.applyCurrent((Model) (Object) this, pose);
    }

    // Forget them, so they do not leak into the next model
    @Inject(method = "renderToBuffer", at = @At("RETURN"))
    private void cinema$end(PoseStack pose, VertexConsumer buffer, int light, int overlay, int color, CallbackInfo ci) {
        PartEdits.endModel();
    }
}