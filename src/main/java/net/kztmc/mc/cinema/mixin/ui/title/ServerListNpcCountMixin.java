package net.kztmc.mc.cinema.mixin.ui.title;

import net.kztmc.mc.cinema.npc.NpcStorage;
import net.kztmc.mc.cinema.ui.WorldNpcCount;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.multiplayer.ServerSelectionList;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ServerSelectionList.OnlineServerEntry.class)
public abstract class ServerListNpcCountMixin {
    @Inject(method = "extractContent", at = @At("RETURN"))
    private void cinema$npcCount(GuiGraphicsExtractor g, int mouseX, int mouseY, boolean hovered, float delta, CallbackInfo ci) {
        ServerSelectionList.OnlineServerEntry self = (ServerSelectionList.OnlineServerEntry) (Object) this;
        ServerData server = self.getServerData();
        // The player count (or the version, if incompatible) and the ping icon are on the right
        Component status = server.state() == ServerData.State.INCOMPATIBLE ? server.version : server.status;
        int statusW = status == null ? 0 : Minecraft.getInstance().font.width(status);
        WorldNpcCount.draw(g, NpcStorage.serverKeyOf(server.ip), server.name,
                self.getContentX() + 35, self.getContentRight() - 20 - statusW - 6, self.getContentY() + 1);
    }
}
