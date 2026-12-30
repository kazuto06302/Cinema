package net.kztmc.mc.cinema.mixin.world;

import java.util.List;
import net.kztmc.mc.cinema.ui.panel.CameraPreview;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.gizmos.SimpleGizmoCollector;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * カメラのプレビューと書き出しの撮影中は、マイクラの Gizmos(F3+B の当たり判定、F3+G のチャンクの境目などのデバッグ表示)を描かない。
 * 溜まったぶんは取り出して捨てる(残すと、次の本画面で二重に描かれる)。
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
