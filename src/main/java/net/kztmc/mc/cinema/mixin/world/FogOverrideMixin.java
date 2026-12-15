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
 * フォグの、オン/オフと倍率(Sodium Extra と連動していないときだけ。連動しているときは、あちらの設定を書き換える)。
 * 水・溶岩・粉雪の中などの、特別なフォグには触れない(Sodium Extra の「フォグの距離」と同じ範囲)。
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
        if (!RenderSync.ownFogActive() || this.getFogType(camera) != FogType.ATMOSPHERIC) return;
        FogData fog = cir.getReturnValue();
        if (!RenderSync.ownFogOn) {
            fog.renderDistanceStart = Float.MAX_VALUE;
            fog.renderDistanceEnd = Float.MAX_VALUE;
            fog.environmentalStart = Float.MAX_VALUE;
            fog.environmentalEnd = Float.MAX_VALUE;
            return;
        }
        float scale = RenderSync.ownFogScale;
        fog.renderDistanceStart *= scale;
        fog.renderDistanceEnd *= scale;
        fog.environmentalStart *= scale;
        fog.environmentalEnd *= scale;
    }
}
