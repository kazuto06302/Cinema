package net.kztmc.mc.cinema.mixin.world;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.renderpearl.api.commands.RenderPass;
import net.kztmc.mc.cinema.ui.panel.world.CustomSky;
import net.minecraft.client.Camera;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.SkyRenderer;
import net.minecraft.client.renderer.state.level.SkyRenderState;
import net.minecraft.world.level.MoonPhase;
import org.joml.Vector3fc;
import org.joml.Vector4fc;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * ワールドパネルの「空」: 空を、自分の画像に差し替える。
 * バニラの空の描画(空色の円盤・日の出日の入り・太陽・月・星・奈落の面・Endの空とフラッシュ)を、差し替え中はやめて、
 * 空色の円盤(End では End の空)があった所に、画像を出す。パスの作り方・後始末は、バニラのまま。
 * 描画のメソッドが、ほかのMod(シェーダーなど)に差し替えられていても、起動できなくならないよう、require = 0 にしている。
 * Iris のシェーダーパックを使っている間は、CustomSky.active() が false なので、バニラ・Iris の描画には、何も手を出さない。
 */
@Mixin(value = SkyRenderer.class, priority = 1500)   // Iris・Sodium(既定の 1000)の差し込みより、あとに適用する
public abstract class CustomSkySwapMixin {
    /** 描画パスの外で、画像を読んでおく */
    @Inject(method = "extractRenderState", at = @At("HEAD"), require = 0)
    private void cinema$prepare(ClientLevel level, float partialTick, Camera camera, SkyRenderState state, CallbackInfo ci) {
        CustomSky.prepare();
    }

    @Inject(method = "renderSkyDisc", at = @At("HEAD"), cancellable = true, require = 0)
    private void cinema$swapDisc(RenderPass pass, Vector3fc skyColor, CallbackInfo ci) {
        if (!CustomSky.active()) return;
        CustomSky.draw(pass);
        ci.cancel();
    }

    @Inject(method = "renderEndSky", at = @At("HEAD"), cancellable = true, require = 0)
    private void cinema$swapEndSky(RenderPass pass, CallbackInfo ci) {
        if (!CustomSky.active()) return;
        CustomSky.draw(pass);
        ci.cancel();
    }

    @Inject(method = "renderSunriseAndSunset", at = @At("HEAD"), cancellable = true, require = 0)
    private void cinema$noSunrise(RenderPass pass, PoseStack poseStack, float sunAngle, Vector4fc color, CallbackInfo ci) {
        if (CustomSky.active()) ci.cancel();
    }

    @Inject(method = "renderSunMoonAndStars", at = @At("HEAD"), cancellable = true, require = 0)
    private void cinema$noCelestials(RenderPass pass, PoseStack poseStack, float sunAngle, float moonAngle, float starAngle,
                                     MoonPhase moonPhase, float rainBrightness, float starBrightness, CallbackInfo ci) {
        if (CustomSky.active()) ci.cancel();
    }

    @Inject(method = "renderDarkDisc", at = @At("HEAD"), cancellable = true, require = 0)
    private void cinema$noDarkDisc(RenderPass pass, CallbackInfo ci) {
        if (CustomSky.active()) ci.cancel();
    }

    @Inject(method = "renderEndFlash", at = @At("HEAD"), cancellable = true, require = 0)
    private void cinema$noEndFlash(RenderPass pass, PoseStack poseStack, float intensity, float xAngle, float yAngle, CallbackInfo ci) {
        if (CustomSky.active()) ci.cancel();
    }
}
