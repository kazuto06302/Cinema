package net.kztmc.mc.cinema.entity.profile;

import java.util.List;
import java.util.Optional;
import net.kztmc.mc.cinema.entity.EntityProfile;
import net.kztmc.mc.cinema.entity.EntityReflect;
import net.kztmc.mc.cinema.npc.NpcData;
import net.kztmc.mc.cinema.ui.panel.right.EquipmentEdit;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;

/** The block item in the main hand becomes the carried block */
public final class EndermanProfile extends EntityProfile {
    public EndermanProfile() {
        super("minecraft:enderman");
        heldItem("cinema.entity.enderman.setting.label", stack -> stack.getItem() instanceof BlockItem);
    }

    @Override
    public void applyData(Entity e, NpcData d) {
        ItemStack main = EquipmentEdit.stackOf(d, EquipmentSlot.MAINHAND);
        BlockState state = main.getItem() instanceof BlockItem item ? item.getBlock().defaultBlockState() : null;
        if (!EntityReflect.invokeQuiet(e, List.of("setCarriedBlock"), state)) {
            EntityReflect.setSyncedData(e, "DATA_CARRY_STATE",
                    Optional.ofNullable(state));
        }
    }
}