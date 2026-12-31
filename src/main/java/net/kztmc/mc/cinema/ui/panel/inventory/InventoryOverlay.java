package net.kztmc.mc.cinema.ui.panel.inventory;

import net.kztmc.mc.cinema.entity.AnimalSlots;
import net.minecraft.network.chat.Component;
import net.kztmc.mc.cinema.CinemaTools;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Supplier;
import net.kztmc.mc.cinema.entity.EntityProfile;
import net.kztmc.mc.cinema.entity.EntityProfiles;
import net.kztmc.mc.cinema.npc.EquipmentRules;
import net.kztmc.mc.cinema.npc.NpcData;
import net.kztmc.mc.cinema.npc.NpcManager;
import net.kztmc.mc.cinema.ui.core.NpcNames;
import net.kztmc.mc.cinema.ui.core.Tr;
import net.kztmc.mc.cinema.ui.panel.Theme;
import net.kztmc.mc.cinema.ui.panel.UiSounds;
import net.kztmc.mc.cinema.ui.panel.right.EquipmentEdit;
import net.kztmc.mc.cinema.ui.panel.right.EquipmentMenuScreen;
import net.kztmc.mc.cinema.ui.panel.right.ItemButton;
import net.kztmc.mc.cinema.ui.widget.ModernButton;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.kztmc.mc.cinema.ui.core.Modifiers;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * The equipment panel to the left of the normal or creative inventory.
 * Clicking a slot with an item on the cursor, or dragging an item onto it, equips the item. Clicking without one removes it, and
 * right-clicking opens the decoration settings.
 * Entities that consist of one item, such as falling blocks and item frames, only show the main hand.
 * Important: vanilla drops the held item when the mouse is released outside of the inventory. This panel is outside, so its
 * clicks and releases must not reach vanilla (handleClick / handleRelease).
 */
public final class InventoryOverlay {
    private static final EquipmentSlot[] ORDER = {EquipmentSlot.MAINHAND, EquipmentSlot.OFFHAND,
            EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET};
    private static final int COLS = 3;

    /** Area for finding the slot where a drag ends */
    private record Hit(int x, int y, int w, int h, Runnable action) {
        boolean contains(double mx, double my) {
            return mx >= x && mx < x + w && my >= y && my < y + h;
        }
    }

    private final Screen host;
    private final Supplier<ItemStack> carried;
    private final List<AbstractWidget> own = new ArrayList<>();
    private final List<Hit> hits = new ArrayList<>();
    private int x, y, w, h, pad, statusY;
    private boolean hasNpc;
    private boolean pressInside;   // Whether the press was inside the panel
    private String entityType = "";
    private String title = "";
    private String status = "";
    private long statusUntil;
    private boolean rebuild;

    private boolean isBlock;   // Block NPC, whose block goes into the main hand

    private boolean noEquipment;   // Entity without equipment

    public InventoryOverlay(Screen host, Supplier<ItemStack> carried) {
        this.host = host;
        this.carried = carried;
    }

    /** True once after the equipment changed. The screen checks it before drawing */
    public boolean consumeRebuild() {
        boolean r = rebuild;
        rebuild = false;
        return r;
    }

    /** inventoryLeft, top: corner of the inventory */
    public void init(int inventoryLeft, int top, Consumer<AbstractWidget> add) {
        own.clear();
        hits.clear();
        Consumer<AbstractWidget> register = widget -> {
            own.add(widget);
            add.accept(widget);
        };

        pad = Math.max(3, Theme.u(6));
        int gap = Math.max(1, Theme.u(3));
        int th = Theme.textH();
        int btn = Math.max(Theme.u(26), 26);
        int btnH = Math.max(th + 3, Theme.u(14));

        // Cameras have no equipment
        Optional<NpcData> selected = NpcManager.selectedData().filter(n -> !NpcData.CAMERA.equals(n.kind()) && !NpcData.PARTICLE.equals(n.kind()) && !NpcData.IMAGE.equals(n.kind()) && !NpcData.MODEL.equals(n.kind()) && !NpcData.GUI.equals(n.kind()) && !NpcData.CRACK.equals(n.kind()));
        hasNpc = selected.isPresent();

        // The slots depend on the equipment column of entities.csv
        EquipmentSlot[] slots = ORDER;
        EntityProfile profile = null;
        NpcData d = null;
        noEquipment = false;
        isBlock = false;
        if (hasNpc) {
            d = selected.get();
            entityType = d.entityType();
            profile = EntityProfiles.of(entityType);
            isBlock = NpcData.BLOCK.equals(d.kind());
            slots = isBlock ? new EquipmentSlot[] {EquipmentSlot.MAINHAND}
                    : switch (profile.equipmentMode()) {
                case MAIN -> new EquipmentSlot[] {EquipmentSlot.MAINHAND};
                case NONE -> new EquipmentSlot[0];
                case ANIMAL -> {   // Horses, pigs, wolves and so on have one or two slots of their own. Mobs that are not listed get all six
                    EquipmentSlot[] animal = AnimalSlots.keys(entityType);
                    yield animal != null ? animal : ORDER;
                }
                default -> ORDER;
            };
            noEquipment = slots.length == 0;
        }

        // As wide as the slots, but wide enough for the text. At least one column, even without slots
        int cols = Math.clamp(slots.length, 1, COLS);
        int gridW = btn * cols + gap * (cols - 1);
        w = Math.max(gridW + pad * 2, Theme.u(110));
        x = Math.max(Theme.u(6), inventoryLeft - w - Theme.u(8));
        y = top;

        if (!hasNpc) {
            h = pad * 2 + th * 2;
            return;
        }
        UUID id = d.id();
        boolean animalGear = profile.hasAnimalGear();
        title = NpcNames.of(d);

        int gx = x + (w - gridW) / 2;
        int cy = y + pad + th + Theme.u(5);
        for (int i = 0; i < slots.length; i++) {
            EquipmentSlot slot = slots[i];
            int bx = gx + (i % cols) * (btn + gap);
            int by = cy + (i / cols) * (btn + gap);
            ItemStack stack = EquipmentEdit.stackOf(d, slot);
            String label = isBlock ? Tr.get("cinema.ui.right.block")
                    : profile.isMainHandOnly() && slot == EquipmentSlot.MAINHAND
                    ? profile.heldItemLabelOrDefault()
                    : EquipmentEdit.label(entityType, slot, animalGear);
            ItemButton button = new ItemButton(bx, by, btn, btn, stack,
                    isBlock ? new ItemStack(Items.CHEST) : EquipmentEdit.ghostOf(entityType, slot),
                    b -> onSlot(id, slot, animalGear, label, b));
            button.tip(stack.isEmpty() ? label : label + ": " + stack.getHoverName().getString());
            register.accept(button);
            hits.add(new Hit(bx, by, btn, btn, () -> onSlot(id, slot, animalGear, label, 0)));
        }

        int slotRows = (slots.length + cols - 1) / cols;
        int by = cy + slotRows * (btn + gap);
        int bw = w - pad * 2;
        if (slots.length > 1) {   // With only one slot, a click removes the item anyway
            register.accept(new ModernButton(x + pad, by, bw, btnH, Tr.get("cinema.ui.inv.clearall"),
                    ModernButton.Style.DEFAULT, () -> {
                for (EquipmentSlot s : EquipmentEdit.SLOTS) EquipmentEdit.set(id, s, ItemStack.EMPTY);
                rebuild = true;
            }));
            by += btnH + gap;
        }
        register.accept(new ModernButton(x + pad, by, bw, btnH, Tr.get("cinema.ui.inv.back"),
                ModernButton.Style.PRIMARY, host::onClose));

        statusY = by + btnH + gap;
        h = statusY - y + (th + 2) * 4 + pad;
    }

    // ---- Mouse: input inside the panel must not reach vanilla ----

    public boolean contains(double mx, double my) {
        return mx >= x && mx < x + w && my >= y && my < y + h;
    }

    /** Call it first in mouseClicked. If true, the screen returns true without doing anything */
    public boolean handleClick(MouseButtonEvent event, boolean doubleClick) {
        if (!contains(event.x(), event.y())) {
            pressInside = false;
            return false;
        }
        pressInside = true;
        for (AbstractWidget widget : own) {
            if (widget.mouseClicked(event, doubleClick)) break;
        }
        return true;   // Also between buttons, or vanilla would drop the held item
    }

    /** Call it first in mouseReleased. If true, the screen returns true without doing anything */
    public boolean handleRelease(MouseButtonEvent event) {
        boolean inside = contains(event.x(), event.y());
        if (inside && !pressInside && Theme.isClick(event.button())) {
            // Dragged here from a normal slot
            for (Hit hit : hits) {
                if (hit.contains(event.x(), event.y())) {
                    hit.action().run();
                    break;
                }
            }
        }
        pressInside = false;
        return inside;
    }

    private void onSlot(UUID id, EquipmentSlot slot, boolean animalGear, String label, int button) {
        ItemStack current = NpcManager.get(id).map(cur -> EquipmentEdit.stackOf(cur, slot)).orElse(ItemStack.EMPTY);

        if (button == 1) {   // Right-click opens the decorations. Numbers of ItemButton: 0 = left, 1 = right, not the mouse button
            if (current.isEmpty()) {
                say(Tr.get("cinema.ui.inv.empty", label));
                return;
            }
            Minecraft.getInstance().gui.setScreen(new EquipmentMenuScreen(host, label,
                    () -> NpcManager.get(id).map(cur -> EquipmentEdit.stackOf(cur, slot)).orElse(ItemStack.EMPTY),
                    s -> EquipmentEdit.set(id, slot, s)));
            return;
        }

        ItemStack in = carried.get();
        if (!in.isEmpty()) {   // Holding an item: equip it if it fits
            boolean ok = Modifiers.shift()   // Shift allows items that do not normally fit
                    || (isBlock ? in.getItem() instanceof BlockItem
                    : EquipmentRules.accepts(entityType, slot, in, animalGear, EntityProfiles.of(entityType)));
            if (!ok) {
                say(Tr.get("cinema.ui.inv.reject", label, in.getHoverName().getString()));
                return;
            }
            EquipmentEdit.set(id, slot, in.copy());
            UiSounds.equip();
            rebuild = true;
        } else if (!current.isEmpty()) {   // Not holding anything: remove the item
            EquipmentEdit.set(id, slot, ItemStack.EMPTY);
            UiSounds.unequip();
            rebuild = true;
        } else {
            say(Tr.get("cinema.ui.inv.grab"));
        }
    }

    private void say(String text) {
        status = text;
        statusUntil = System.currentTimeMillis() + 4000;
        UiSounds.deny();
    }

    /** Draws the background and text. Call it before vanilla draws. The buttons are normal widgets */
    public void extractBefore(GuiGraphicsExtractor g, Font font) {
        Theme.panel(g, x, y, w, h);
        if (!hasNpc) {
            Theme.text(g, font, Tr.get("cinema.ui.inv.pick"), x + pad, y + pad, Theme.TEXT_DIM);
            return;
        }
        Theme.text(g, font, Theme.fit(font, Tr.get("cinema.ui.inv.target", title), w - pad * 2), x + pad, y + pad, Theme.TEXT);

        boolean showStatus = System.currentTimeMillis() < statusUntil;
        int ly = statusY;
        if (!showStatus && !noEquipment) {
            for (int i = 1; i <= 3; i++) {
                Component line = Component.translatable("cinema.ui.inv.hint." + i,
                        CinemaTools.clickIcon('\uE000'), CinemaTools.clickIcon('\uE001'), CinemaTools.clickIcon('\uE002'));
                var pose = g.pose();
                pose.pushMatrix();
                pose.translate((float) (x + pad), (float) ly);
                pose.scale(Theme.fontScale(), Theme.fontScale());
                g.text(font, line, 0, 0, Theme.TEXT_DIM, Theme.TEXT_SHADOW);
                pose.popMatrix();
                ly += Theme.textH() + 2;
            }
            return;
        }
        String text = showStatus ? status : Tr.get("cinema.ui.inv.noslot");
        int color = showStatus ? 0xFFE5A04B : Theme.TEXT_DIM;
        for (String line : wrap(font, text, w - pad * 2)) {
            Theme.text(g, font, line, x + pad, ly, color);
            ly += Theme.textH() + 2;
        }
    }

    private static List<String> wrap(Font font, String text, int maxWidth) {
        List<String> lines = new ArrayList<>();
        StringBuilder line = new StringBuilder();
        for (int i = 0; i < text.length(); i++) {
            line.append(text.charAt(i));
            if (Theme.textWidth(font, line.toString()) > maxWidth && line.length() > 1) {
                char last = line.charAt(line.length() - 1);
                line.setLength(line.length() - 1);
                lines.add(line.toString());
                line = new StringBuilder().append(last);
            }
        }
        if (!line.isEmpty()) lines.add(line.toString());
        return lines;
    }
}