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
 * Vanilla hides projectiles that are younger than 2 ticks and within 3.5 blocks.
 * The tickCount of an NPC is its animation time, 0 by default, so it would vanish up close. Raise tickCount just for that check.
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
