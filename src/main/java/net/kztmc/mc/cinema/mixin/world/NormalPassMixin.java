package net.kztmc.mc.cinema.mixin.world;

import com.mojang.blaze3d.framegraph.FrameGraphBuilder;
import com.mojang.blaze3d.resource.GraphicsResourceAllocator;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import com.mojang.renderpearl.api.commands.RenderPass;
import net.kztmc.mc.cinema.Cinema;
import net.kztmc.mc.cinema.compat.ShaderControl;
import net.kztmc.mc.cinema.ui.panel.world.NormalBuffer;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.chunk.ChunkSectionsToRender;
import net.minecraft.client.renderer.feature.FeatureRenderDispatcher;
import net.minecraft.client.renderer.oit.OitStage;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import org.joml.Vector4f;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * バニラのフレームグラフを実行し終えた直後(PreparedFrame も、地形の描画の情報も、まだ生きている所)で、
 * 地形とエンティティ(executeSolid)を、もう一度、法線用の描画先に描く。面の選択を使っているときだけ。
 */
@Mixin(LevelRenderer.class)
public abstract class NormalPassMixin {
    @Shadow @Final private GameRenderer gameRenderer;

    @Shadow
    protected abstract void executeSolid(ChunkSectionsToRender chunks, FeatureRenderDispatcher.PreparedFrame prepared, RenderPass pass);

    @Unique private static boolean cinema$logged;
    @Unique private static int cinema$previewLogs;
    @Unique private ChunkSectionsToRender cinema$chunks;
    @Unique private FeatureRenderDispatcher.PreparedFrame cinema$prepared;

    @Inject(method = "addMainPass", at = @At("HEAD"))
    private void cinema$grab(FrameGraphBuilder frame, FeatureRenderDispatcher.PreparedFrame prepared,
                             GpuBufferSlice terrainFog, ChunkSectionsToRender chunks, boolean flag, CallbackInfo ci) {
        cinema$chunks = chunks;
        cinema$prepared = prepared;
    }

    // シェーダーパック(Iris)を使っていないとき: フレームを実行した直後(カメラの行列が残っている間)に描く
    @Inject(method = "render", at = @At(value = "INVOKE",
            target = "Lcom/mojang/blaze3d/framegraph/FrameGraphBuilder;execute(Lcom/mojang/blaze3d/resource/GraphicsResourceAllocator;Lcom/mojang/blaze3d/framegraph/FrameGraphBuilder$Inspector;)V",
            shift = At.Shift.AFTER))
    private void cinema$normals(GraphicsResourceAllocator allocator, boolean renderOutline, CameraRenderState cameraState,
                                GpuBufferSlice terrainFog, Vector4f fogColor, boolean shouldRenderSky,
                                boolean consistentDepthRequired, CallbackInfo ci) {
        if (ShaderControl.inUse()) return;   // パックを使っているときは、Iris が仕上げたあと(下)に描く
        cinema$drawNormals();
        cinema$chunks = null;
        cinema$prepared = null;
    }

    // シェーダーパックを使っているとき: Iris が世界の描画を仕上げて(最後の合成のあと、パイプラインの差し替えが止まる)から、
    // 描いた世界の情報(PreparedFrame)を閉じる直前に描く。terrainTransformUBO など、描くのに要る行列は、描画の記録の中にあるので、行列を戻したあとでもよい
    @Inject(method = "render", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/feature/FeatureRenderDispatcher$PreparedFrame;close()V"))
    private void cinema$normalsAfterIris(GraphicsResourceAllocator allocator, boolean renderOutline, CameraRenderState cameraState,
                                         GpuBufferSlice terrainFog, Vector4f fogColor, boolean shouldRenderSky,
                                         boolean consistentDepthRequired, CallbackInfo ci) {
        if (ShaderControl.inUse()) cinema$drawNormals();
        cinema$chunks = null;
        cinema$prepared = null;
    }

    @Unique
    private void cinema$drawNormals() {
        ChunkSectionsToRender chunks = cinema$chunks;
        FeatureRenderDispatcher.PreparedFrame prepared = cinema$prepared;
        RenderPass pass = NormalBuffer.begin(gameRenderer.mainRenderTarget());   // 描かないときは、null
        if (net.kztmc.mc.cinema.ui.panel.CameraPreview.capturing() != null && cinema$previewLogs++ < 4) {
            Cinema.LOGGER.info("[Cinema][Preview] normal pass for the camera preview: started {}, chunks {}, prepared {}",
                    pass != null, chunks != null, prepared != null);
        }
        if (pass == null) return;
        boolean ok = false;
        try {
            if (chunks != null && prepared != null) {
                executeSolid(chunks, prepared, pass);
                // 半透明のエンティティ(スキンなど)。通常の透明度なら、半透明の段階で描かれる。
                // 「透明度の改善」(OIT)を使っているときは、別の段階で描かれる。OIT の最初の段(DEPTH_BOUNDS)は、アルファだけを書く
                // 軽いパイプラインで、同じ形(ポリゴン)を描くので、それを法線用に差し替えて使う
                boolean improved = gameRenderer.useImprovedTransparency();
                if (!improved) {
                    prepared.executeTranslucent(pass);
                    prepared.executeTranslucentAfterTerrain(pass);
                } else if (!NormalBuffer.oitFailed) {
                    try {
                        prepared.executeOit(OitStage.DEPTH_BOUNDS, pass);
                    } catch (RuntimeException e) {
                        NormalBuffer.failOit(e);   // 半透明だけ止める(不透明の分は、そのまま使う)
                    }
                }
                if (!cinema$logged) {
                    cinema$logged = true;
                    Cinema.LOGGER.info("[Cinema] face normal pass ran (improved transparency: {})", improved);
                }
                ok = true;
            }
        } catch (RuntimeException e) {
            NormalBuffer.fail(e);
        } finally {
            NormalBuffer.end(pass, ok);
        }
    }
}
