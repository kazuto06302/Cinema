package net.kztmc.mc.cinema.entity;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.StringJoiner;
import net.kztmc.mc.cinema.Cinema;
import net.kztmc.mc.cinema.Dev;
import net.kztmc.mc.cinema.npc.NpcPose;
import net.kztmc.mc.cinema.ui.core.Tr;
import net.kztmc.mc.cinema.ui.npc.MobCatalog;
import net.minecraft.client.Minecraft;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.EntityType;

/** Writes the current settings as entities.csv. The columns from "name" on are ignored when it is read */
public final class EntityExport {
    private EntityExport() {}

    private static final String[] HEADER = {"id", "listed", "icon", "walks", "humanoid", "scalable", "hitbox",
            "equipment", "held_label", "poses", "name", "category", "summon", "behavior", "options"};

    public static void run() {
        Path file = EntityTable.configFile();

        Map<String, String> names = new HashMap<>();
        for (MobCatalog.Entry e : MobCatalog.includingHidden()) names.put(e.id(), e.name());

        List<String> ids = new ArrayList<>();
        for (EntityType<?> type : BuiltInRegistries.ENTITY_TYPE) ids.add(BuiltInRegistries.ENTITY_TYPE.getKey(type).toString());
        ids.sort(String::compareTo);

        StringBuilder sb = new StringBuilder("\uFEFF");
        sb.append("# " + Tr.get("cinema.message.entities.help") + "\n");
        sb.append(String.join(",", HEADER)).append('\n');

        for (String id : ids) {
            EntityType<?> type = BuiltInRegistries.ENTITY_TYPE.getValue(Identifier.parse(id));
            EntityProfile p = EntityProfiles.of(id);

            StringJoiner poses = new StringJoiner("/");
            for (NpcPose pose : p.poses()) poses.add(pose.name());
            StringJoiner options = new StringJoiner(" | ");
            for (EntityOption o : p.options()) options.add(o.label() + "(" + o.kind() + ")");

            String[] cells = {
                    id,
                    yn(!p.isHidden()),
                    yn(!p.isNoRender()),
                    yn(p.walks()),
                    yn(p.isHumanoid()),
                    yn(!p.hasNoScale()),
                    yn(!p.hasNoHitbox()),
                    p.equipmentMode().name().toLowerCase(Locale.ROOT),
                    p.heldItemLabel() == null ? "" : p.heldItemLabel(),
                    poses.toString(),
                    names.getOrDefault(id, ""),
                    String.valueOf(type.getCategory()),
                    yn(type.canSummon()),
                    p.getClass().getSimpleName(),
                    options.toString()};
            StringJoiner row = new StringJoiner(",");
            for (String c : cells) row.add(quote(c));
            sb.append(row).append('\n');
        }

        try {
            Files.createDirectories(file.getParent());
            Files.writeString(file, sb.toString());
            Dev.log("Entity", "wrote {} entities to {}", ids.size(), file);
            Minecraft mc = Minecraft.getInstance();
            if (mc.player != null) {
                mc.player.sendOverlayMessage(Component.literal("[Cinema] " + Tr.get("cinema.message.entities.exported", ids.size(), file.getFileName().toString())));
            }
        } catch (IOException ex) {
            Cinema.LOGGER.warn("[Cinema] could not write entities.csv", ex);
        }
    }

    private static String yn(boolean v) {
        return v ? "y" : "n";
    }

    private static String quote(String s) {
        if (s.contains(",") || s.contains("\"") || s.contains("\n")) return "\"" + s.replace("\"", "\"\"") + "\"";
        return s;
    }
}