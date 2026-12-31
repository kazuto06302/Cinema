package net.kztmc.mc.cinema.ui.core;

import net.kztmc.mc.cinema.npc.BlockProps;
import net.kztmc.mc.cinema.npc.CrackNpc;
import net.kztmc.mc.cinema.npc.GuiNpc;
import net.kztmc.mc.cinema.npc.ImageNpc;
import net.kztmc.mc.cinema.npc.ModelNpc;
import net.kztmc.mc.cinema.npc.NpcData;
import net.kztmc.mc.cinema.npc.NpcTexts;
import net.kztmc.mc.cinema.npc.ParticleNpc;
import net.kztmc.mc.cinema.ui.npc.MobCatalog;
import net.minecraft.client.Minecraft;

public final class NpcNames {
    private NpcNames() {}

    public static String of(NpcData d) {
        if (NpcData.CAMERA.equals(d.kind())) {
            String name = NpcTexts.get(d.id(), NpcTexts.NAME);
            return name.isBlank() ? Tr.get("cinema.ui.npc.camera") : name;
        }
        if (NpcData.PARTICLE.equals(d.kind())) return Tr.get("cinema.ui.npc.particle") + ": " + ParticleNpc.shortName(d.entityType());
        if (NpcData.GUI.equals(d.kind())) return Tr.get("cinema.ui.npc.gui") + ": " + GuiNpc.shortName(d.entityType());
        if (NpcData.MODEL.equals(d.kind())) return Tr.get("cinema.ui.npc.model") + ": " + ModelNpc.shortName(d.entityType());
        if (NpcData.IMAGE.equals(d.kind())) return Tr.get("cinema.ui.npc.image") + ": " + ImageNpc.shortName(d.entityType());
        if (NpcData.CRACK.equals(d.kind())) {
            var level = Minecraft.getInstance().level;
            String block = level == null ? "" : ": " + level.getBlockState(CrackNpc.posOf(d)).getBlock().getName().getString();
            return Tr.get("cinema.ui.npc.crack") + block;
        }
        if (NpcData.BLOCK.equals(d.kind())) return BlockProps.nameOf(BlockProps.idOf(d));
        return NpcData.PLAYER.equals(d.kind()) ? d.skin().orElse("NPC") : MobCatalog.nameOf(d.entityType());
    }
}