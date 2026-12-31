package net.kztmc.mc.cinema.mixin.world;

import java.util.Collection;
import net.kztmc.mc.cinema.compat.PreviewTerrain;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** New geometry was uploaded, so the preview batches of the region are outdated */
@Pseudo
@Mixin(targets = "net.caffeinemc.mods.sodium.client.render.chunk.region.RenderRegionManager", remap = false)
public abstract class PreviewSodiumUploadMixin {
    @Inject(method = "uploadResults(Lnet/caffeinemc/mods/sodium/client/render/chunk/region/RenderRegion;Ljava/util/Collection;Lnet/caffeinemc/mods/sodium/client/render/chunk/UniformBufferManager;)V",
            at = @At("HEAD"), require = 0, remap = false)
    private void cinema$uploaded(@Coerce Object region, Collection<?> results, @Coerce Object uniforms, CallbackInfo ci) {
        if (region instanceof PreviewTerrain.Region r) r.cinema$clearPreview();
    }
}
