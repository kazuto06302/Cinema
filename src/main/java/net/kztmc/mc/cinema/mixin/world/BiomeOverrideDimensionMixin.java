package net.kztmc.mc.cinema.mixin.world;

import net.kztmc.mc.cinema.ui.panel.world.BiomeOverride;
import net.minecraft.world.level.dimension.DimensionType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * バイオームの見た目の上書きで、エンド・ネザーのバイオームを選んだとき、空の種類(skybox)を、それに合わせる。
 * エンドは、エンドの空(暗い空の箱)。ネザーは、空なし。
 * require = 0: 取得のメソッドが、ほかのModに差し替えられていても、起動できなくならないように。
 */
@Mixin(DimensionType.class)
public abstract class BiomeOverrideDimensionMixin {
    @Inject(method = "skybox", at = @At("HEAD"), cancellable = true, require = 0)
    private void cinema$skybox(CallbackInfoReturnable<DimensionType.Skybox> cir) {
        DimensionType.Skybox s = BiomeOverride.skybox();
        if (s != null) cir.setReturnValue(s);
    }
}
