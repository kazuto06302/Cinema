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

/** Keeps the visibility graph of the main view during a camera capture and only filters it by the camera frustum */
@Mixin(SectionOcclusionGraph.class)
public abstract class PreviewOcclusionMixin {
    @Shadow public abstract void updateLoadedChunks(LongOpenHashSet added, LongOpenHashSet removed);

    @Shadow public abstract void updateEmptySections(LongOpenHashSet added, LongOpenHashSet removed);

    @Shadow private ViewArea viewArea;

    /** How many sections without a mesh one capture may request, closest first. The next capture continues from there */
    @Unique private static final int CINEMA_COMPILE_AT_ONCE = 256;

    // Without Sodium: the vanilla list only has sections visible from the player, so terrain behind walls or hills would be
    // missing in the capture.
    // Collect every section in the frustum instead, including ones without a mesh, so they get compiled.
    @Inject(method = "addSectionsInFrustum", at = @At("HEAD"), cancellable = true)
    private void cinema$allSections(Frustum frustum, List<SectionRenderDispatcher.RenderSection> visible,
                                    List<SectionRenderDispatcher.RenderSection> nearby, CallbackInfo ci) {
        if (CameraPreview.capturing() == null || LinkedMods.SODIUM || viewArea == null) return;
        Vec3 eye = new Vec3(frustum.getCamX(), frustum.getCamY(), frustum.getCamZ());
        List<SectionRenderDispatcher.RenderSection> found = new ArrayList<>();
        for (SectionRenderDispatcher.RenderSection s : ((ViewAreaAccessor) viewArea).cinema$sections()) {
            if (frustum.isVisible(s.getBoundingBox())) found.add(s);
        }
        // Closest first. Translucent terrain is drawn in the reverse order
        found.sort(Comparator.comparingDouble(s -> s.getBoundingBox().getCenter().distanceToSqr(eye)));
        int uncompiled = 0;
        for (SectionRenderDispatcher.RenderSection s : found) {
            if (s.getSectionMesh() == CompiledSectionMesh.UNCOMPILED && ++uncompiled > CINEMA_COMPILE_AT_ONCE) continue;
            visible.add(s);
            if (s.getBoundingBox().distanceToSqr(eye) < 32.0 * 32.0) nearby.add(s);
        }
        ci.cancel();
    }

    // These notifications are only given once, so apply them before canceling
    @Inject(method = "update", at = @At("HEAD"), cancellable = true)
    private void cinema$keepGraph(CameraRenderState camera, int viewDistance, ChunkLoadingRenderState chunks, CallbackInfo ci) {
        if (CameraPreview.capturing() == null) return;
        updateLoadedChunks(chunks.addedLoadedChunks, chunks.removedLoadedChunks);
        updateEmptySections(chunks.addedEmptySections, chunks.removedEmptySections);
        ci.cancel();
    }

    // Always filter by the camera, without consuming the pending update of the main view
    @Inject(method = "consumeFrustumUpdate", at = @At("HEAD"), cancellable = true)
    private void cinema$alwaysCull(CallbackInfoReturnable<Boolean> cir) {
        if (CameraPreview.capturing() != null) cir.setReturnValue(true);
    }

    // The full update reads the camera later on another thread, but a capture changes the same object.
    // Pass a copy, or the main view would be computed from the placed camera and lose terrain
    @ModifyVariable(method = "scheduleFullUpdate", at = @At("HEAD"), argsOnly = true)
    private CameraRenderState cinema$snapshotCamera(CameraRenderState camera) {
        CameraRenderState copy = new CameraRenderState();
        copy.pos = camera.pos;
        copy.blockPos = camera.blockPos.immutable();
        copy.smartCull = camera.smartCull;
        return copy;
    }
}
