package net.kztmc.mc.cinema.mixin.world;

import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import net.kztmc.mc.cinema.compat.LinkedMods;
import net.kztmc.mc.cinema.ui.panel.CameraPreview;
import net.minecraft.client.renderer.SectionOcclusionGraph;
import net.minecraft.client.renderer.ViewArea;
import net.minecraft.client.renderer.chunk.CompiledSectionMesh;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.client.renderer.state.level.ChunkLoadingRenderState;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** カメラのプレビューの撮影中は、見える区画の計算(自分の視点から)をやり直させない。撮る範囲への絞り込みだけを行う。 */
@Mixin(SectionOcclusionGraph.class)
public abstract class PreviewOcclusionMixin {
    @Shadow public abstract void updateLoadedChunks(LongOpenHashSet added, LongOpenHashSet removed);

    @Shadow public abstract void updateEmptySections(LongOpenHashSet added, LongOpenHashSet removed);

    @Shadow private ViewArea viewArea;

    /** 1回の撮影で、まだ形を作っていない区画を、いくつまで頼むか(近い順。作り終えた分だけ、次の撮影で先へ進む) */
    @Unique private static final int CINEMA_COMPILE_AT_ONCE = 256;

    // Sodium がないとき: バニラの一覧は「自分の視点から見える区画」なので、自分から見えない所(壁の裏・山の向こうなど)が、
    // 定点カメラの映像で抜け落ちる。撮影中は、カメラの向きに入る区画を、全部集める(まだ形がない区画も入れると、作られる)
    @Inject(method = "addSectionsInFrustum", at = @At("HEAD"), cancellable = true)
    private void cinema$allSections(Frustum frustum, List<SectionRenderDispatcher.RenderSection> visible,
                                    List<SectionRenderDispatcher.RenderSection> nearby, CallbackInfo ci) {
        if (CameraPreview.capturing() == null || LinkedMods.SODIUM || viewArea == null) return;
        Vec3 eye = new Vec3(frustum.getCamX(), frustum.getCamY(), frustum.getCamZ());
        List<SectionRenderDispatcher.RenderSection> found = new ArrayList<>();
        for (SectionRenderDispatcher.RenderSection s : ((ViewAreaAccessor) viewArea).cinema$sections()) {
            if (frustum.isVisible(s.getBoundingBox())) found.add(s);
        }
        // 近い順(半透明の地形は、この逆順に重ねて描かれる)
        found.sort(Comparator.comparingDouble(s -> s.getBoundingBox().getCenter().distanceToSqr(eye)));
        int uncompiled = 0;
        for (SectionRenderDispatcher.RenderSection s : found) {
            if (s.getSectionMesh() == CompiledSectionMesh.UNCOMPILED && ++uncompiled > CINEMA_COMPILE_AT_ONCE) continue;
            visible.add(s);
            if (s.getBoundingBox().distanceToSqr(eye) < 32.0 * 32.0) nearby.add(s);
        }
        ci.cancel();
    }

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
