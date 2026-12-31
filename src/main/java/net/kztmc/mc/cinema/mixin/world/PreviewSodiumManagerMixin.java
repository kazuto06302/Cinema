package net.kztmc.mc.cinema.mixin.world;

import net.kztmc.mc.cinema.compat.PreviewTerrain;
import net.kztmc.mc.cinema.ui.panel.CameraPreview;
import net.minecraft.client.Camera;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Stops Sodium from recomputing, rebuilding and resorting for the camera view, which would make the main screen flicker.
 * Only the render lists are built for the capture, by PreviewTerrain or by Sodium. SodiumIsolation restores the state.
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

    @Inject(method = "finalizeRenderLists", at = @At("HEAD"), cancellable = true, require = 0, remap = false)
    private void cinema$ownLists(Camera camera, @Coerce Object viewport, @Coerce Object fog, boolean immediately, CallbackInfo ci) {
        if (CameraPreview.capturing() != null && PreviewTerrain.buildLists(this, camera, viewport, fog)) ci.cancel();
    }

    @Inject(method = "finalizeRenderLists", at = @At("RETURN"), require = 0, remap = false)
    private void cinema$builtLists(CallbackInfo ci) {
        if (CameraPreview.capturing() != null) PreviewTerrain.builtByOldWay(this);
    }

    // The terrain changed, so visibility may have to be computed again
    @Inject(method = "markGraphDirty", at = @At("HEAD"), require = 0, remap = false)
    private void cinema$graphChanged(CallbackInfo ci) {
        PreviewTerrain.terrainChanged();
    }

    @Inject(method = "updateSectionInfo", at = @At("RETURN"), require = 0, remap = false)
    private void cinema$sectionChanged(CallbackInfoReturnable<Integer> cir) {
        if (cir.getReturnValueI() != 0) PreviewTerrain.terrainChanged();
    }
}
