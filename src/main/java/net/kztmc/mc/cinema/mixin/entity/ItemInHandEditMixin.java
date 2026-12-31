package net.kztmc.mc.cinema.mixin.entity;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.blaze3d.vertex.PoseStack;
import net.kztmc.mc.cinema.entity.PartEdits;
import net.minecraft.client.model.Model;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.client.renderer.entity.layers.ItemInHandLayer;
import net.minecraft.client.renderer.entity.state.ArmedEntityRenderState;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.world.entity.HumanoidArm;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ItemInHandLayer.class)
public abstract class ItemInHandEditMixin {
    // Pose the arm just while the item is placed, so the item follows an edited arm
    @Inject(method = "submitArmWithItem", at = @At("HEAD"))
    private void cinema$poseArm(CallbackInfo ci, @Local(argsOnly = true) ArmedEntityRenderState state) {
        PartEdits.poseForItem((Model) ((RenderLayer) (Object) this).getParentModel(), state);
    }

    @Inject(method = "submitArmWithItem", at = @At("RETURN"))
    private void cinema$restoreArm(CallbackInfo ci) {
        PartEdits.unposeForItem();
    }

    @WrapOperation(method = "submitArmWithItem",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/item/ItemStackRenderState;submit(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;III)V")
    )
    private void cinema$itemEdit(ItemStackRenderState item, PoseStack pose, SubmitNodeCollector collector,
                                 int light, int overlay, int outline, Operation<Void> original,
            @Local(argsOnly = true) HumanoidArm arm,
            @Local(argsOnly = true) ArmedEntityRenderState state
    ) {
        boolean main = state.mainArm == arm;
        // Hidden
        if (!PartEdits.applyItem(state, main, pose)) return;

        original.call(item, pose, collector, light, overlay, outline);
    }
}