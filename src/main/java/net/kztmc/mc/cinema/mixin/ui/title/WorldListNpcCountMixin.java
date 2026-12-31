package net.kztmc.mc.cinema.mixin.ui.title;

import net.kztmc.mc.cinema.npc.NpcStorage;
import net.kztmc.mc.cinema.ui.WorldNpcCount;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.worldselection.WorldSelectionList;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** ワールド選択の画面: ワールドの名前の右に、NPCの数を出す */
@Mixin(WorldSelectionList.WorldListEntry.class)
public abstract class WorldListNpcCountMixin {
    @Inject(method = "extractContent", at = @At("RETURN"))
    private void cinema$npcCount(GuiGraphicsExtractor g, int mouseX, int mouseY, boolean hovered, float delta, CallbackInfo ci) {
        WorldSelectionList.WorldListEntry self = (WorldSelectionList.WorldListEntry) (Object) this;
        // 名前の位置は、バニラと同じ(32px のアイコンと、3px の隙間の右)
        WorldNpcCount.draw(g, NpcStorage.worldKeyOf(self.getLevelSummary().getLevelId()), self.getLevelSummary().getLevelName(),
                self.getContentX() + 35, self.getContentRight() - 2, self.getContentY() + 1);
    }
}
