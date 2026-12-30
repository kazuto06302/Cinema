package net.kztmc.mc.cinema.ui.core;

import net.kztmc.mc.cinema.npc.BlockProps;
import net.kztmc.mc.cinema.npc.NpcData;
import net.kztmc.mc.cinema.ui.npc.MobCatalog;

/** NPCの表示名(プレイヤーはスキン名、モブは翻訳された名前)。 */
public final class NpcNames {
    private NpcNames() {}

    public static String of(NpcData d) {
        if (NpcData.CAMERA.equals(d.kind())) {
            String name = net.kztmc.mc.cinema.npc.NpcTexts.get(d.id(), net.kztmc.mc.cinema.npc.NpcTexts.NAME);
            return name.isBlank() ? Tr.get("cinema.ui.npc.camera") : name;
        }
        if (NpcData.PARTICLE.equals(d.kind())) return Tr.get("cinema.ui.npc.particle") + ": " + net.kztmc.mc.cinema.npc.ParticleNpc.shortName(d.entityType());
        if (NpcData.GUI.equals(d.kind())) return Tr.get("cinema.ui.npc.gui") + ": " + net.kztmc.mc.cinema.npc.GuiNpc.shortName(d.entityType());
        if (NpcData.MODEL.equals(d.kind())) return Tr.get("cinema.ui.npc.model") + ": " + net.kztmc.mc.cinema.npc.ModelNpc.shortName(d.entityType());
        if (NpcData.IMAGE.equals(d.kind())) return Tr.get("cinema.ui.npc.image") + ": " + net.kztmc.mc.cinema.npc.ImageNpc.shortName(d.entityType());
        if (NpcData.CRACK.equals(d.kind())) {
            var level = net.minecraft.client.Minecraft.getInstance().level;
            String block = level == null ? "" : ": " + level.getBlockState(net.kztmc.mc.cinema.npc.CrackNpc.posOf(d)).getBlock().getName().getString();
            return Tr.get("cinema.ui.npc.crack") + block;
        }
        if (NpcData.BLOCK.equals(d.kind())) return BlockProps.nameOf(BlockProps.idOf(d));
        return NpcData.PLAYER.equals(d.kind()) ? d.skin().orElse("NPC") : MobCatalog.nameOf(d.entityType());
    }
}