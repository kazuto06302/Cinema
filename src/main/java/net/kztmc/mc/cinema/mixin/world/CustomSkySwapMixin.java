package net.kztmc.mc.cinema.mixin.world;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.renderpearl.api.commands.RenderPass;
import net.kztmc.mc.cinema.ui.panel.world.CustomSky;
import net.minecraft.client.Camera;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.SkyRenderer;
import net.minecraft.client.renderer.state.level.SkyRenderState;
import net.minecraft.world.level.MoonPhase;
import net.minecraft.world.level.dimension.DimensionType;
import org.joml.Vector3fc;
import org.joml.Vector4fc;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Replaces the vanilla sky (disc, sunrise, sun, moon, stars, void, End sky) with an image, inside the vanilla pass.
 * With a shader pack the vanilla sky is kept, and the image is only drawn on top of it at the end.
 * require = 0: the game must still start if another mod replaced these methods.
 */
@Mixin(value = SkyRenderer.class, priority = 1500)   // Apply after Iris and Sodium, which use the default of 1000
public abstract class CustomSkySwapMixin {
    /**
     * Vanilla skips the sky pass in dimensions without a sky, such as the Nether.
     * Switch the type to END only while an image is shown. renderEndSky above then draws the image.
     * RETURN covers every return, including the early one for NONE.
     */
    @Inject(method = "extractRenderState", at = @At("RETURN"), require = 0)
    private void cinema$forceSky(ClientLevel level, float partialTick, Camera camera, SkyRenderState state, CallbackInfo ci) {
        boolean force = state.skybox == DimensionType.Skybox.NONE && CustomSky.active();
        CustomSky.setForced(force);
        if (force) state.skybox = DimensionType.Skybox.END;
    }

    /** Load the image outside of the render pass */
    @Inject(method = "extractRenderState", at = @At("HEAD"), require = 0)
    private void cinema$prepare(ClientLevel level, float partialTick, Camera camera, SkyRenderState state, CallbackInfo ci) {
        CustomSky.prepare();
    }

    @Inject(method = "renderSkyDisc", at = @At("HEAD"), cancellable = true, require = 0)
    private void cinema$swapDisc(RenderPass pass, Vector3fc skyColor, CallbackInfo ci) {
        if (!CustomSky.replacing()) return;
        CustomSky.draw(pass);
        ci.cancel();
    }

    @Inject(method = "renderEndSky", at = @At("HEAD"), cancellable = true, require = 0)
    private void cinema$swapEndSky(RenderPass pass, CallbackInfo ci) {
        // When the pass was forced for a dimension without a sky, replace it even with a shader pack, so the End sky does not
        // show
        if (!CustomSky.replacing() && !CustomSky.forced()) return;
        CustomSky.draw(pass);
        ci.cancel();
    }

    @Inject(method = "renderSunriseAndSunset", at = @At("HEAD"), cancellable = true, require = 0)
    private void cinema$noSunrise(RenderPass pass, PoseStack poseStack, float sunAngle, Vector4fc color, CallbackInfo ci) {
        if (CustomSky.replacing()) ci.cancel();
    }

    @Inject(method = "renderSunMoonAndStars", at = @At("HEAD"), cancellable = true, require = 0)
    private void cinema$noCelestials(RenderPass pass, PoseStack poseStack, float sunAngle, float moonAngle, float starAngle,
                                     MoonPhase moonPhase, float rainBrightness, float starBrightness, CallbackInfo ci) {
        if (CustomSky.replacing()) ci.cancel();
    }

    @Inject(method = "renderDarkDisc", at = @At("HEAD"), cancellable = true, require = 0)
    private void cinema$noDarkDisc(RenderPass pass, CallbackInfo ci) {
        if (CustomSky.replacing()) ci.cancel();
    }

    @Inject(method = "renderEndFlash", at = @At("HEAD"), cancellable = true, require = 0)
    private void cinema$noEndFlash(RenderPass pass, PoseStack poseStack, float intensity, float xAngle, float yAngle, CallbackInfo ci) {
        if (CustomSky.replacing()) ci.cancel();
    }

    // ---- With a shader pack: draw on top of its sky ----
    @Inject(method = "renderSunMoonAndStars", at = @At("TAIL"), require = 0)
    private void cinema$overlayCelestials(RenderPass pass, PoseStack poseStack, float sunAngle, float moonAngle, float starAngle,
                                          MoonPhase moonPhase, float rainBrightness, float starBrightness, CallbackInfo ci) {
        if (CustomSky.overlaying()) CustomSky.draw(pass);
    }

    @Inject(method = "renderEndSky", at = @At("TAIL"), require = 0)
    private void cinema$overlayEndSky(RenderPass pass, CallbackInfo ci) {
        if (CustomSky.overlaying()) CustomSky.draw(pass);
    }
}
