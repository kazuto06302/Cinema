package net.kztmc.mc.cinema.mixin.world;

import net.kztmc.mc.cinema.ui.panel.CameraPreview;
import net.minecraft.client.renderer.extract.LevelExtractor;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.ModifyConstant;

/** Vanilla draws cracks only within 32 blocks of the camera. Raise it to 128 for captures, which can be taken from afar */
@Mixin(LevelExtractor.class)
public abstract class CrackDistanceMixin {
    @ModifyConstant(method = "extractBlockDestroyAnimation", constant = @Constant(doubleValue = 1024.0))
    private double cinema$fartherCracks(double limit) {
        return CameraPreview.capturing() != null ? 128.0 * 128.0 : limit;
    }
}
