package net.kztmc.mc.cinema.mixin.world;

import java.util.Map;
import net.kztmc.mc.cinema.compat.PreviewTerrain;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Adds the preview's own render list and batches to RenderRegion (PreviewTerrain).
 * Batches contain buffer locations, so they are cleared whenever the geometry moves.
 */
@Pseudo
@Mixin(targets = "net.caffeinemc.mods.sodium.client.render.chunk.region.RenderRegion", remap = false)
public abstract class PreviewSodiumRegionMixin implements PreviewTerrain.Region {
    @Unique private Object cinema$list;
    @Unique private Map<Object, Object> cinema$batches;

    @Inject(method = "getRenderList", at = @At("HEAD"), cancellable = true, require = 0, remap = false)
    private void cinema$ownList(CallbackInfoReturnable<Object> cir) {
        if (!PreviewTerrain.ownList()) return;
        if (cinema$list == null) cinema$list = PreviewTerrain.createList(this);
        cir.setReturnValue(cinema$list);
    }

    @Inject(method = "getCachedBatch", at = @At("HEAD"), cancellable = true, require = 0, remap = false)
    private void cinema$ownBatch(@Coerce Object pass, CallbackInfoReturnable<Object> cir) {
        if (!PreviewTerrain.ownBatches()) return;
        if (cinema$batches == null) cinema$batches = PreviewTerrain.createBatchMap();
        Object batch = cinema$batches.get(pass);
        if (batch == null) {
            batch = PreviewTerrain.createBatch();
            cinema$batches.put(pass, batch);
        }
        cir.setReturnValue(batch);
    }

    // The lists of the preview changed, so clear only its own batches. The main ones stay valid
    @Inject(method = "clearAllCachedBatches", at = @At("HEAD"), cancellable = true, require = 0, remap = false)
    private void cinema$clearOwn(CallbackInfo ci) {
        if (!PreviewTerrain.ownBatches()) return;
        cinema$clearPreview();
        ci.cancel();
    }

    @Inject(method = "clearCachedBatchFor", at = @At("HEAD"), cancellable = true, require = 0, remap = false)
    private void cinema$clearOwnPass(@Coerce Object pass, CallbackInfo ci) {
        if (!PreviewTerrain.ownBatches()) return;
        Object batch = cinema$batches == null ? null : cinema$batches.get(pass);
        if (batch != null) PreviewTerrain.clearBatch(batch);
        ci.cancel();
    }

    @Inject(method = {"onGeometryBufferChange", "onIndexBufferChange", "onGeometrySegmentChange", "onIndexSegmentChange", "removeSection"},
            at = @At("HEAD"), require = 0, remap = false)
    private void cinema$moved(CallbackInfo ci) {
        cinema$clearPreview();
    }

    @Inject(method = "delete", at = @At("HEAD"), require = 0, remap = false)
    private void cinema$delete(CallbackInfo ci) {
        if (cinema$batches == null) return;
        for (Object batch : cinema$batches.values()) PreviewTerrain.deleteBatch(batch);
        cinema$batches = null;
    }

    @Override
    public void cinema$clearPreview() {
        if (cinema$batches == null) return;
        for (Object batch : cinema$batches.values()) PreviewTerrain.clearBatch(batch);
    }
}
