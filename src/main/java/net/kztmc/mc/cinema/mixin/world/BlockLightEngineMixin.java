package net.kztmc.mc.cinema.mixin.world;

import net.kztmc.mc.cinema.npc.BlockLights;
import net.minecraft.client.Minecraft;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.lighting.BlockLightEngine;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** 光るブロックのNPCがある位置を、光源として扱う。サーバー側(別スレッド)の計算は変えない。 */
@Mixin(BlockLightEngine.class)
public abstract class BlockLightEngineMixin {
    @Inject(method = "getEmission", at = @At("RETURN"), cancellable = true)
    private void cinema$npcLight(long pos, BlockState state, CallbackInfoReturnable<Integer> cir) {
        if (!Minecraft.getInstance().isSameThread()) return;
        int extra = BlockLights.emissionAt(pos);
        if (extra > cir.getReturnValueI()) cir.setReturnValue(extra);
    }
}
