package net.kztmc.mc.cinema.mixin.world;

import net.kztmc.mc.cinema.ui.panel.world.ClientOverrides;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LightmapRenderStateExtractor;
import net.minecraft.client.renderer.state.LightmapRenderState;
import org.joml.Vector3f;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Replaces the brightness of the game settings. Up to 1 it is the same setting. Above that, the light of places without any light
 * rises, until everything is fully lit at ClientOverrides.BRIGHT_MAX.
 */
@Mixin(LightmapRenderStateExtractor.class)
public abstract class LightmapBrightMixin {
    @Shadow private boolean needsUpdate;
    @Shadow @Final private Minecraft minecraft;
    @Unique private float cinema$last = ClientOverrides.BRIGHT_GAME;

    @Inject(method = "extract", at = @At("HEAD"))
    private void cinema$changed(LightmapRenderState state, float partial, CallbackInfo ci) {
        if (cinema$last == ClientOverrides.bright) return;
        cinema$last = ClientOverrides.bright;
        needsUpdate = true;   // It is otherwise only updated once per tick, and not while paused
    }

    @Inject(method = "extract", at = @At("RETURN"))
    private void cinema$bright(LightmapRenderState state, float partial, CallbackInfo ci) {
        float bright = ClientOverrides.bright;
        if (bright < 0f || !state.needsUpdate || minecraft.level == null || minecraft.player == null) return;
        float darkness = Math.max(0f, minecraft.options.gamma().get().floatValue() - state.brightness);   // Of the darkness effect
        float rise = Math.clamp((bright - 1f) / (ClientOverrides.BRIGHT_MAX - 1f), 0f, 1f);
        state.brightness = Math.max(0f, Math.min(bright, 1f) - darkness * (1f - rise));
        if (rise <= 0f) return;
        state.ambientColor = new Vector3f(state.ambientColor).lerp(LightmapRenderStateExtractor.WHITE, ClientOverrides.brightLight());
        state.darknessEffectScale *= 1f - rise;
        state.bossOverlayWorldDarkening *= 1f - rise;
    }
}
