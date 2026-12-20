package net.kztmc.mc.cinema.mixin.entity;

import net.kztmc.mc.cinema.CinemaTools;
import net.kztmc.mc.cinema.ui.panel.CameraPreview;
import net.minecraft.client.Camera;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.renderer.extract.LevelExtractor;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** 移動ツールで持ち上げたNPCを、エンティティを描画用に取り出す直前に動かす(その時のカメラの位置・向きで、ずれなく・震えなく) */
@Mixin(LevelExtractor.class)
public abstract class LevelExtractorCarryMixin {
    @Inject(method = "extract", at = @At("HEAD"))
    private void cinema$carry(DeltaTracker delta, Camera camera, float partialTick, CallbackInfo ci) {
        if (CameraPreview.capturing() != null) return;   // カメラのプレビューの撮影中は、動かさない
        CinemaTools.carryBeforeExtract(camera);
    }
}
