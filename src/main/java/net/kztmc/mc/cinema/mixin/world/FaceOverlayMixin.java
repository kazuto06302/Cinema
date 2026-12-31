package net.kztmc.mc.cinema.mixin.world;

import net.kztmc.mc.cinema.entity.RimPass;
import net.kztmc.mc.cinema.ui.CinemaScreen;
import net.kztmc.mc.cinema.ui.panel.CameraPreview;
import net.kztmc.mc.cinema.ui.panel.SideBlur;
import net.kztmc.mc.cinema.ui.panel.TerrainMask;
import net.kztmc.mc.cinema.ui.panel.world.ColorGrade;
import net.kztmc.mc.cinema.ui.panel.world.FaceOverlay;
import net.kztmc.mc.cinema.ui.panel.world.SkyKey;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Draws the overlays after the world, including the Iris passes, and before the hand, because drawing the hand clears the depth.
 * It is inside renderLevel, so it covers both the main screen and the camera captures.
 */
@Mixin(GameRenderer.class)
public abstract class FaceOverlayMixin {
    @Inject(method = "renderLevel", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/GameRenderer;render3dHud(Lnet/minecraft/client/renderer/state/level/CameraRenderState;Lnet/minecraft/client/renderer/state/level/PlayerRenderState;Lnet/minecraft/client/renderer/state/OptionsRenderState;Z)V"))
    private void cinema$faceOverlay(CallbackInfo ci) {
        FaceOverlay.apply(((GameRenderer) (Object) this).mainRenderTarget());
        RimPass.blit((GameRenderer) (Object) this);   // Before the color grading, so the rim is graded too
        // The custom sky with a shader pack, drawn without the effects of the pack but with color grading
        SkyKey.apply(((GameRenderer) (Object) this).mainRenderTarget(), false);
        ColorGrade.apply(((GameRenderer) (Object) this).mainRenderTarget());
        TerrainMask.finish();
        // A solid sky comes after the color grading, to keep its exact color
        SkyKey.apply(((GameRenderer) (Object) this).mainRenderTarget(), true);
        // Blur on the right side of the editor, not in camera captures
        if (Minecraft.getInstance().gui.screen() instanceof CinemaScreen screen && CameraPreview.capturing() == null
                && screen.idleAmount() > 0f) {
            SideBlur.apply(((GameRenderer) (Object) this).mainRenderTarget(),
                    screen.idleBlurLeft(), screen.idleBlurFeather(), screen.idleAmount());
        }
    }
}
