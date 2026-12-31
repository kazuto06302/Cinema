package net.kztmc.mc.cinema.ui.panel.inventory;

import net.kztmc.mc.cinema.ui.CinemaScreen;
import net.kztmc.mc.cinema.ui.panel.UiSounds;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.flag.FeatureFlagSet;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

/**
 * The creative inventory with the equipment panel on top, in any game mode and without op.
 * Never changes the real inventory or sends anything to the server. Items can only be copied for NPCs.
 */
public class CinemaCreativeScreen extends CreativeModeInventoryScreen {
    private final InventoryOverlay overlay = new InventoryOverlay(this, () -> this.getMenu().getCarried());

    public CinemaCreativeScreen(LocalPlayer player, FeatureFlagSet features, boolean operatorTab) {
        super(player, features, true);
    }

    @Override
    protected void init() {
        super.init();
        overlay.init(this.leftPos, this.topPos, this::addRenderableWidget);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float delta) {
        if (overlay.consumeRebuild()) rebuildWidgets();
        overlay.extractBefore(g, this.font);
        super.extractRenderState(g, mouseX, mouseY, delta);
    }

    /**
     * Leaves the player inventory alone: shift-click does nothing, clicks in the hotbar copy to the cursor, the item list works
     * as usual, and everything else is blocked.
     */
    @Override
    protected void slotClicked(Slot slot, int slotId, int mouseButton, ContainerInput type) {
        if (slot == null || this.minecraft.player == null) return;
        // No shift-click anywhere
        if (type == ContainerInput.QUICK_MOVE) return;
        Inventory playerInventory = this.minecraft.player.getInventory();

        if (slot.container == playerInventory) {
            if (slot.index >= 0 && slot.index < 9 && (type == ContainerInput.PICKUP || type == ContainerInput.CLONE)) {
                ItemStack source = slot.getItem();
                if (!source.isEmpty()) {
                    ItemStack copy = source.copy();
                    copy.setCount(1);
                    this.getMenu().setCarried(copy);
                }
            }
            return;
        }
        // From the item list, only taking and cloning
        if (type != ContainerInput.PICKUP && type != ContainerInput.CLONE) return;
        super.slotClicked(slot, slotId, mouseButton, type);
    }

    /** No swapping into the hotbar with the number keys */
    @Override
    public boolean keyPressed(KeyEvent event) {
        if (this.minecraft != null) {
            for (var key : this.minecraft.options.keyHotbarSlots) {
                if (key.matches(event)) return true;
            }
        }
        return super.keyPressed(event);
    }

    @Override
    public void onClose() {
        this.getMenu().setCarried(ItemStack.EMPTY);   // Remove the held item instead of dropping it, on the client only
        UiSounds.inventoryClose();
        super.onClose();
        CinemaScreen.requestOpen();
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (overlay.handleClick(event, doubleClick)) return true;
        return super.mouseClicked(event, doubleClick);
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        if (overlay.handleRelease(event)) return true;
        return super.mouseReleased(event);
    }
}
