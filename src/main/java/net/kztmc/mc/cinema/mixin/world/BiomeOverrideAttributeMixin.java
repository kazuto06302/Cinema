package net.kztmc.mc.cinema.mixin.world;

import net.kztmc.mc.cinema.ui.panel.world.BiomeOverride;
import net.minecraft.world.attribute.EnvironmentAttribute;
import net.minecraft.world.attribute.EnvironmentAttributeSystem;
import net.minecraft.world.attribute.SpatialAttributeInterpolator;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * バイオームの見た目の上書きで、エンド・ネザーのバイオームを選んだとき、ディメンション側にある値(エンドの黒い空・暗い霧、ネザーの近い霧)を返す。
 * 値の取得は、位置つき・位置なしの2つ。require = 0: ほかのModに差し替えられていても、起動できなくならないように。
 */
@Mixin(EnvironmentAttributeSystem.class)
public abstract class BiomeOverrideAttributeMixin {
    @Inject(method = "getValue(Lnet/minecraft/world/attribute/EnvironmentAttribute;Lnet/minecraft/world/phys/Vec3;Lnet/minecraft/world/attribute/SpatialAttributeInterpolator;)Ljava/lang/Object;",
            at = @At("HEAD"), cancellable = true, require = 0)
    private void cinema$value(EnvironmentAttribute<?> attribute, Vec3 pos, SpatialAttributeInterpolator interpolator,
                              CallbackInfoReturnable<Object> cir) {
        if (!BiomeOverride.onClientThread()) return;   // サーバー側は、変えない
        if (BiomeOverride.keepsOriginal(attribute)) {   // 音は、元のバイオームのまま
            if (BiomeOverride.isSuspended() || BiomeOverride.current() == null) return;   // 上書きがオフなら、何もしない(二重に呼ばない)
            BiomeOverride.setSuspended(true);
            try {
                cir.setReturnValue(((EnvironmentAttributeSystem) (Object) this).getValue(attribute, pos, interpolator));
            } finally {
                BiomeOverride.setSuspended(false);
            }
            return;
        }
        Object v = BiomeOverride.dimensionValue(attribute);
        if (v != null) cir.setReturnValue(v);
    }

    @Inject(method = "getDimensionValue(Lnet/minecraft/world/attribute/EnvironmentAttribute;)Ljava/lang/Object;",
            at = @At("HEAD"), cancellable = true, require = 0)
    private void cinema$dimensionValue(EnvironmentAttribute<?> attribute, CallbackInfoReturnable<Object> cir) {
        if (!BiomeOverride.onClientThread()) return;
        Object v = BiomeOverride.dimensionValue(attribute);
        if (v != null) cir.setReturnValue(v);
    }
}
