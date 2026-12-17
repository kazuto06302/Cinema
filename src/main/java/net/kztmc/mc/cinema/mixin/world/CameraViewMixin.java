package net.kztmc.mc.cinema.mixin.world;

import net.kztmc.mc.cinema.npc.CameraNpc;
import net.kztmc.mc.cinema.npc.NpcData;
import net.kztmc.mc.cinema.ui.panel.CameraPreview;
import net.minecraft.client.Camera;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** カメラのプレビューを撮っている間と、ゲーム画面をカメラの視点にしている間、視点の位置・向き・画角を、定点カメラのものにする。 */
@Mixin(Camera.class)
public abstract class CameraViewMixin {
    @Shadow @Final private Quaternionf rotation;
    @Shadow @Final private Vector3f up;
    @Shadow @Final private Vector3f left;
    @Shadow private boolean detached;

    @Shadow protected abstract void setPosition(double x, double y, double z);

    @Shadow protected abstract void setRotation(float yRot, float xRot);

    /** プレビューを撮っているあいだは、撮っているカメラ。そうでなければ、ゲーム画面をカメラの視点にしているときの、そのカメラ */
    private static NpcData viewOf() {
        NpcData d = CameraPreview.capturing();
        return d != null ? d : CameraPreview.viewed();
    }

    @Inject(method = "alignWithEntity", at = @At("TAIL"))
    private void cinema$pose(float partialTick, CallbackInfo ci) {
        NpcData d = viewOf();
        if (d == null) return;
        detached = true;   // 視点の持ち主(プレイヤー)の体も、ほかのNPCと同じように映す
        setPosition(d.x(), d.y(), d.z());
        setRotation(d.yRot(), d.xRot());
        float roll = CameraNpc.roll(d);
        if (roll != 0f) {
            rotation.rotateZ((float) Math.toRadians(roll));
            new Vector3f(0f, 1f, 0f).rotate(rotation, up);
            new Vector3f(-1f, 0f, 0f).rotate(rotation, left);
        }
    }

    @Inject(method = "calculateFov", at = @At("RETURN"), cancellable = true)
    private void cinema$fov(float partialTick, CallbackInfoReturnable<Float> cir) {
        NpcData d = viewOf();
        if (d != null) cir.setReturnValue((float) CameraNpc.fov(d));
    }
}
