package net.kztmc.mc.cinema.mixin.ui.title;

import net.kztmc.mc.cinema.npc.NpcStorage;
import net.kztmc.mc.cinema.ui.WorldNpcCount;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.worldselection.WorldSelectionList;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(WorldSelectionList.WorldListEntry.class)
public abstract class WorldListNpcCountMixin {
    @Inject(method = "extractContent", at = @At("RETURN"))
    private void cinema$npcCount(GuiGraphicsExtractor g, int mouseX, int mouseY, boolean hovered, float delta, CallbackInfo ci) {
        WorldSelectionList.WorldListEntry self = (WorldSelectionList.WorldListEntry) (Object) this;
        // Same position as vanilla: right of the 32 px icon and a 3 px gap
        WorldNpcCount.draw(g, NpcStorage.worldKeyOf(self.getLevelSummary().getLevelId()), self.getLevelSummary().getLevelName(),
                self.getContentX() + 35, self.getContentRight() - 2, self.getContentY() + 1);
    }
}
