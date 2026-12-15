package net.kztmc.mc.cinema.mixin.world;

import net.kztmc.mc.cinema.ui.panel.CameraPreview;
import net.minecraft.client.renderer.CloudRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 雲は、1フレーム分の共有バッファ(視点からのずれ)に書いてから描く。撮影でも同じバッファに書くと、
 * まだ描かれていない本来の画面の雲が、撮影用の位置で描かれて小刻みに動く。
 * 撮影の雲の準備の前に、バッファを1つ進めて(フレームの終わりと同じ操作)、撮影用に別のバッファを使わせる。
 */
@Mixin(CloudRenderer.class)
public abstract class PreviewCloudMixin {
    @Inject(method = "prepare(ILnet/minecraft/client/CloudStatus;FILnet/minecraft/world/phys/Vec3;JF)V", at = @At("HEAD"))
    private void cinema$ownBuffer(CallbackInfo ci) {
        if (CameraPreview.capturing() != null) ((CloudRenderer) (Object) this).endFrame();
    }
}
