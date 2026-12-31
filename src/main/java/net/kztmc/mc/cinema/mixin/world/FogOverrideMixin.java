package net.kztmc.mc.cinema.mixin.world;

import net.kztmc.mc.cinema.ui.panel.world.CustomSky;
import net.kztmc.mc.cinema.ui.panel.world.RenderSync;
import net.minecraft.client.Camera;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.fog.FogData;
import net.minecraft.client.renderer.fog.FogRenderer;
import net.minecraft.world.level.material.FogType;
import org.joml.Vector4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Fog on or off, and its scale.
 * Air: only changed here when it is not linked with Sodium Extra, whose setting is changed instead.
 * Water and lava: always changed here, since Sodium Extra does not cover them. Powder snow and the rest are left alone.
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
        if (type == FogType.ATMOSPHERIC) {   // Match the fog to the sky image, so the edge of the render distance does not stand out
            Vector4f skyFog = CustomSky.fogColor();
            if (skyFog != null) cir.getReturnValue().color.set(skyFog);
        }
        boolean liquid = type == FogType.WATER || type == FogType.LAVA;
        boolean ownAir = type == FogType.ATMOSPHERIC && RenderSync.ownFogActive();
        // When linked, Sodium Extra handles the render distance fog but not the environmental one, such as in the Nether
        boolean linkedAir = type == FogType.ATMOSPHERIC && !ownAir && RenderSync.fogLinked();
        if (!liquid && !ownAir && !linkedAir) return;
        boolean on = ownAir ? RenderSync.ownFogOn : RenderSync.fogOn();
        float scale = ownAir ? RenderSync.ownFogScale : RenderSync.fogScale();
        if (!ownAir && on && scale == 1f) return;
        FogData fog = cir.getReturnValue();
        boolean renderToo = !linkedAir;   // Also change the render distance fog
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
