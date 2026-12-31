package net.kztmc.mc.cinema.mixin.ui;

import net.kztmc.mc.cinema.npc.NpcManager;
import net.minecraft.client.MouseHandler;
import net.minecraft.client.input.MouseButtonInfo;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Every click, and every start of scrolling, begins a new undo step */
@Mixin(MouseHandler.class)
public abstract class UndoMouseMixin {
    @Unique
    private long cinema$scrolledAt;

    @Inject(method = "onButton", at = @At("HEAD"))
    private void cinema$press(long window, MouseButtonInfo button, int action, CallbackInfo ci) {
        cinema$scrolledAt = 0;
        NpcManager.mouseButton(button.button(), action == 1);   // 1 = pressed
    }

    @Inject(method = "onScroll", at = @At("HEAD"))
    private void cinema$scroll(long window, double x, double y, CallbackInfo ci) {
        long now = System.currentTimeMillis();
        if (now - cinema$scrolledAt > 500) NpcManager.beginOperation();   // Continuous scrolling is one step
        cinema$scrolledAt = now;
    }
}
