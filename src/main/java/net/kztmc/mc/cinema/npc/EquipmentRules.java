package net.kztmc.mc.cinema.npc;

import net.kztmc.mc.cinema.entity.AnimalSlots;
import net.kztmc.mc.cinema.entity.EntityProfile;
import net.kztmc.mc.cinema.entity.EquipmentMode;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;

public final class EquipmentRules {
    private EquipmentRules() {}

    /**
     * slot: a slot of the right panel
     * animalGear: chest means the body item and legs means the saddle
     */
    public static boolean accepts(EquipmentSlot slot, ItemStack stack, boolean animalGear) {
        if (stack.isEmpty()) return true;
        if (slot == EquipmentSlot.MAINHAND || slot == EquipmentSlot.OFFHAND) return true;   // Hands can hold anything

        EquipmentSlot need = slot;
        if (animalGear) {
            if (slot == EquipmentSlot.CHEST) need = EquipmentSlot.BODY;
            else if (slot == EquipmentSlot.LEGS) need = EquipmentSlot.SADDLE;
        }
        var equippable = stack.get(DataComponents.EQUIPPABLE);   // Wearable items know their slot
        return equippable != null && equippable.slot() == need;
    }

    /** Mobs listed in AnimalSlots use the role of the slot */
    public static boolean accepts(String entityType, EquipmentSlot slot, ItemStack stack, boolean animalGear, EntityProfile profile) {
        var animal = AnimalSlots.find(entityType, slot);
        if (animal != null) return AnimalSlots.accepts(animal, stack);
        return accepts(slot, stack, animalGear, profile);
    }

    public static boolean accepts(EquipmentSlot slot, ItemStack stack, boolean animalGear, EntityProfile profile) {
        if (profile != null) {
            if (profile.equipmentMode() == EquipmentMode.NONE) return false;
            if (profile.isMainHandOnly()) {
                return slot == EquipmentSlot.MAINHAND && (stack.isEmpty() || profile.acceptsHeld(stack));
            }
        }
        return accepts(slot, stack, animalGear);
    }
}