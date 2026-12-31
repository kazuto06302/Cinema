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
    private static final int OUTSIDE = -999;   // Slot id of vanilla for clicks outside
    private final InventoryOverlay overlay = new InventoryOverlay(this, () -> this.getMenu().getCarried());
    private boolean pressedInside;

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
     * Leaves the player inventory alone: clicking an item there copies it to the cursor, clicking outside deletes the held item,
     * the item list works as usual, and everything else is blocked.
     */
    @Override
    protected void slotClicked(Slot slot, int slotId, int mouseButton, ContainerInput type) {
        if (this.minecraft.player == null) return;
        if (slot == null) {
            // Vanilla would drop the held item here
            if (slotId == OUTSIDE && (type == ContainerInput.PICKUP || type == ContainerInput.THROW)) discard();
            return;
        }
        // No shift-click anywhere
        if (type == ContainerInput.QUICK_MOVE) return;
        Inventory playerInventory = this.minecraft.player.getInventory();

        if (slot.container == playerInventory) {
            // slot.index differs between the tabs, so it cannot tell which slot this is
            if ((type == ContainerInput.PICKUP || type == ContainerInput.CLONE) && slot.hasItem()) {
                this.getMenu().setCarried(slot.getItem().copyWithCount(1));
                UiSounds.pickItem();
            }
            return;
        }
        // From the item list, only taking and cloning
        if (type != ContainerInput.PICKUP && type != ContainerInput.CLONE) return;
        int before = this.getMenu().getCarried().getCount();
        super.slotClicked(slot, slotId, mouseButton, type);
        int after = this.getMenu().getCarried().getCount();
        if (after > before) UiSounds.pickItem();
        else if (after < before) UiSounds.discardItem();
    }

    private void discard() {
        if (this.getMenu().getCarried().isEmpty()) return;
        this.getMenu().setCarried(ItemStack.EMPTY);
        UiSounds.discardItem();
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
        pressedInside = false;
        if (overlay.handleClick(event, doubleClick)) return true;
        pressedInside = !hasClickedOutside(event.x(), event.y(), this.leftPos, this.topPos);
        return super.mouseClicked(event, doubleClick);
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        boolean fromInside = pressedInside;
        pressedInside = false;
        if (overlay.handleRelease(event)) return true;
        boolean handled = super.mouseReleased(event);
        // Vanilla ignores the release that ends the same press an item was picked up with, so handle dragging it outside here
        if (fromInside && hasClickedOutside(event.x(), event.y(), this.leftPos, this.topPos)) discard();
        return handled;
    }
}
