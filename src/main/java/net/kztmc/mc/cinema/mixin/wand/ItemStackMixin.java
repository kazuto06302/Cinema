package net.kztmc.mc.cinema.mixin.wand;

import net.kztmc.mc.cinema.CinemaWand;
import net.kztmc.mc.cinema.ui.panel.Theme;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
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
        CustomData customData = stack.get(DataComponents.CUSTOM_DATA);
        if (customData == null) return;
        if (!CinemaWand.isWand(stack)) return;

        cir.setReturnValue(cir.getReturnValue().copy().withStyle(style ->
                        style.withItalic(false).withColor(Theme.themeColor())));
    }
}