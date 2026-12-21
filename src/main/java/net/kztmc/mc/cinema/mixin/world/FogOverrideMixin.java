package net.kztmc.mc.cinema.mixin.world;

import net.kztmc.mc.cinema.ui.panel.world.RenderSync;
import net.minecraft.client.Camera;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.fog.FogData;
import net.minecraft.client.renderer.fog.FogRenderer;
import net.minecraft.world.level.material.FogType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * フォグの、オン/オフと倍率。ワールドパネルの1つの設定で、全部のフォグを担う。
 * 空気中のフォグ(オーバーワールド・ネザー・エンド): Sodium Extra と連動していないときだけ、ここで変える(連動しているときは、あちらの設定を書き換える)。
 * 水の中・溶岩の中: Sodium Extra は触れないので、連動の有無にかかわらず、ここで変える。粉雪の中などは、触れない。
 */
@Mixin(FogRenderer.class)
public abstract class FogOverrideMixin {
    @Shadow
    private FogType getFogType(Camera camera) {
        throw new AssertionError();
    }

    @Inject(method = "setupFog", at = @At("RETURN"))
    private void cinema$override(Camera camera, int renderDistanceInChunks, DeltaTracker deltaTracker, float darkenWorldAmount,
                                 ClientLevel level, CallbackInfoReturnable<FogData> cir) {
        FogType type = this.getFogType(camera);
        if (type == FogType.ATMOSPHERIC) {   // 空を画像に替えているときは、霧の色も画像に合わせる(描画距離の端が、白く浮かないように)
            org.joml.Vector4f skyFog = net.kztmc.mc.cinema.ui.panel.world.CustomSky.fogColor();
            if (skyFog != null) cir.getReturnValue().color.set(skyFog);
        }
        boolean liquid = type == FogType.WATER || type == FogType.LAVA;
        boolean ownAir = type == FogType.ATMOSPHERIC && RenderSync.ownFogActive();
        // Sodium Extra と連動中の空気中のフォグ: 描画距離のフォグは、あちらが変える。ネザーなどの「環境のフォグ」は、あちらが触れないので、こちらで変える
        boolean linkedAir = type == FogType.ATMOSPHERIC && !ownAir && RenderSync.fogLinked();
        if (!liquid && !ownAir && !linkedAir) return;
        boolean on = ownAir ? RenderSync.ownFogOn : RenderSync.fogOn();
        float scale = ownAir ? RenderSync.ownFogScale : RenderSync.fogScale();
        if (!ownAir && on && scale == 1f) return;
        FogData fog = cir.getReturnValue();
        boolean renderToo = !linkedAir;   // 描画距離のフォグも変えるか
        if (!on) {
            if (renderToo) {
                fog.renderDistanceStart = Float.MAX_VALUE;
                fog.renderDistanceEnd = Float.MAX_VALUE;
            }
            fog.environmentalStart = Float.MAX_VALUE;
            fog.environmentalEnd = Float.MAX_VALUE;
            return;
        }
        if (renderToo) {
            fog.renderDistanceStart *= scale;
            fog.renderDistanceEnd *= scale;
        }
        fog.environmentalStart *= scale;
        fog.environmentalEnd *= scale;
    }
}
