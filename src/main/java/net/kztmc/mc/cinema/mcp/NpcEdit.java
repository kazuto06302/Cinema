package net.kztmc.mc.cinema.mcp;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import com.mojang.brigadier.StringReader;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import net.kztmc.mc.cinema.entity.AnimalSlots;
import net.kztmc.mc.cinema.entity.EntityProfile;
import net.kztmc.mc.cinema.entity.EntityProfiles;
import net.kztmc.mc.cinema.entity.EntityRotation;
import net.kztmc.mc.cinema.entity.PartEdits;
import net.kztmc.mc.cinema.entity.PosePresets;
import net.kztmc.mc.cinema.mcp.McpTools.Problem;
import net.kztmc.mc.cinema.npc.EntityTweaks;
import net.kztmc.mc.cinema.npc.EquipmentRules;
import net.kztmc.mc.cinema.npc.NpcData;
import net.kztmc.mc.cinema.npc.NpcGroups;
import net.kztmc.mc.cinema.npc.NpcManager;
import net.kztmc.mc.cinema.npc.NpcPose;
import net.kztmc.mc.cinema.npc.NpcTexts;
import net.kztmc.mc.cinema.ui.panel.right.EquipmentEdit;
import net.minecraft.commands.arguments.item.ItemParser;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;

/** AI からの指示を、NPC の定義に反映する。おかしな値があれば、Problem を投げて、何も変えない */
final class NpcEdit {
    private NpcEdit() {}

    private static final double WORLD = 30_000_000;
    private static final int MAX_TEXT = 256;

    /** 定義の中に入るもの。書き込みはしない(戻り値を、呼んだ側が NpcManager へ渡す) */
    static NpcData apply(NpcData d, JsonObject a) {
        d = place(d, a);
        boolean camera = NpcData.CAMERA.equals(d.kind());
        boolean player = NpcData.PLAYER.equals(d.kind());
        boolean creature = player || NpcData.MOB.equals(d.kind());
        if (a.has("tilt")) {
            if (camera) throw new Problem("Cameras use pitch, not tilt");
            d = d.withOption(EntityRotation.X, hundredths(McpTools.number(a, "tilt", -360, 360)));
        }
        if (a.has("skin_model")) {
            only(player, "skin_model", "players");
            String model = McpTools.string(a, "skin_model");
            if (!List.of("auto", "wide", "slim").contains(String.valueOf(model))) throw new Problem("Unknown skin_model");
            d = d.withModel(model.equals("auto") ? Optional.empty() : Optional.of(model));
        }
        if (a.has("body_pose")) {
            only(creature, "body_pose", "players and mobs");
            String wanted = String.valueOf(McpTools.string(a, "body_pose"));
            List<NpcPose> poses = NpcJson.poses(d);
            d = d.withPose(poses.stream().filter(p -> p.name().equalsIgnoreCase(wanted)).findFirst()
                    .orElseThrow(() -> new Problem("body_pose must be one of " + poses)));
        }
        if (a.has("reset_parts") && McpTools.bool(a, "reset_parts")) d = PartEdits.reset(d, null);
        if (a.has("pose_preset")) {
            only(player, "pose_preset", "players");
            PosePresets.Preset preset = McpTools.presets().get(McpTools.string(a, "pose_preset"));
            if (preset == null) throw new Problem("Unknown pose_preset. Use search_catalog kind=pose.");
            d = preset.apply(d);
        }
        if (a.has("parts")) {
            only(creature, "parts", "players and mobs");
            d = parts(d, object(a, "parts"));
        }
        if (a.has("equipment")) {
            only(creature, "equipment", "players and mobs");
            d = equipment(d, object(a, "equipment"));
        }
        if (a.has("animation_tick")) {
            only(creature, "animation_tick", "players and mobs");
            d = d.withAnimTick((float) McpTools.number(a, "animation_tick", 0, EntityTweaks.animTickMax(d.entityType())));
        }
        if (a.has("options")) d = options(d, object(a, "options"));
        if (a.has("hidden")) d = d.withOption(NpcManager.HIDE, McpTools.bool(a, "hidden") ? 1 : 0);
        return d;
    }

    /** 位置と向き */
    static NpcData place(NpcData d, JsonObject a) {
        double x = a.has("x") ? McpTools.number(a, "x", -WORLD, WORLD) : d.x();
        double y = a.has("y") ? McpTools.number(a, "y", -10_000, 10_000) : d.y();
        double z = a.has("z") ? McpTools.number(a, "z", -WORLD, WORLD) : d.z();
        if (NpcData.CRACK.equals(d.kind())) {   // ブロックの位置に付く
            x = Math.floor(x);
            y = Math.floor(y);
            z = Math.floor(z);
        }
        float yaw = d.yRot(), pitch = d.xRot(), head = d.headYRot(), body = d.bodyYRot();
        if (a.has("yaw")) yaw = head = body = Mth.wrapDegrees((float) McpTools.number(a, "yaw", -3600, 3600));
        if (a.has("pitch")) pitch = (float) McpTools.number(a, "pitch", -90, 90);
        if (a.has("look_at")) {
            double[] t = target(object(a, "look_at"));
            double eye = NpcData.CAMERA.equals(d.kind()) ? y : y + eyeHeight(d);
            double dx = t[0] - x, dy = t[1] - eye, dz = t[2] - z;
            double flat = Math.sqrt(dx * dx + dz * dz);
            if (flat < 1e-4 && Math.abs(dy) < 1e-4) throw new Problem("look_at is the same point as the position");
            if (flat >= 1e-4) yaw = head = body = Mth.wrapDegrees((float) Math.toDegrees(Math.atan2(dz, dx)) - 90f);
            pitch = (float) -Math.toDegrees(Math.atan2(dy, flat));
        }
        if (a.has("head_yaw")) head = Mth.wrapDegrees((float) McpTools.number(a, "head_yaw", -3600, 3600));
        d = d.withTransform(x, y, z, yaw, pitch, head, body);
        if (a.has("roll")) d = d.withOption(EntityRotation.Z, hundredths(McpTools.number(a, "roll", -360, 360)));
        return d;
    }

    private static double[] target(JsonObject t) {
        if (t.has("id")) {
            NpcData d = McpTools.find(McpTools.string(t, "id"));
            double up = NpcData.CAMERA.equals(d.kind()) || NpcData.PARTICLE.equals(d.kind()) ? 0
                    : NpcData.BLOCK.equals(d.kind()) || NpcData.CRACK.equals(d.kind()) ? 0.5 : eyeHeight(d);
            double side = NpcData.CRACK.equals(d.kind()) ? 0.5 : 0;   // 角の座標なので、ブロックの中心へ
            return new double[] {d.x() + side, d.y() + up, d.z() + side};
        }
        return new double[] {McpTools.number(t, "x", -WORLD, WORLD), McpTools.number(t, "y", -10_000, 10_000),
                McpTools.number(t, "z", -WORLD, WORLD)};
    }

    /** 目の高さ。まだ出ていないNPCは、プレイヤーの高さで見積もる */
    private static double eyeHeight(NpcData d) {
        Entity e = NpcManager.entityOf(d.id());
        return e != null ? e.getEyeHeight() : 1.62;
    }

    private static NpcData parts(NpcData d, JsonObject parts) {
        Set<String> known = Set.copyOf(NpcJson.partPaths(d));
        for (String path : parts.keySet()) {
            if (known.isEmpty() ? !path.matches("@?[a-z0-9_/]{1,100}") : !known.contains(path)) {
                throw new Problem("Unknown part: " + path + ". Parts: " + known.stream().sorted().collect(Collectors.joining(", ")));
            }
            JsonObject values = object(parts, path);
            for (String key : values.keySet()) {
                if (key.equals("visible")) {
                    d = d.withOption(PartEdits.key(path, PartEdits.Channel.VISIBLE), PartEdits.encode(McpTools.bool(values, key) ? 1 : 0));
                    continue;
                }
                PartEdits.Channel c = PartEdits.Channel.byId(key);
                if (c == null || c == PartEdits.Channel.VISIBLE) throw new Problem("Unknown part value: " + key);
                double v = key.charAt(0) == 'r' ? McpTools.number(values, key, -360, 360)
                        : key.charAt(0) == 's' ? McpTools.number(values, key, 0, 1000) : McpTools.number(values, key, -1000, 1000);
                d = d.withOption(PartEdits.key(path, c), PartEdits.encode(v));
            }
        }
        return d;
    }

    private static NpcData equipment(NpcData d, JsonObject equipment) {
        EntityProfile profile = EntityProfiles.of(d.entityType());
        EquipmentSlot[] slots = NpcJson.slots(d);
        Map<String, ItemStack> map = new HashMap<>(d.equipment());
        for (String key : equipment.keySet()) {
            EquipmentSlot slot = null;
            for (EquipmentSlot s : slots) if (s.getName().equals(key)) slot = s;
            if (slot == null) throw new Problem("Unknown equipment slot for this entry: " + key);
            String id = McpTools.string(equipment, key);
            if (id == null || id.isBlank()) {
                map.remove(key);
                continue;
            }
            ItemStack stack = item(id);
            if (!EquipmentRules.accepts(d.entityType(), slot, stack, profile.hasAnimalGear(), profile)) {
                throw new Problem(id + " cannot go in the " + key + " slot of this entry");
            }
            map.put(key, stack);
        }
        return d.withEquipment(map);
    }

    private static ItemStack item(String text) {
        if (text.length() > 4000) throw new Problem("The item is too long");
        StringReader reader = new StringReader(text.strip());
        try {
            ItemStack stack = new ItemParser(NpcManager.registries()).parse(reader).createItemStack(1);
            if (reader.canRead() || stack.isEmpty()) throw new Problem("Not an item: " + text);
            return stack;
        } catch (CommandSyntaxException e) {
            throw new Problem("Not an item: " + text + " (" + e.getMessage() + ")");
        }
    }

    private static NpcData options(NpcData d, JsonObject options) {
        Map<String, NpcJson.Option> known = NpcJson.options(d);
        for (Map.Entry<String, JsonElement> e : options.entrySet()) {
            NpcJson.Option o = known.get(e.getKey());
            if (o == null) throw new Problem("Unknown option: " + e.getKey() + ". Valid: " + String.join(", ", known.keySet()));
            d = d.withOption(o.key(), value(o, e.getValue()));
        }
        return d;
    }

    private static int value(NpcJson.Option o, JsonElement e) {
        if (e instanceof JsonPrimitive p) {
            if (o.isColor() && p.isString()) return color(p.getAsString());
            if (p.isBoolean() && o.min() == 0 && o.max() == 1) return p.getAsBoolean() ? 1 : 0;
            if (p.isNumber() && !o.isColor()) {
                double v = p.getAsDouble();
                if (v >= o.min() && v <= o.max()) return (int) Math.round(v);
            }
        }
        throw new Problem(o.key() + (o.isColor() ? " must be \"#RRGGBB\"" : " must be from " + o.min() + " to " + o.max()));
    }

    static int color(String s) {
        if (!s.matches("#[0-9A-Fa-f]{6}")) throw new Problem("Colors must be \"#RRGGBB\"");
        return Integer.parseInt(s.substring(1), 16);
    }

    // ---- 定義の外にあるもの(名前・グループ) ----

    /** 書き込む前の確認 */
    static void checkRest(NpcData d, JsonObject a) {
        if (a.has("name")) {
            only(NpcData.PLAYER.equals(d.kind()) || NpcData.CAMERA.equals(d.kind()), "name", "players and cameras");
            limited(McpTools.string(a, "name"));
        }
        String group = McpTools.string(a, "group");
        if (group != null && !group.isEmpty()) McpTools.group(group);
    }

    static void applyRest(NpcData d, JsonObject a) {
        if (a.has("name")) {
            NpcTexts.set(d.id(), NpcData.CAMERA.equals(d.kind()) ? NpcTexts.NAME : NpcTexts.NAME_TAG, McpTools.string(a, "name"));
        }
        String group = McpTools.string(a, "group");
        if (group != null) NpcGroups.assign(d.id(), group.isEmpty() ? null : McpTools.uuid(group));
    }

    static String limited(String s) {
        if (s != null && s.length() > MAX_TEXT) throw new Problem("The name is too long");
        return s;
    }

    // ---- 小さな部品 ----

    private static void only(boolean ok, String key, String what) {
        if (!ok) throw new Problem(key + " is only for " + what);
    }

    private static JsonObject object(JsonObject a, String key) {
        if (a.get(key) instanceof JsonObject o) return o;
        throw new Problem(key + " must be an object");
    }

    private static int hundredths(double v) {
        return (int) Math.round(v * 100);
    }
}
