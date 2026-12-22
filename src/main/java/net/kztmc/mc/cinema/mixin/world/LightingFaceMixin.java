package net.kztmc.mc.cinema.mixin.world;

import com.mojang.blaze3d.platform.Lighting;
import net.kztmc.mc.cinema.ui.panel.world.FaceLight;
import org.joml.Vector3f;
import org.joml.Vector3fc;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * エンティティの、面ごとの陰影。バニラのシェーダーは、2つの光の向きだけで陰影を出す。
 * その向き(ワールド用)を、6面それぞれの明るさになるように組み替えて、GPU に送る(シェーダーは変えない)。
 */
@Mixin(Lighting.class)
public abstract class LightingFaceMixin {
    @Unique
    private static boolean cinema$busy;

    @Shadow
    private void updateBuffer(Lighting.Entry entry, Vector3fc light0, Vector3fc light1) {
        throw new AssertionError();
    }

    @Inject(method = "updateBuffer", at = @At("HEAD"), cancellable = true)
    private void cinema$faces(Lighting.Entry entry, Vector3fc light0, Vector3fc light1, CallbackInfo ci) {
        if (cinema$busy || entry != Lighting.Entry.LEVEL) return;
        Vector3f[] lights = FaceLight.entityLights(light0, light1);
        if (lights == null) return;
        cinema$busy = true;
        try {
            this.updateBuffer(entry, lights[0], lights[1]);
        } finally {
            cinema$busy = false;
        }
        ci.cancel();
    }
}
