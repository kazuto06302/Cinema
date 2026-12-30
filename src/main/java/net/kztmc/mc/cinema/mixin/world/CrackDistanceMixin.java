package net.kztmc.mc.cinema.mixin.world;

import net.kztmc.mc.cinema.ui.panel.CameraPreview;
import net.minecraft.client.renderer.extract.LevelExtractor;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.ModifyConstant;

/**
 * ひび割れは、バニラではカメラから32ブロックまでしか描かれない。
 * カメラのプレビューと書き出しでは、離れて撮っても地形の画像に入るように、128ブロックまで広げる。
 */
@Mixin(LevelExtractor.class)
public abstract class CrackDistanceMixin {
    @ModifyConstant(method = "extractBlockDestroyAnimation", constant = @Constant(doubleValue = 1024.0))
    private double cinema$fartherCracks(double limit) {
        return CameraPreview.capturing() != null ? 128.0 * 128.0 : limit;
    }
}
