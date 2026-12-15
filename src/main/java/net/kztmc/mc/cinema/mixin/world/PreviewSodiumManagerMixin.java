package net.kztmc.mc.cinema.mixin.world;

import net.kztmc.mc.cinema.ui.panel.CameraPreview;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Sodium を入れているとき、カメラのプレビューの撮影中は、Sodium の「地形の計算のやり直し・チャンクの作り直しの受付・
 * 半透明の並べ直し・視点が動いた合図」を止める。撮影用の視点で、毎フレームこれらが走ると、本来の画面の地形がちらつく。
 * 見える区画の一覧だけは、撮影用に作る(SodiumIsolation が前後で、本来の状態に戻す)。
 * Sodium が無い・名前が違うときは、何もしない。
 */
@Pseudo
@Mixin(targets = "net.caffeinemc.mods.sodium.client.render.chunk.RenderSectionManager", remap = false)
public abstract class PreviewSodiumManagerMixin {
    @Inject(method = {"prepareFrame", "prepareRender", "prepareRenderTrees", "cleanupAndFlip", "updateChunks",
            "processChunkBuilds", "processGFNIMovement", "tickVisibleRenders", "notifyChangedCamera"},
            at = @At("HEAD"), cancellable = true, require = 0, remap = false)
    private void cinema$skipWhileCapturing(CallbackInfo ci) {
        if (CameraPreview.capturing() != null) ci.cancel();
    }
}
