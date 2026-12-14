package net.kztmc.mc.cinema.mixin.world;

import net.kztmc.mc.cinema.ui.panel.CameraPreview;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.client.renderer.SectionOcclusionGraph;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.client.renderer.state.level.ChunkLoadingRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** カメラのプレビューの撮影中は、見える区画の計算(自分の視点から)をやり直させない。撮る範囲への絞り込みだけを行う。 */
@Mixin(SectionOcclusionGraph.class)
public abstract class PreviewOcclusionMixin {
    @Shadow public abstract void updateLoadedChunks(LongOpenHashSet added, LongOpenHashSet removed);

    @Shadow public abstract void updateEmptySections(LongOpenHashSet added, LongOpenHashSet removed);

    // チャンクの増減の通知は、この回だけのものなので、受け取ってから止める
    @Inject(method = "update", at = @At("HEAD"), cancellable = true)
    private void cinema$keepGraph(CameraRenderState camera, int viewDistance, ChunkLoadingRenderState chunks, CallbackInfo ci) {
        if (CameraPreview.capturing() == null) return;
        updateLoadedChunks(chunks.addedLoadedChunks, chunks.removedLoadedChunks);
        updateEmptySections(chunks.addedEmptySections, chunks.removedEmptySections);
        ci.cancel();
    }

    // 撮影中は、必ず、撮る向きで絞り込む。本来の画面用の「やり直し」の合図は、消費しない
    @Inject(method = "consumeFrustumUpdate", at = @At("HEAD"), cancellable = true)
    private void cinema$alwaysCull(CallbackInfoReturnable<Boolean> cir) {
        if (CameraPreview.capturing() != null) cir.setReturnValue(true);
    }

    // 全体の計算は、別スレッドで、あとからカメラの状態を読む。同じオブジェクトは撮影で定点カメラの値に
    // 書き換わるので、そのままだと定点カメラの位置から計算されて、本来の画面の地形が欠ける。始めた時点の値を渡す
    @ModifyVariable(method = "scheduleFullUpdate", at = @At("HEAD"), argsOnly = true)
    private CameraRenderState cinema$snapshotCamera(CameraRenderState camera) {
        CameraRenderState copy = new CameraRenderState();
        copy.pos = camera.pos;
        copy.blockPos = camera.blockPos.immutable();
        copy.smartCull = camera.smartCull;
        return copy;
    }
}
