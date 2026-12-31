package net.kztmc.mc.cinema.mixin.world;

import net.kztmc.mc.cinema.ui.CinemaScreen;
import net.kztmc.mc.cinema.ui.panel.CameraPreview;
import net.kztmc.mc.cinema.ui.panel.SideBlur;
import net.kztmc.mc.cinema.ui.panel.world.ColorGrade;
import net.kztmc.mc.cinema.ui.panel.world.FaceOverlay;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 世界を描き終わって(Iris のパックも通って)から、手(3D の HUD)を描く前に、面ごとの黒を重ねる。
 * 手を描くときに深度が消されるので、それより前でないと、世界の深度が残っていない。
 * レベルを描く renderLevel の中なので、本画面にも、カメラのプレビュー(描画先を差し替えて renderLevel を呼ぶ)にも、効く。
 */
@Mixin(GameRenderer.class)
public abstract class FaceOverlayMixin {
    @Inject(method = "renderLevel", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/GameRenderer;render3dHud(Lnet/minecraft/client/renderer/state/level/CameraRenderState;Lnet/minecraft/client/renderer/state/level/PlayerRenderState;Lnet/minecraft/client/renderer/state/OptionsRenderState;Z)V"))
    private void cinema$faceOverlay(CallbackInfo ci) {
        FaceOverlay.apply(((GameRenderer) (Object) this).mainRenderTarget());
        net.kztmc.mc.cinema.entity.RimPass.blit((GameRenderer) (Object) this);   // リムライト(色の調整が、縁にもかかるように、先に重ねる)
        // 自分の画像の空(シェーダー使用中): パックの加工を受けていない画像を描き直す(色調整は、かける)
        net.kztmc.mc.cinema.ui.panel.world.SkyKey.apply(((GameRenderer) (Object) this).mainRenderTarget(), false);
        ColorGrade.apply(((GameRenderer) (Object) this).mainRenderTarget());   // 画面全体の色の調整(面の黒・明るさのあと)
        net.kztmc.mc.cinema.ui.panel.TerrainMask.finish();   // cut の地形だけの撮影
        // 単色の空(シェーダー使用中): 色調整のあとに塗って、指定どおりの色にする
        net.kztmc.mc.cinema.ui.panel.world.SkyKey.apply(((GameRenderer) (Object) this).mainRenderTarget(), true);
        // 編集画面の右側のぼかし(右パネルがないとき)。カメラの撮影には、かけない
        if (Minecraft.getInstance().gui.screen() instanceof CinemaScreen screen && CameraPreview.capturing() == null
                && screen.idleAmount() > 0f) {
            SideBlur.apply(((GameRenderer) (Object) this).mainRenderTarget(),
                    screen.idleBlurLeft(), screen.idleBlurFeather(), screen.idleAmount());
        }
    }
}
