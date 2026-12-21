package net.kztmc.mc.cinema.ui.panel.right;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.kztmc.mc.cinema.ui.core.Tr;
import net.kztmc.mc.cinema.npc.NpcData;
import net.kztmc.mc.cinema.npc.NpcManager;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/** 装備の読み書きと、表示の共通処理(Cinema画面と、標準インベントリの上の装備パネルで共有する)。 */
public final class EquipmentEdit {
    private EquipmentEdit() {}

    /** 右パネルで扱う装備スロット */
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

    /** 空のスロットに、薄く出す見本のアイテム */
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

    /** 動物の装備欄の形(AnimalSlots)があるモブは、そのスロットの名前。ないモブは、下の名前 */
    public static String label(String entityType, EquipmentSlot slot, boolean animalGear) {
        var animal = net.kztmc.mc.cinema.entity.AnimalSlots.find(entityType, slot);
        return animal != null ? Tr.get(animal.labelKey()) : label(slot, animalGear);
    }

    /** 動物の装備欄の形があるモブは、そのスロットの見本のアイテム */
    public static ItemStack ghostOf(String entityType, EquipmentSlot slot) {
        var animal = net.kztmc.mc.cinema.entity.AnimalSlots.find(entityType, slot);
        return animal != null ? net.kztmc.mc.cinema.entity.AnimalSlots.ghost(animal) : ghostOf(slot);
    }

    /** 動物の装備があるモブでは、胴は動物の胴(防具・カーペット)、脚は鞍として扱う */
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