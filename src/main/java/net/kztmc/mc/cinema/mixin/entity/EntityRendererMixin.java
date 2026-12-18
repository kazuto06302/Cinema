package net.kztmc.mc.cinema.mixin.entity;

import net.kztmc.mc.cinema.entity.EntityFlags;
import net.kztmc.mc.cinema.entity.EntityRotation;
import net.kztmc.mc.cinema.entity.PartEdits;
import net.kztmc.mc.cinema.npc.EntityTweaks;
import net.kztmc.mc.cinema.npc.NpcFill;
import net.kztmc.mc.cinema.npc.NpcManager;
import net.kztmc.mc.cinema.npc.SceneFreeze;
import net.kztmc.mc.cinema.ui.npc.SelectionOutline;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** 止めている間、NPCの描画情報を作るときの補間値を固定する(フレームごとのアニメーションの揺れを消す)。 */
@Mixin(EntityRenderer.class)
public abstract class EntityRendererMixin<T extends Entity, S extends EntityRenderState> {
    /** 固定した補間値で作り直す呼び出しの中で、再び差し替えないための印 */
    @Unique
    private static boolean cinema$pinning;

    @Inject(
            method = "createRenderState(Lnet/minecraft/world/entity/Entity;F)Lnet/minecraft/client/renderer/entity/state/EntityRenderState;",
            at = @At("HEAD"),
            cancellable = true)
    private void cinema$pinPartialTick(T entity, float partialTick, CallbackInfoReturnable<S> cir) {
        if (cinema$pinning || !SceneFreeze.isFrozenNpc(entity)) return;

        cinema$pinning = true;
        try {
            @SuppressWarnings("unchecked")
            EntityRenderer<T, S> self = (EntityRenderer<T, S>) (Object) this;
            float pinned = SceneFreeze.partialTickOf(entity);
            S state = self.createRenderState(entity, pinned);
            EntityTweaks.adjustRenderState(entity, state, pinned);
            if (NpcManager.isNpc(entity)) EntityFlags.adjustState(entity, state);
            if (NpcManager.isNpc(entity)) NpcManager.registerState(state);
            if (SelectionOutline.isSelected(entity)) {
                state.outlineColor = 0;
                PartEdits.markSelected(state);
                SelectionOutline.collect(entity, state);
            }
            EntityRotation.attach(entity, state);
            PartEdits.attach(entity, state);
            NpcFill.markHidden(entity, state);
            SelectionOutline.collectMarker(entity, state);
            cir.setReturnValue(state);
        } finally {
            cinema$pinning = false;
        }
    }

    /** 固定されていない NPC の状態も登録する(固定中は、上で登録済み) */
    @Inject(
            method = "createRenderState(Lnet/minecraft/world/entity/Entity;F)Lnet/minecraft/client/renderer/entity/state/EntityRenderState;",
            at = @At("RETURN"))
    private void cinema$registerNpc(T entity, float partialTick, CallbackInfoReturnable<S> cir) {
        if (cinema$pinning || SceneFreeze.isFrozenNpc(entity)) return;
        S state = cir.getReturnValue();
        if (state == null || !NpcManager.isNpc(entity)) return;
        NpcManager.registerState(state);
        EntityFlags.adjustState(entity, state);
        EntityRotation.attach(entity, state);
        PartEdits.attach(entity, state);
        NpcFill.markHidden(entity, state);
        SelectionOutline.collectMarker(entity, state);
        if (SelectionOutline.isSelected(entity)) {
            state.outlineColor = 0;
            PartEdits.markSelected(state);
            SelectionOutline.collect(entity, state);
        }
    }
}