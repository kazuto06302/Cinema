package net.kztmc.mc.cinema.mixin.bugfix;

import com.mojang.renderpearl.api.device.GpuSurface;
import com.mojang.renderpearl.api.device.SurfaceException;
import net.kztmc.mc.cinema.ui.core.CinemaState;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(Minecraft.class)
public abstract class MinimizedSurfaceMixin {

    @Redirect(
            method = "renderFrame",
            at = @At(
                    value = "INVOKE",
                    target = "Lcom/mojang/renderpearl/api/device/GpuSurface;acquireNextTexture()V"
            )
    )
    private void cinema$handleSurfaceException(GpuSurface surface)
            throws SurfaceException {

        Minecraft minecraft = (Minecraft) (Object) this;

        if (CinemaState.bugfix && minecraft.getWindow().isIconified()) {
            return;
        }

        // Otherwise leave it to vanilla to report the error
        surface.acquireNextTexture();
    }
}