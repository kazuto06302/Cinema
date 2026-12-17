package net.kztmc.mc.cinema.mixin.entity;

import net.kztmc.mc.cinema.npc.SceneFreeze;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.projectile.EyeOfEnder;
import net.minecraft.world.entity.projectile.ThrowableProjectile;
import net.minecraft.world.entity.projectile.hurtingprojectile.Fireball;
import net.minecraft.world.entity.projectile.hurtingprojectile.windcharge.WindCharge;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 飛び道具(ウィンドチャージ・エンダーパール・雪玉・ポーション・ファイアボール・エンダーアイなど)は、
 * 「出てから2tick以内で、近く(3.5ブロック以内)にいる間は、描画しない」という決まりがある(自分の目の前の描画を避けるため)。
 * NPCは tickCount が時刻の指定(既定は0)なので、近づくと、ずっと消えてしまう。
 * NPCのときだけ、この判定の間、tickCount を十分大きな値にして、すぐ戻す。
 */
@Mixin({EyeOfEnder.class, ThrowableProjectile.class, Fireball.class, WindCharge.class})
public abstract class ProjectileNearRenderMixin {
    @Unique
    private int cinema$savedTick = -1;

    @Inject(method = "shouldRenderAtSqrDistance", at = @At("HEAD"), require = 0)
    private void cinema$lift(double distanceSqr, CallbackInfoReturnable<Boolean> cir) {
        Entity self = (Entity) (Object) this;
        if (!SceneFreeze.isFrozenNpc(self)) return;
        cinema$savedTick = self.tickCount;
        self.tickCount = Math.max(self.tickCount, 100);
    }

    @Inject(method = "shouldRenderAtSqrDistance", at = @At("RETURN"), require = 0)
    private void cinema$restore(double distanceSqr, CallbackInfoReturnable<Boolean> cir) {
        if (cinema$savedTick < 0) return;
        ((Entity) (Object) this).tickCount = cinema$savedTick;
        cinema$savedTick = -1;
    }
}
