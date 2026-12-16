package net.kztmc.mc.cinema.entity.profile;

import java.util.List;
import net.kztmc.mc.cinema.entity.EntityProfile;
import net.kztmc.mc.cinema.entity.EntityReflect;
import net.kztmc.mc.cinema.npc.NpcData;
import net.kztmc.mc.cinema.ui.panel.right.EquipmentEdit;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * スプラッシュポーション・残留ポーション(投げられたポーションのエンティティ)。
 * メインハンドに入れたポーションのアイテムが、そのまま中身(色・見た目)になる。空なら、素のポーション。
 */
public final class PotionProfile extends EntityProfile {
    public PotionProfile() {
        super("minecraft:splash_potion", "minecraft:lingering_potion");
        heldItem("cinema.entity.potion.setting.label", stack -> stack.has(DataComponents.POTION_CONTENTS));
    }

    @Override
    public void applyData(Entity e, NpcData d) {
        ItemStack main = EquipmentEdit.stackOf(d, EquipmentSlot.MAINHAND);
        ItemStack wanted = main.isEmpty() ? plain(e) : main.copyWithCount(1);
        if (!(EntityReflect.call(e, "getItem") instanceof ItemStack current) || !ItemStack.matches(current, wanted)) {
            EntityReflect.invokeFirst(e, List.of("setItem"), wanted);
        }
    }

    private static ItemStack plain(Entity e) {
        boolean lingering = BuiltInRegistries.ENTITY_TYPE.getKey(e.getType()).getPath().equals("lingering_potion");
        return new ItemStack(lingering ? Items.LINGERING_POTION : Items.SPLASH_POTION);
    }
}
