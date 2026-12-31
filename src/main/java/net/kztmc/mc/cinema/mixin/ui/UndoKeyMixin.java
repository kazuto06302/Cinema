package net.kztmc.mc.cinema.mixin.ui;

import net.kztmc.mc.cinema.npc.NpcManager;
import net.minecraft.client.KeyboardHandler;
import net.minecraft.client.input.KeyEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Every key press starts a new undo step. Repeats from holding the key are merged */
@Mixin(KeyboardHandler.class)
public abstract class UndoKeyMixin {
    @Inject(method = "keyPress", at = @At("HEAD"))
    private void cinema$press(long window, int action, KeyEvent event, CallbackInfo ci) {
        if (action == 1) NpcManager.keyOperation();   // 1 = pressed
    }
}
