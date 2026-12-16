package net.kztmc.mc.cinema.mixin.ui;

import net.kztmc.mc.cinema.CinemaWand;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.toasts.RecipeToast;
import net.minecraft.client.gui.components.toasts.ToastManager;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.crafting.display.RecipeDisplay;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Cinema ワンドは、ブリーズロッドなので、受け取ると、ブリーズロッドのレシピが解放されて、
 * 「新しいレシピ」のトーストが出る。ワンドを持っているあいだは、そのトーストを出さない。
 * (レシピの解放は、サーバーがする。このMODはクライアント専用なので、表示だけを止める)
 */
@Mixin(RecipeToast.class)
public abstract class RecipeToastMixin {

    @Inject(method = "addOrUpdate", at = @At("HEAD"), cancellable = true)
    private static void cinema$hideWandRecipeToast(ToastManager toasts, RecipeDisplay display, CallbackInfo ci) {
        LocalPlayer player = Minecraft.getInstance().player;
        if (player == null) return;
        if (CinemaWand.isWand(player.containerMenu.getCarried())) {
            ci.cancel();
            return;
        }
        Inventory inventory = player.getInventory();
        for (int i = 0; i < inventory.getContainerSize(); i++) {
            if (CinemaWand.isWand(inventory.getItem(i))) {
                ci.cancel();
                return;
            }
        }
    }
}
