package net.kztmc.mc.cinema.npc;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.serialization.JsonOps;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Stream;
import net.fabricmc.loader.api.FabricLoader;
import net.kztmc.mc.cinema.Cinema;
import net.kztmc.mc.cinema.Dev;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.RegistryOps;

/**
 * Exports and imports groups as json.
 * Exporting writes the settings of a group, all of its NPCs and their texts to one file in config/cinema/groups/.
 * Importing adds the file as a new group with new ids and leaves existing NPCs alone.
 */
public final class GroupTransfer {
    private GroupTransfer() {}

    private static final String FORMAT = "cinema-group";
    private static final int VERSION = 1;
    private static final String[] TEXT_KEYS = {
            NpcTexts.NAME_TAG, NpcTexts.BELOW_NAME, NpcTexts.CAPE_OWNER, NpcTexts.CAPE_FILE,
            NpcTexts.NAME, GuiNpc.OVERLAY_KEY, GuiNpc.PLAYER_KEY, GuiNpc.FIELD_KEY};   // Camera names and the content of GUI panels
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    public static Path dir() {
        return FabricLoader.getInstance().getConfigDir().resolve("cinema").resolve("groups");
    }

    /** Newest first */
    public static List<Path> files() {
        Path dir = dir();
        if (!Files.isDirectory(dir)) return List.of();
        try (Stream<Path> s = Files.list(dir)) {
            return s.filter(p -> p.getFileName().toString().toLowerCase().endsWith(".json"))
                    .sorted((a, b) -> Long.compare(modified(b), modified(a)))
                    .toList();
        } catch (IOException ex) {
            Cinema.LOGGER.warn("[Cinema] could not list {}", dir, ex);
            return List.of();
        }
    }

    private static long modified(Path p) {
        try {
            return Files.getLastModifiedTime(p).toMillis();
        } catch (IOException ex) {
            return 0L;
        }
    }

    public static Path defaultFile(UUID groupId) {
        NpcGroups.Group group = NpcGroups.find(groupId);
        return freeFile(group == null ? "group" : group.displayName());
    }

    /** Null uses defaultFile */
    public static Path export(UUID groupId, Path target) {
        NpcGroups.Group group = NpcGroups.find(groupId);
        var registries = NpcManager.registries();
        if (group == null || registries == null) return null;
        try {
            RegistryOps<JsonElement> ops = RegistryOps.create(JsonOps.INSTANCE, registries);
            JsonObject root = new JsonObject();
            root.addProperty("format", FORMAT);
            root.addProperty("version", VERSION);
            JsonObject node = exportNode(groupId, ops);
            node.entrySet().forEach(en -> root.add(en.getKey(), en.getValue()));

            Path file = target != null ? target : freeFile(group.displayName());
            if (file.getParent() != null) Files.createDirectories(file.getParent());
            Files.writeString(file, GSON.toJson(root), StandardCharsets.UTF_8);
            Dev.log("Group", "exported {} to {}", group.displayName(), file);
            return file;
        } catch (IOException | RuntimeException ex) {
            Cinema.LOGGER.warn("[Cinema] could not export the group", ex);
            return null;
        }
    }

    /** One group with its NPCs, texts and nested groups (children) */
    private static JsonObject exportNode(UUID groupId, RegistryOps<JsonElement> ops) {
        JsonArray npcs = new JsonArray();
        JsonObject texts = new JsonObject();
        for (NpcData d : NpcManager.defs()) {
            NpcGroups.Group g = NpcGroups.groupOf(d.id());
            if (g == null || !g.id().equals(groupId)) continue;
            NpcData.CODEC.encodeStart(ops, d)
                    .resultOrPartial(err -> Cinema.LOGGER.warn("NPC export error: {}", err))
                    .ifPresent(npcs::add);
            JsonObject t = new JsonObject();
            for (String key : TEXT_KEYS) {
                String v = NpcTexts.get(d.id(), key);
                if (!v.isEmpty()) t.addProperty(key, v);
            }
            if (!t.isEmpty()) texts.add(d.id().toString(), t);
        }
        JsonObject node = new JsonObject();
        node.add("group", NpcGroups.toJson(groupId));
        node.add("npcs", npcs);
        node.add("texts", texts);
        JsonArray children = new JsonArray();
        for (NpcGroups.Group child : NpcGroups.childrenOf(groupId)) children.add(exportNode(child.id(), ops));
        if (!children.isEmpty()) node.add("children", children);
        return node;
    }

    /** Drops invalid characters and appends _2, _3 and so on if the name is taken */
    private static Path freeFile(String name) {
        String base = name.replaceAll("[\\\\/:*?\"<>|\\p{Cntrl}]", "_").trim();
        if (base.isEmpty()) base = "group";
        Path file = dir().resolve(base + ".json");
        for (int n = 2; Files.exists(file); n++) file = dir().resolve(base + "_" + n + ".json");
        return file;
    }

    /** Null if it cannot be read */
    public static NpcGroups.Group importFile(Path file) {
        Minecraft mc = Minecraft.getInstance();
        var registries = NpcManager.registries();
        if (registries == null || mc.level == null) return null;
        try {
            JsonObject root = GSON.fromJson(Files.readString(file, StandardCharsets.UTF_8), JsonObject.class);
            if (root == null || !FORMAT.equals(root.has("format") ? root.get("format").getAsString() : null)) return null;

            RegistryOps<JsonElement> ops = RegistryOps.create(JsonOps.INSTANCE, registries);
            String dimension = mc.level.dimension().identifier().toString();
            NpcGroups.Group group = importNode(root, ops, dimension, null);
            if (group == null) return null;
            NpcGroups.select(group.id());
            Dev.log("Group", "imported {} from {}", group.displayName(), file);
            return group;
        } catch (IOException | RuntimeException ex) {
            Cinema.LOGGER.warn("[Cinema] could not import {}", file, ex);
            return null;
        }
    }

    /** Adds a group and its children with new ids, inside parent unless it is null */
    private static NpcGroups.Group importNode(JsonObject root, RegistryOps<JsonElement> ops, String dimension, UUID parent) {
        {
            JsonObject texts = root.has("texts") ? root.getAsJsonObject("texts") : new JsonObject();
            Map<UUID, UUID> idMap = new HashMap<>();
            List<NpcData> loaded = new ArrayList<>();
            for (JsonElement e : root.getAsJsonArray("npcs")) {
                // One broken NPC does not stop the others
                NpcData.CODEC.parse(ops, e)
                        .resultOrPartial(err -> Cinema.LOGGER.warn("NPC import error: {}", err))
                        .ifPresent(d -> {
                            UUID newId = UUID.randomUUID();
                            idMap.put(d.id(), newId);
                            loaded.add(d.withId(newId).withDimension(dimension));
                        });
            }
            if (loaded.isEmpty() && !root.has("group")) return null;

            NpcGroups.Group group = NpcGroups.importJson(root.get("group"), idMap, false);
            if (group == null) return null;
            if (parent != null) NpcGroups.setParent(group.id(), parent);
            for (NpcData d : loaded) {
                NpcManager.add(d);
                NpcGroups.assign(d.id(), group.id());
            }
            // Attach the texts to the new ids
            idMap.forEach((oldId, newId) -> {
                if (!texts.has(oldId.toString())) return;
                JsonObject t = texts.getAsJsonObject(oldId.toString());
                for (String key : TEXT_KEYS) {
                    if (t.has(key)) NpcTexts.set(newId, key, t.get(key).getAsString());
                }
            });
            if (root.has("children")) {
                for (JsonElement c : root.getAsJsonArray("children")) {
                    if (c.isJsonObject()) importNode(c.getAsJsonObject(), ops, dimension, group.id());   // One broken group does not stop the others
                }
            }
            return group;
        }
    }

    public static int countIn(NpcGroups.Group group) {
        int n = 0;   // Includes nested groups
        for (NpcData d : NpcManager.defs()) {
            NpcGroups.Group g = NpcGroups.groupOf(d.id());
            if (g != null && (g.id().equals(group.id()) || NpcGroups.isDescendant(g.id(), group.id()))) n++;
        }
        return n;
    }
}
