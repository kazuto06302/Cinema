package net.kztmc.mc.cinema.mixin.world;

import net.kztmc.mc.cinema.npc.NpcData;
import net.kztmc.mc.cinema.ui.panel.CameraPreview;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.SkyRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** The dark void below the horizon depends on the eye height of the player. Use the height of the camera during a capture */
@Mixin(SkyRenderer.class)
public abstract class PreviewSkyMixin {
    @Inject(method = "shouldRenderDarkDisc", at = @At("HEAD"), cancellable = true)
    private void cinema$byCameraHeight(float partialTick, ClientLevel level, CallbackInfoReturnable<Boolean> cir) {
        NpcData d = CameraPreview.capturing();
        if (d != null) cir.setReturnValue(d.y() < level.getLevelData().getHorizonHeight(level));
    }
}
