package net.kztmc.mc.cinema.entity.profile;

import java.util.List;
import net.kztmc.mc.cinema.entity.EntityReflect;
import net.kztmc.mc.cinema.npc.NpcData;
import net.kztmc.mc.cinema.ui.panel.right.EquipmentEdit;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;

/** The item in the main hand becomes the content */
public final class ItemFrameProfile extends HangingProfile {
    private static final String ROTATION = "rotation";

    public ItemFrameProfile() {
        super("minecraft:item_frame", "minecraft:glow_item_frame");
        heldItem("cinema.entity.item_frame.setting.label", stack -> true);
        dropdownChoice(ROTATION, "cinema.entity.item_frame.setting.label", 0, "0°", "45°", "90°", "135°", "180°", "225°", "270°", "315°");
    }

    @Override
    protected double[] sizeOf(Entity e) {
        return new double[] {0.75, 0.75};   // 12 pixels
    }

    @Override
    protected boolean allowsVertical() {
        return true;
    }

    @Override
    public void applyData(Entity e, NpcData d) {
        // Set the content and the rotation first, only when they changed, because they snap the position
        ItemStack main = EquipmentEdit.stackOf(d, EquipmentSlot.MAINHAND);
        ItemStack wanted = main.isEmpty() ? ItemStack.EMPTY : main.copyWithCount(1);
        if (!(EntityReflect.call(e, "getItem") instanceof ItemStack current) || !ItemStack.matches(current, wanted)) {
            EntityReflect.invokeFirst(e, List.of("setItem"), wanted, false);   // false: no sound or update
        }

        int rotation = d.option(ROTATION, 0);
        if (!(EntityReflect.call(e, "getRotation") instanceof Number now) || now.intValue() != rotation) {
            if (!EntityReflect.invokeQuiet(e, List.of("setRotation"), rotation, false)) {
                EntityReflect.invokeFirst(e, List.of("setRotation"), rotation);
            }
        }

        placeFreely(e, d);
    }
}