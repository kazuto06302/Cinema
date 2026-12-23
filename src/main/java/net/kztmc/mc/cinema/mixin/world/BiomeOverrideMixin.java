package net.kztmc.mc.cinema.mixin.world;

import net.kztmc.mc.cinema.ui.panel.world.BiomeOverride;
import net.minecraft.world.attribute.EnvironmentAttributeMap;
import net.minecraft.world.level.biome.Biome;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * バイオームの見た目の上書き(ワールドパネルの「バイオーム」)。草・葉・水の色と、空・霧・環境音・パーティクルの属性を、
 * 選んだバイオームのものにする。バイオームの判定(降水・地形)は、そのまま。
 * 選んだバイオーム自身には、何もしない(自分を呼び直して、止まらなくならないように)。
 * 取得のメソッドが、ほかのModに差し替えられていても、起動できなくならないよう、require = 0 にしている。
 */
@Mixin(Biome.class)
public abstract class BiomeOverrideMixin {
    @Inject(method = "getGrassColor", at = @At("HEAD"), cancellable = true, require = 0)
    private void cinema$grass(double x, double z, CallbackInfoReturnable<Integer> cir) {
        Biome o = BiomeOverride.current();
        if (o != null && o != (Object) this) cir.setReturnValue(o.getGrassColor(x, z));
    }

    @Inject(method = "getFoliageColor", at = @At("HEAD"), cancellable = true, require = 0)
    private void cinema$foliage(CallbackInfoReturnable<Integer> cir) {
        Biome o = BiomeOverride.current();
        if (o != null && o != (Object) this) cir.setReturnValue(o.getFoliageColor());
    }

    @Inject(method = "getDryFoliageColor", at = @At("HEAD"), cancellable = true, require = 0)
    private void cinema$dryFoliage(CallbackInfoReturnable<Integer> cir) {
        Biome o = BiomeOverride.current();
        if (o != null && o != (Object) this) cir.setReturnValue(o.getDryFoliageColor());
    }

    @Inject(method = "getWaterColor", at = @At("HEAD"), cancellable = true, require = 0)
    private void cinema$water(CallbackInfoReturnable<Integer> cir) {
        Biome o = BiomeOverride.current();
        if (o != null && o != (Object) this) cir.setReturnValue(o.getWaterColor());
    }

    @Inject(method = "getAttributes", at = @At("HEAD"), cancellable = true, require = 0)
    private void cinema$attributes(CallbackInfoReturnable<EnvironmentAttributeMap> cir) {
        if (!BiomeOverride.onClientThread()) return;   // サーバー側の挙動(スポーンなど)は、変えない
        Biome o = BiomeOverride.current();
        if (o != null && o != (Object) this) cir.setReturnValue(o.getAttributes());
    }
}
