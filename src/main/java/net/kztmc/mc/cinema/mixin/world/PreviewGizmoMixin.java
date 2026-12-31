package net.kztmc.mc.cinema.mixin.world;

import java.util.List;
import net.kztmc.mc.cinema.ui.panel.CameraPreview;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.gizmos.SimpleGizmoCollector;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * Hides debug gizmos such as F3+B and F3+G in camera captures. They are taken out and dropped, or the main screen would draw them
 * twice
 */
@Mixin(LevelRenderer.class)
public abstract class PreviewGizmoMixin {
    @Redirect(method = "finalizeGizmoCollection", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/gizmos/SimpleGizmoCollector;drainGizmos()Ljava/util/List;"))
    private List<SimpleGizmoCollector.GizmoInstance> cinema$dropWhileCapturing(SimpleGizmoCollector collector) {
        List<SimpleGizmoCollector.GizmoInstance> gizmos = collector.drainGizmos();
        return CameraPreview.capturing() != null ? List.of() : gizmos;
    }
}
