package net.kztmc.mc.cinema.mixin.world;

import net.kztmc.mc.cinema.npc.NpcData;
import net.kztmc.mc.cinema.ui.panel.CameraPreview;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.SkyRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** 奈落の空(地平線より下にいるときの黒い面)は、バニラではプレイヤーの目の高さで決まる。撮影中は、定点カメラの高さで決める。 */
@Mixin(SkyRenderer.class)
public abstract class PreviewSkyMixin {
    @Inject(method = "shouldRenderDarkDisc", at = @At("HEAD"), cancellable = true)
    private void cinema$byCameraHeight(float partialTick, ClientLevel level, CallbackInfoReturnable<Boolean> cir) {
        NpcData d = CameraPreview.capturing();
        if (d != null) cir.setReturnValue(d.y() < level.getLevelData().getHorizonHeight(level));
    }
}
