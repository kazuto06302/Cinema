package net.kztmc.mc.cinema.mcp;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import net.kztmc.mc.cinema.entity.AnimalSlots;
import net.kztmc.mc.cinema.entity.EntityFlags;
import net.kztmc.mc.cinema.entity.EntityMotion;
import net.kztmc.mc.cinema.entity.EntityOption;
import net.kztmc.mc.cinema.entity.EntityProfile;
import net.kztmc.mc.cinema.entity.EntityProfiles;
import net.kztmc.mc.cinema.entity.EntityRotation;
import net.kztmc.mc.cinema.entity.ModelPartTree;
import net.kztmc.mc.cinema.entity.PartEdits;
import net.kztmc.mc.cinema.npc.BlockProps;
import net.kztmc.mc.cinema.npc.CameraNpc;
import net.kztmc.mc.cinema.npc.CrackNpc;
import net.kztmc.mc.cinema.npc.EntityTweaks;
import net.kztmc.mc.cinema.npc.GuiNpc;
import net.kztmc.mc.cinema.npc.ImageNpc;
import net.kztmc.mc.cinema.npc.NpcData;
import net.kztmc.mc.cinema.npc.NpcGroups;
import net.kztmc.mc.cinema.npc.NpcManager;
import net.kztmc.mc.cinema.npc.NpcPose;
import net.kztmc.mc.cinema.npc.NpcTexts;
import net.kztmc.mc.cinema.npc.ParticleNpc;
import net.kztmc.mc.cinema.ui.core.NpcNames;
import net.kztmc.mc.cinema.ui.core.Tr;
import net.kztmc.mc.cinema.ui.panel.right.EquipmentEdit;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;

/** Turns an NPC into JSON for the AI and defines which options it can set */
final class NpcJson {
    private NpcJson() {}

    /** A max of 0xFFFFFF means a color */
    record Option(String key, int min, int max, int def, String about) {
        boolean isColor() {
            return max == 0xFFFFFF;
        }
    }

    static double round(double v) {
        return Math.round(v * 1000) / 1000.0;
    }

    static String color(int rgb) {
        return String.format("#%06X", rgb & 0xFFFFFF);
    }

    static JsonObject position(double x, double y, double z) {
        JsonObject o = new JsonObject();
        o.addProperty("x", round(x));
        o.addProperty("y", round(y));
        o.addProperty("z", round(z));
        return o;
    }

    static JsonObject summary(NpcData d) {
        JsonObject o = new JsonObject();
        o.addProperty("id", d.id().toString());
        o.addProperty("kind", d.kind());
        o.addProperty("label", NpcNames.of(d));
        if (NpcData.BLOCK.equals(d.kind())) o.addProperty("type", BlockProps.idOf(d));
        else if (!CameraNpc.isCamera(d) && !NpcData.CRACK.equals(d.kind())) o.addProperty("type", d.entityType());
        d.skin().ifPresent(s -> o.addProperty("skin", s));
        position(d.x(), d.y(), d.z()).entrySet().forEach(e -> o.add(e.getKey(), e.getValue()));
        o.addProperty("yaw", round(d.yRot()));
        o.addProperty("pitch", round(d.xRot()));
        o.addProperty("dimension", d.dimension());
        if (CameraNpc.isCamera(d)) {
            o.addProperty("fov", CameraNpc.fov(d));
            int[] size = CameraNpc.size(d);
            o.addProperty("size", size[0] + "x" + size[1]);
        }
        NpcGroups.Group g = NpcGroups.groupOf(d.id());
        if (g != null) o.addProperty("group", g.id().toString());
        if (NpcManager.isLocked(d)) o.addProperty("locked", true);
        if (NpcManager.isHidden(d)) o.addProperty("hidden", true);
        return o;
    }

    static JsonObject details(NpcData d) {
        JsonObject o = summary(d);
        boolean creature = NpcData.PLAYER.equals(d.kind()) || NpcData.MOB.equals(d.kind());
        if (NpcData.PLAYER.equals(d.kind())) {
            o.addProperty("name", NpcTexts.get(d.id(), NpcTexts.NAME_TAG));
            o.addProperty("skin_model", d.model().orElse("auto"));
        }
        if (creature) {
            o.addProperty("head_yaw", round(d.headYRot()));
            o.addProperty("body_pose", d.npcPose().name().toLowerCase(Locale.ROOT));
            JsonArray poses = new JsonArray();
            for (NpcPose p : poses(d)) poses.add(p.name().toLowerCase(Locale.ROOT));
            o.add("available_body_poses", poses);
            o.addProperty("animation_tick", round(d.animTickOrDefault()));
            o.addProperty("animation_tick_max", EntityTweaks.animTickMax(d.entityType()));

            JsonObject equipment = new JsonObject();
            for (EquipmentSlot slot : slots(d)) {
                ItemStack s = d.equipment().get(slot.getName());
                equipment.addProperty(slot.getName(), s == null || s.isEmpty() ? "" : BuiltInRegistries.ITEM.getKey(s.getItem()).toString());
            }
            o.add("equipment", equipment);

            JsonArray parts = new JsonArray();
            partPaths(d).forEach(parts::add);
            o.add("available_parts", parts);
            JsonObject edited = new JsonObject();
            for (String path : PartEdits.parse(d).keySet()) {
                JsonObject values = new JsonObject();
                for (PartEdits.Channel c : PartEdits.Channel.values()) {
                    double v = PartEdits.get(d, path, c);
                    if (c == PartEdits.Channel.VISIBLE) {
                        if (v < 0.5) values.addProperty("visible", false);
                    } else if (v != c.def) {
                        values.addProperty(c.id, v);
                    }
                }
                edited.add(path, values);
            }
            o.add("parts", edited);
        }
        if (!CameraNpc.isCamera(d)) o.addProperty("tilt", d.option(EntityRotation.X, 0) / 100.0);
        o.addProperty("roll", d.option(EntityRotation.Z, 0) / 100.0);

        JsonObject options = new JsonObject();
        for (Option s : options(d).values()) {
            JsonObject one = new JsonObject();
            int value = d.option(s.key(), s.def());
            if (s.isColor()) one.addProperty("value", color(value));
            else one.addProperty("value", value);
            if (!s.isColor()) one.addProperty("range", s.min() + ".." + s.max());
            one.addProperty("about", s.about());
            options.add(s.key(), one);
        }
        o.add("options", options);
        return o;
    }

    static List<NpcPose> poses(NpcData d) {
        List<NpcPose> poses = EntityProfiles.of(d.entityType()).poses();
        if (NpcData.PLAYER.equals(d.kind())) return NpcPose.PLAYER;
        return poses.isEmpty() ? List.of(NpcPose.STANDING) : poses;
    }

    static EquipmentSlot[] slots(NpcData d) {
        return AnimalSlots.of(d.entityType()) != null ? AnimalSlots.keys(d.entityType()) : EquipmentEdit.SLOTS;
    }

    /** Without an entity yet, only the six parts of a player are known. Empty if unknown */
    static List<String> partPaths(NpcData d) {
        List<String> out = new ArrayList<>();
        Entity e = NpcManager.entityOf(d.id());
        if (e != null) ModelPartTree.of(e).forEach(n -> out.add(n.path()));
        else if (NpcData.PLAYER.equals(d.kind())) out.addAll(List.of("head", "body", "right_arm", "left_arm", "right_leg", "left_leg"));
        if (!out.isEmpty()) {
            out.add(PartEdits.ITEM_MAIN);
            out.add(PartEdits.ITEM_OFF);
        }
        return out;
    }

    /** Same ranges as the right panel */
    static Map<String, Option> options(NpcData d) {
        Map<String, Option> out = new LinkedHashMap<>();
        switch (d.kind()) {
            case NpcData.CAMERA -> {
                put(out, CameraNpc.FOV, 10, 110, CameraNpc.DEFAULT_FOV, "Vertical field of view, degrees");
                put(out, CameraNpc.RATIO, 0, CameraNpc.RATIO_NAMES.length, CameraNpc.DEFAULT_RATIO,
                        "Aspect ratio index: " + numbered(List.of(CameraNpc.RATIO_NAMES)) + ", " + CameraNpc.RATIO_NAMES.length + "=custom (cw x ch)");
                put(out, CameraNpc.RES, 0, CameraNpc.RES_LONG_SIDE.length, CameraNpc.DEFAULT_RES,
                        "Longest side of exports: 0=640, 1=960, 2=1280, 3=1920, 4=2560, 5=3840, 6=custom");
                put(out, CameraNpc.CUSTOM_W, CameraNpc.MIN_PIXELS, CameraNpc.MAX_PIXELS, 1920, "Custom width, pixels");
                put(out, CameraNpc.CUSTOM_H, CameraNpc.MIN_PIXELS, CameraNpc.MAX_PIXELS, 1080, "Custom height, pixels");
                put(out, CameraNpc.GRID, 0, 1, 0, "Rule-of-thirds grid in the preview");
                put(out, CameraNpc.DOF, 0, 1, 0, "Background blur");
                put(out, CameraNpc.DOF_FOCUS, 5, 640, CameraNpc.DEFAULT_DOF_FOCUS, "Focus distance, tenths of a block");
                put(out, CameraNpc.DOF_RANGE, 0, 100, CameraNpc.DEFAULT_DOF_RANGE, "Sharp depth around the focus, tenths of a block");
                put(out, CameraNpc.DOF_BLUR, 0, 100, CameraNpc.DEFAULT_DOF_BLUR, "Blur strength, percent");
                return out;
            }
            case NpcData.CRACK -> {
                put(out, CrackNpc.STAGE, 1, CrackNpc.MAX_STAGE, CrackNpc.DEFAULT_STAGE, "Crack stage");
                return out;
            }
            case NpcData.PARTICLE -> {
                put(out, ParticleNpc.COUNT, 1, ParticleNpc.MAX_COUNT, ParticleNpc.DEFAULT_COUNT, "Number of particles");
                put(out, ParticleNpc.SIZE_X, 1, ParticleNpc.MAX_SIZE, ParticleNpc.DEFAULT_SIZE, "Width of the area, tenths of a block");
                put(out, ParticleNpc.SIZE_Y, 1, ParticleNpc.MAX_SIZE, ParticleNpc.DEFAULT_SIZE, "Height of the area, tenths of a block");
                put(out, ParticleNpc.SIZE_Z, 1, ParticleNpc.MAX_SIZE, ParticleNpc.DEFAULT_SIZE, "Depth of the area, tenths of a block");
                put(out, ParticleNpc.SEED, 0, 1_000_000, 0, "Change to rearrange the particles");
                if (ParticleNpc.hasColor(d.entityType())) {
                    put(out, ParticleNpc.HUE, 0, 100, 0, "Color");
                    put(out, ParticleNpc.HUE_RANDOM, 0, 1, 0, "Random colors");
                }
                put(out, NpcManager.OPACITY, 0, 100, 100, "Opacity, percent");
                return out;
            }
            case NpcData.IMAGE -> put(out, ImageNpc.WIDTH, ImageNpc.MIN_WIDTH, ImageNpc.MAX_WIDTH, ImageNpc.DEFAULT_WIDTH, "Width, tenths of a block");
            case NpcData.GUI -> put(out, GuiNpc.WIDTH, GuiNpc.MIN_WIDTH, GuiNpc.MAX_WIDTH, GuiNpc.DEFAULT_WIDTH, "Width, tenths of a block");
            case NpcData.MODEL -> put(out, EntityFlags.SCALE, 5, 1000, 100, "Size, percent");
            case NpcData.BLOCK -> {
                put(out, EntityFlags.SCALE, 5, 1000, 100, "Size, percent");
                put(out, CrackNpc.STAGE, 0, CrackNpc.MAX_STAGE, 0, "Crack stage, 0 = none");
                BlockProps.optionsOf(BlockProps.idOf(d)).forEach(o -> put(out, o));
            }
            default -> creature(out, d);
        }
        put(out, NpcManager.OPACITY, 0, 100, 100, "Opacity, percent");
        if (!NpcData.IMAGE.equals(d.kind()) && !NpcData.GUI.equals(d.kind())) {
            put(out, NpcManager.RIM_ON, 0, 1, 0, "Rim light on/off. The other rim* options need this on");
            put(out, NpcManager.RIM, 0, 100, 60, "Rim light strength");
            put(out, NpcManager.RIM_COLOR, 0, 0xFFFFFF, 0xFFFFFF, "Rim light color");
            put(out, NpcManager.RIM_ANGLE, 0, 359, 0, "Where the light comes from on screen: 0 = right, 90 = top");
            put(out, NpcManager.RIM_RANGE, 0, 100, 40, "Rim width");
            put(out, NpcManager.RIM_TAPER, 0, 200, 100, "Thins toward the ends");
            put(out, NpcManager.RIM_BLUR, 0, 100, 10, "Softness");
            put(out, NpcManager.RIM_GLOW, 0, 100, 15, "Glow spreading out of the rim");
            put(out, NpcManager.RIM_GLOW_WIDTH, 0, 100, 50, "Glow width");
        }
        return out;
    }

    private static void creature(Map<String, Option> out, NpcData d) {
        EntityProfile profile = EntityProfiles.of(d.entityType());
        boolean player = NpcData.PLAYER.equals(d.kind());
        if (!profile.hasNoScale()) put(out, EntityFlags.SCALE, 10, 400, 100, "Size, percent");
        if (!EntityFlags.isFireImmune(d.entityType())) put(out, EntityFlags.FIRE, 0, 1, 0, "Burning");
        put(out, EntityFlags.GLOW, 0, 1, 0, "Glowing outline");
        put(out, EntityFlags.GLOW_COLOR, 0, 0xFFFFFF, EntityFlags.GLOW_COLOR_DEFAULT, "Outline color");
        if (!player) put(out, EntityFlags.BABY, 0, 1, 0, "Baby (ignored by mobs without one)");
        put(out, EntityFlags.DAMAGE, 0, 1, 0, "Red damage tint");
        put(out, EntityFlags.GHOST, 0, 1, 0, "Invisible body; armor and items stay");
        if (player || profile.walks()) put(out, EntityMotion.WALK, -100, 100, 0, "Walk stride; the sign swaps the leading leg");
        if (player || profile.isHumanoid()) {
            put(out, EntityMotion.ARMS, 0, 1, 0, "Combat stance (raised arms, drawn bow)");
            put(out, EntityMotion.SWING, 0, 100, 0, "Attack swing progress");
            put(out, EntityMotion.USE_MAIN, 0, 100, 0, "Use motion of the main-hand item (drawing a bow, eating, blocking)");
            put(out, EntityMotion.USE_OFF, 0, 100, 0, "Use motion of the off-hand item");
            put(out, EntityMotion.LOADED, 0, 1, 0, "Crossbow is loaded");
            put(out, EntityMotion.SPEAR, 0, 2, 0, "Spear attack: 0 = none, 1 = jab, 2 = charge");
            put(out, EntityMotion.SPEAR_AMOUNT, 0, 100, 50, "Spear jab progress");
            put(out, EntityMotion.ELYTRA, 0, 100, 0, "How far elytra wings are open (needs elytra on the chest): 0 = folded, 100 = gliding");
        }
        profile.options().forEach(o -> put(out, o));
    }

    private static void put(Map<String, Option> out, String key, int min, int max, int def, String about) {
        out.put(key, new Option(key, min, max, def, about));
    }

    private static void put(Map<String, Option> out, EntityOption o) {
        String about = Tr.maybe(o.label());
        if (!o.names().isEmpty()) about += ": " + numbered(o.names().stream().map(Tr::maybe).toList());
        put(out, o.key(), o.min(), o.max(), o.def(), about);
    }

    private static String numbered(List<String> names) {
        StringBuilder s = new StringBuilder();
        for (int i = 0; i < names.size(); i++) s.append(i == 0 ? "" : ", ").append(i).append('=').append(names.get(i));
        return s.toString();
    }
}
