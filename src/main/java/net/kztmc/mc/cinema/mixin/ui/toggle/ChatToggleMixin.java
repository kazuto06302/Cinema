package net.kztmc.mc.cinema.mixin.ui.toggle;

import net.kztmc.mc.cinema.ui.panel.world.RenderToggles;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.ChatComponent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ChatComponent.class)
public abstract class ChatToggleMixin {
    @Inject(method = "extractRenderState(Lnet/minecraft/client/gui/GuiGraphicsExtractor;Lnet/minecraft/client/gui/Font;IIILnet/minecraft/client/gui/components/ChatComponent$DisplayMode;Z)V",
            at = @At("HEAD"), cancellable = true)
    private void cinema$hide(GuiGraphicsExtractor graphics, Font font, int ticks, int mouseX, int mouseY,
                             ChatComponent.DisplayMode mode, boolean cursor, CallbackInfo ci) {
        // Keep the chat visible while typing
        if (mode.foreground) return;
        if (!RenderToggles.isOn(RenderToggles.Item.CHAT)) ci.cancel();
    }
}