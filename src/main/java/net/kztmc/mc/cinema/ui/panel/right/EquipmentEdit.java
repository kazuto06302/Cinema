package net.kztmc.mc.cinema.ui.panel.right;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.kztmc.mc.cinema.entity.AnimalSlots;
import net.kztmc.mc.cinema.ui.core.Tr;
import net.kztmc.mc.cinema.npc.NpcData;
import net.kztmc.mc.cinema.npc.NpcManager;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/** Reading, writing and showing equipment, shared by the editor and the panel in the inventory. */
public final class EquipmentEdit {
    private EquipmentEdit() {}

    public static final EquipmentSlot[] SLOTS = {EquipmentSlot.MAINHAND, EquipmentSlot.OFFHAND,
            EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET};

    public static ItemStack stackOf(NpcData d, EquipmentSlot slot) {
        ItemStack s = d.equipment().get(slot.getName());
        return s == null ? ItemStack.EMPTY : s;
    }

    public static void set(UUID id, EquipmentSlot slot, ItemStack stack) {
        NpcManager.get(id).ifPresent(cur -> {
            Map<String, ItemStack> map = new HashMap<>(cur.equipment());
            if (stack.isEmpty()) map.remove(slot.getName());
            else map.put(slot.getName(), stack);
            NpcManager.replace(cur.withEquipment(map));
        });
    }

    /** The faded sample item of an empty slot */
    public static ItemStack ghostOf(EquipmentSlot slot) {
        return switch (slot) {
            case MAINHAND -> new ItemStack(Items.IRON_SWORD);
            case OFFHAND -> new ItemStack(Items.SHIELD);
            case HEAD -> new ItemStack(Items.IRON_HELMET);
            case CHEST -> new ItemStack(Items.IRON_CHESTPLATE);
            case LEGS -> new ItemStack(Items.IRON_LEGGINGS);
            case FEET -> new ItemStack(Items.IRON_BOOTS);
            default -> ItemStack.EMPTY;
        };
    }

    /** Mobs in AnimalSlots have their own slot names */
    public static String label(String entityType, EquipmentSlot slot, boolean animalGear) {
        var animal = AnimalSlots.find(entityType, slot);
        return animal != null ? Tr.get(animal.labelKey()) : label(slot, animalGear);
    }

    /** Mobs in AnimalSlots have their own sample items */
    public static ItemStack ghostOf(String entityType, EquipmentSlot slot) {
        var animal = AnimalSlots.find(entityType, slot);
        return animal != null ? AnimalSlots.ghost(animal) : ghostOf(slot);
    }

    /** For mobs with animal gear, chest means the body item and legs the saddle */
    public static String label(EquipmentSlot slot, boolean animalGear) {
        return switch (slot) {
            case MAINHAND -> Tr.get("cinema.ui.equip.slot.mainhand");
            case OFFHAND -> Tr.get("cinema.ui.equip.slot.offhand");
            case HEAD -> Tr.get("cinema.ui.equip.slot.head");
            case CHEST -> Tr.get(animalGear ? "cinema.ui.equip.slot.chest.animal" : "cinema.ui.equip.slot.chest");
            case LEGS -> Tr.get(animalGear ? "cinema.ui.equip.slot.legs.animal" : "cinema.ui.equip.slot.legs");
            case FEET -> Tr.get("cinema.ui.equip.slot.feet");
            default -> slot.getName();
        };
    }
}