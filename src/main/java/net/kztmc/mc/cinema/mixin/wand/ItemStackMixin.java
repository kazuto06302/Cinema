package net.kztmc.mc.cinema.mixin.wand;

import java.util.ArrayList;
import java.util.List;
import net.kztmc.mc.cinema.CinemaTools;
import net.kztmc.mc.cinema.CinemaWand;
import net.kztmc.mc.cinema.ui.panel.Theme;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.CustomData;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(ItemStack.class)
public abstract class ItemStackMixin {

    @Inject(method = "getHoverName", at = @At("RETURN"), cancellable = true)
    private void cinema$updateWandNameColor(CallbackInfoReturnable<Component> cir) {
        ItemStack stack = (ItemStack) (Object) this;
        if (!CinemaWand.isWand(stack) && !CinemaTools.isTool(stack)) return;

        cir.setReturnValue(cir.getReturnValue().copy().withStyle(style ->
                        style.withItalic(false).withColor(Theme.themeColor())));
    }

    /** Cinema の道具の説明から、「Cinema」だけの行(名前の下に出る、余計な表示)を消す */
    @Inject(method = "getTooltipLines", at = @At("RETURN"), cancellable = true)
    private void cinema$dropLabel(Item.TooltipContext context, Player player, TooltipFlag flag,
                                  CallbackInfoReturnable<List<Component>> cir) {
        ItemStack stack = (ItemStack) (Object) this;
        if (!CinemaWand.isWand(stack) && !CinemaTools.isTool(stack)) return;
        List<Component> lines = cir.getReturnValue();
        List<Component> kept = new ArrayList<>(lines.size());
        for (int i = 0; i < lines.size(); i++) {
            if (i > 0 && "Cinema".equals(lines.get(i).getString().strip())) continue;
            kept.add(lines.get(i));
        }
        if (kept.size() != lines.size()) cir.setReturnValue(kept);
    }
}