package net.kztmc.mc.cinema.mixin.world;

import com.mojang.blaze3d.framegraph.FrameGraphBuilder;
import com.mojang.blaze3d.resource.GraphicsResourceAllocator;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.textures.GpuSampler;
import net.kztmc.mc.cinema.Cinema;
import net.kztmc.mc.cinema.ui.panel.CameraPreview;
import net.kztmc.mc.cinema.ui.panel.world.GlassLayer;
import net.kztmc.mc.cinema.ui.panel.world.NormalBuffer;
import net.kztmc.mc.cinema.ui.panel.world.RenderToggles;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.chunk.ChunkSectionLayerGroup;
import net.minecraft.client.renderer.chunk.ChunkSectionsToRender;
import net.minecraft.client.renderer.feature.FeatureRenderDispatcher;
import net.minecraft.client.renderer.oit.OitStage;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.client.resources.model.sprite.AtlasManager;
import net.minecraft.data.AtlasIds;
import org.joml.Vector4f;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Draws the terrain and entities again right after the vanilla frame graph, while PreparedFrame and the terrain data are still
 * valid.
 * Used for the face normals (NormalBuffer) and for translucent things over the sky (GlassLayer).
 */
@Mixin(LevelRenderer.class)
public abstract class NormalPassMixin {
    @Shadow @Final private GameRenderer gameRenderer;

    @Shadow
    protected abstract void executeSolid(ChunkSectionsToRender chunks, FeatureRenderDispatcher.PreparedFrame prepared, RenderPass pass);

    @Shadow @Final private AtlasManager atlasManager;
    @Shadow private GpuSampler chunkLayerSampler;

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

    // Runs right after the frame, while the camera matrix and the Iris state are still set. executeSolid crashes once Iris has
    // finished
    @Inject(method = "render", at = @At(value = "INVOKE",
            target = "Lcom/mojang/blaze3d/framegraph/FrameGraphBuilder;execute(Lcom/mojang/blaze3d/resource/GraphicsResourceAllocator;Lcom/mojang/blaze3d/framegraph/FrameGraphBuilder$Inspector;)V",
            shift = At.Shift.AFTER))
    private void cinema$normals(GraphicsResourceAllocator allocator, boolean renderOutline, CameraRenderState cameraState,
                                GpuBufferSlice terrainFog, Vector4f fogColor, boolean shouldRenderSky,
                                boolean consistentDepthRequired, CallbackInfo ci) {
        cinema$drawNormals();
        cinema$drawGlass();
        cinema$chunks = null;
        cinema$prepared = null;
    }

    @Unique
    private void cinema$drawGlass() {
        ChunkSectionsToRender chunks = cinema$chunks;
        FeatureRenderDispatcher.PreparedFrame prepared = cinema$prepared;
        if (chunks == null || prepared == null) return;
        GlassLayer.draw(
                // Improved transparency draws translucent things in separate passes, so it is not supported here. Captures turn
                // it off
                gameRenderer.useImprovedTransparency() ? null : gameRenderer.mainRenderTarget(), pass -> {
            if (cinema$blocksOn()) cinema$terrain(chunks, ChunkSectionLayerGroup.OPAQUE, pass);
            prepared.executeSolid(pass);
        }, pass -> {
            // In the same order as on screen. executeClassicTransparency would also draw weather and clouds and trigger Iris
            prepared.executeTranslucent(pass);   // Skins, faded NPCs and so on
            if (cinema$blocksOn()) cinema$terrain(chunks, ChunkSectionLayerGroup.TRANSLUCENT, pass);
            prepared.executeTranslucentAfterTerrain(pass);
            prepared.executeAlwaysOnTop(pass);   // Editor lines and so on
        });
    }

    @Unique
    private static boolean cinema$blocksOn() {
        return RenderToggles.isOn(RenderToggles.Item.BLOCKS);
    }

    @Unique
    private void cinema$terrain(ChunkSectionsToRender chunks, ChunkSectionLayerGroup group, RenderPass pass) {
        chunks.renderGroup(group, pass, chunkLayerSampler,
                atlasManager.getAtlasOrThrow(AtlasIds.BLOCKS).getTextureView(), false);
    }

    @Unique
    private void cinema$drawNormals() {
        ChunkSectionsToRender chunks = cinema$chunks;
        FeatureRenderDispatcher.PreparedFrame prepared = cinema$prepared;
        RenderPass pass = NormalBuffer.begin(gameRenderer.mainRenderTarget());   // Null if the normals are not needed
        if (CameraPreview.capturing() != null && cinema$previewLogs++ < 4) {
            Cinema.LOGGER.info("[Cinema][Preview] normal pass for the camera preview: started {}, chunks {}, prepared {}",
                    pass != null, chunks != null, prepared != null);
        }
        if (pass == null) return;
        boolean ok = false;
        try {
            if (chunks != null && prepared != null) {
                executeSolid(chunks, prepared, pass);
                // Translucent entities such as skins.
                // With improved transparency (OIT) they are drawn in another stage. Its first pass, DEPTH_BOUNDS, is a cheap one
                // with the same geometry, so its pipelines are swapped for the normals.
                boolean improved = gameRenderer.useImprovedTransparency();
                if (!improved) {
                    prepared.executeTranslucent(pass);
                    prepared.executeTranslucentAfterTerrain(pass);
                } else if (!NormalBuffer.oitFailed) {
                    try {
                        prepared.executeOit(OitStage.DEPTH_BOUNDS, pass);
                    } catch (RuntimeException e) {
                        NormalBuffer.failOit(e);   // Only the translucent part is turned off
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
