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
        boolean liquid = type == FogType.WATER || type == FogType.LAVA;
        if (!liquid && !(type == FogType.ATMOSPHERIC && RenderSync.ownFogActive())) return;
        boolean on = liquid ? RenderSync.fogOn() : RenderSync.ownFogOn;
        float scale = liquid ? RenderSync.fogScale() : RenderSync.ownFogScale;
        if (liquid && on && scale == 1f) return;
        FogData fog = cir.getReturnValue();
        if (!on) {
            fog.renderDistanceStart = Float.MAX_VALUE;
            fog.renderDistanceEnd = Float.MAX_VALUE;
            fog.environmentalStart = Float.MAX_VALUE;
            fog.environmentalEnd = Float.MAX_VALUE;
            return;
        }
        fog.renderDistanceStart *= scale;
        fog.renderDistanceEnd *= scale;
        fog.environmentalStart *= scale;
        fog.environmentalEnd *= scale;
    }
}
