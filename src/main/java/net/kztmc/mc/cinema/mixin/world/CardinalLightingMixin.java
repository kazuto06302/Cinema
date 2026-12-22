package net.kztmc.mc.cinema.mixin.world;

import net.kztmc.mc.cinema.ui.panel.world.FaceLight;
import net.minecraft.core.Direction;
import net.minecraft.world.level.CardinalLighting;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * ブロックの、面ごとの陰影(バニラは、上 1.0・下 0.5 など)に、ワールドパネルの倍率を掛ける。
 * 面ごとに返す byFace と、各面の取り出し口(up() など)の両方に掛ける(Sodium などが、どちらを読んでも効くように)。
 */
@Mixin(CardinalLighting.class)
public abstract class CardinalLightingMixin {
    @Inject(method = "byFace", at = @At("RETURN"), cancellable = true)
    private void cinema$byFace(Direction direction, CallbackInfoReturnable<Float> cir) {
        scale(direction, cir);
    }

    @Inject(method = "down()F", at = @At("RETURN"), cancellable = true)
    private void cinema$down(CallbackInfoReturnable<Float> cir) {
        scale(Direction.DOWN, cir);
    }

    @Inject(method = "up()F", at = @At("RETURN"), cancellable = true)
    private void cinema$up(CallbackInfoReturnable<Float> cir) {
        scale(Direction.UP, cir);
    }

    @Inject(method = "north()F", at = @At("RETURN"), cancellable = true)
    private void cinema$north(CallbackInfoReturnable<Float> cir) {
        scale(Direction.NORTH, cir);
    }

    @Inject(method = "south()F", at = @At("RETURN"), cancellable = true)
    private void cinema$south(CallbackInfoReturnable<Float> cir) {
        scale(Direction.SOUTH, cir);
    }

    @Inject(method = "west()F", at = @At("RETURN"), cancellable = true)
    private void cinema$west(CallbackInfoReturnable<Float> cir) {
        scale(Direction.WEST, cir);
    }

    @Inject(method = "east()F", at = @At("RETURN"), cancellable = true)
    private void cinema$east(CallbackInfoReturnable<Float> cir) {
        scale(Direction.EAST, cir);
    }

    private static void scale(Direction direction, CallbackInfoReturnable<Float> cir) {
        float factor = FaceLight.factor(direction);
        if (factor != 1f) cir.setReturnValue(cir.getReturnValueF() * factor);
    }
}
